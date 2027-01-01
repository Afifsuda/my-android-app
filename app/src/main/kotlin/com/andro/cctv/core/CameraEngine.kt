package com.andro.cctv.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

class CameraEngine(
    private val context: Context,
    private val onStatsChanged: (fps: Int, width: Int, height: Int, flashAvailable: Boolean, error: String?) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val sessionExecutor = Executors.newSingleThreadExecutor()

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var sensorOrientation: Int = 90
    private var currentFrameW: Int = 640
    private var currentFrameH: Int = 480

    private val running = AtomicBoolean(false)
    @Volatile var useBackCamera: Boolean = true
        private set
    @Volatile var torchEnabled: Boolean = false
        private set
    @Volatile var flashAvailable: Boolean = false
        private set
    @Volatile var qualityPreset: QualityPreset = QualityPreset.BALANCED
        private set

    val latestJpeg = AtomicReference<ByteArray?>(null)
    val frameSeq = AtomicLong(0L)
    val currentFps = AtomicInteger(0)
    val frameLock = Object()

    private var lastFrameEmitNs: Long = 0L
    private var fpsWindowStartMs: Long = 0L
    private var fpsCounter: Int = 0
    private var nv21Scratch: ByteArray = ByteArray(0)
    private var rotScratch: ByteArray = ByteArray(0)

    private fun ensureThread() {
        if (thread == null || thread?.isAlive != true) {
            thread = HandlerThread("AndroCctvCamera").also { it.start() }
            handler = Handler(thread!!.looper)
        }
    }

    fun start(backCamera: Boolean, quality: QualityPreset) {
        useBackCamera = backCamera
        qualityPreset = quality
        running.set(true)
        ensureThread()
        handler?.post { openCameraInternal() }
    }

    fun stop() {
        running.set(false)
        torchEnabled = false
        val h = handler
        if (h != null && thread?.isAlive == true) {
            h.post { closeCameraInternal() }
        } else {
            closeCameraInternal()
        }
    }

    fun release() {
        stop()
        runCatching {
            thread?.quitSafely()
            thread = null
            handler = null
        }
        runCatching { sessionExecutor.shutdownNow() }
    }

    fun attachPreviewSurface(surface: Surface?) {
        previewSurface = surface
        if (running.get() && cameraDevice != null) {
            handler?.post { createSessionInternal() }
        }
    }

    fun setTorch(enabled: Boolean): Boolean {
        if (!flashAvailable) {
            torchEnabled = false
            return false
        }
        torchEnabled = enabled
        handler?.post { updateRepeatingRequestInternal() }
        return true
    }

    fun toggleTorch(): Boolean = setTorch(!torchEnabled)

    fun switchCamera() {
        useBackCamera = !useBackCamera
        torchEnabled = false
        if (running.get()) {
            handler?.post {
                closeCameraInternal()
                openCameraInternal()
            }
        }
    }

    fun setQuality(quality: QualityPreset) {
        qualityPreset = quality
        if (running.get()) {
            handler?.post {
                closeCameraInternal()
                openCameraInternal()
            }
        }
    }

    private fun selectCameraId(back: Boolean): String? {
        val targetFacing = if (back) {
            CameraCharacteristics.LENS_FACING_BACK
        } else {
            CameraCharacteristics.LENS_FACING_FRONT
        }
        val ids = runCatching { cameraManager.cameraIdList }.getOrNull() ?: return null
        for (id in ids) {
            val chars = runCatching { cameraManager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            if (chars.get(CameraCharacteristics.LENS_FACING) == targetFacing) {
                return id
            }
        }
        return ids.firstOrNull()
    }

    private fun chooseSize(chars: CameraCharacteristics, targetW: Int, targetH: Int): Size {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val choices = map?.getOutputSizes(ImageFormat.YUV_420_888)
            ?.filter { it.width % 2 == 0 && it.height % 2 == 0 && it.width <= 1280 && it.height <= 960 }
        if (choices.isNullOrEmpty()) return Size(640, 480)
        return choices.minByOrNull { abs(it.width - targetW) + abs(it.height - targetH) } ?: Size(640, 480)
    }

    @SuppressLint("MissingPermission")
    private fun openCameraInternal() {
        if (!running.get()) return
        val camId = selectCameraId(useBackCamera)
        if (camId == null) {
            onStatsChanged(0, 0, 0, false, "Kamera tidak ditemukan")
            return
        }
        val chars = runCatching { cameraManager.getCameraCharacteristics(camId) }.getOrNull()
        if (chars == null) {
            onStatsChanged(0, 0, 0, false, "Gagal membaca info kamera")
            return
        }

        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        flashAvailable = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        if (!flashAvailable) torchEnabled = false

        val chosen = chooseSize(chars, qualityPreset.width, qualityPreset.height)
        currentFrameW = chosen.width
        currentFrameH = chosen.height

        runCatching { imageReader?.close() }
        imageReader = ImageReader.newInstance(chosen.width, chosen.height, ImageFormat.YUV_420_888, 2).apply {
            setOnImageAvailableListener({ reader ->
                val img = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    processImage(img)
                } finally {
                    runCatching { img.close() }
                }
            }, handler)
        }

        try {
            cameraManager.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!running.get()) {
                        camera.close()
                        return
                    }
                    cameraDevice = camera
                    createSessionInternal()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice == camera) cameraDevice = null
                    onStatsChanged(0, 0, 0, flashAvailable, "Kamera terputus")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice == camera) cameraDevice = null
                    onStatsChanged(0, 0, 0, flashAvailable, "Error kamera ($error)")
                }
            }, handler)
        } catch (e: SecurityException) {
            onStatsChanged(0, 0, 0, false, "Izin kamera ditolak")
        } catch (e: Exception) {
            onStatsChanged(0, 0, 0, false, "Gagal buka kamera: ${e.message ?: "unknown"}")
        }
    }

    private fun createSessionInternal() {
        val device = cameraDevice ?: return
        val readerSurface = imageReader?.surface ?: return
        val outputs = mutableListOf<OutputConfiguration>()
        outputs.add(OutputConfiguration(readerSurface))
        val preview = previewSurface
        if (preview != null && preview.isValid) {
            outputs.add(OutputConfiguration(preview))
        }

        runCatching { captureSession?.close() }
        captureSession = null

        val config = SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR,
            outputs,
            sessionExecutor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (!running.get() || cameraDevice == null) {
                        session.close()
                        return
                    }
                    captureSession = session
                    handler?.post { updateRepeatingRequestInternal() }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    // Retry headless with ImageReader only if preview surface caused failure
                    if (preview != null && running.get()) {
                        previewSurface = null
                        handler?.post { createSessionInternal() }
                    } else {
                        onStatsChanged(0, 0, 0, flashAvailable, "Gagal konfigurasi sesi kamera")
                    }
                }
            }
        )
        runCatching { device.createCaptureSession(config) }
    }

    private fun updateRepeatingRequestInternal() {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val readerSurface = imageReader?.surface ?: return
        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(readerSurface)
            val preview = previewSurface
            if (preview != null && preview.isValid) {
                builder.addTarget(preview)
            }
            builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (torchEnabled && flashAvailable) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
            )
            session.setRepeatingRequest(builder.build(), null, handler)
            val outW = if (sensorOrientation == 90 || sensorOrientation == 270) currentFrameH else currentFrameW
            val outH = if (sensorOrientation == 90 || sensorOrientation == 270) currentFrameW else currentFrameH
            onStatsChanged(currentFps.get(), outW, outH, flashAvailable, null)
        } catch (e: Exception) {
            onStatsChanged(0, 0, 0, flashAvailable, "Stream error: ${e.message ?: "unknown"}")
        }
    }

    private fun closeCameraInternal() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        currentFps.set(0)
        onStatsChanged(0, 0, 0, false, null)
    }

    private fun processImage(image: Image) {
        val nowNs = System.nanoTime()
        val minIntervalNs = 1_000_000_000L / qualityPreset.targetFps.coerceIn(5, 30)
        if (nowNs - lastFrameEmitNs < minIntervalNs) return
        lastFrameEmitNs = nowNs

        val w = image.width
        val h = image.height
        val nv21Size = w * h * 3 / 2
        if (nv21Scratch.size != nv21Size) {
            nv21Scratch = ByteArray(nv21Size)
        }
        yuv420ToNv21(image, nv21Scratch)

        val rotation = when {
            sensorOrientation == 90 -> 90
            sensorOrientation == 270 -> 270
            sensorOrientation == 180 -> 180
            else -> 0
        }

        val finalData: ByteArray
        val outW: Int
        val outH: Int
        if (rotation == 0) {
            finalData = nv21Scratch
            outW = w
            outH = h
        } else {
            if (rotScratch.size != nv21Size) {
                rotScratch = ByteArray(nv21Size)
            }
            when (rotation) {
                90 -> {
                    rotateNv21Cw90(nv21Scratch, rotScratch, w, h)
                    outW = h
                    outH = w
                }
                270 -> {
                    rotateNv21Cw270(nv21Scratch, rotScratch, w, h)
                    outW = h
                    outH = w
                }
                else -> {
                    rotateNv21180(nv21Scratch, rotScratch, w, h)
                    outW = w
                    outH = h
                }
            }
            finalData = rotScratch
        }

        val out = ByteArrayOutputStream(32 * 1024)
        val ok = runCatching {
            YuvImage(finalData, ImageFormat.NV21, outW, outH, null)
                .compressToJpeg(Rect(0, 0, outW, outH), qualityPreset.jpegQuality, out)
        }.getOrDefault(false)
        if (!ok) return

        val jpeg = out.toByteArray()
        latestJpeg.set(jpeg)
        synchronized(frameLock) {
            frameSeq.incrementAndGet()
            frameLock.notifyAll()
        }

        fpsCounter++
        val nowMs = System.currentTimeMillis()
        if (fpsWindowStartMs == 0L) fpsWindowStartMs = nowMs
        if (nowMs - fpsWindowStartMs >= 1000L) {
            currentFps.set(fpsCounter)
            fpsCounter = 0
            fpsWindowStartMs = nowMs
            onStatsChanged(currentFps.get(), outW, outH, flashAvailable, null)
        }
    }

    private fun yuv420ToNv21(image: Image, out: ByteArray) {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        var pos = 0
        if (yPixelStride == 1 && yRowStride == w) {
            yBuf.position(0)
            yBuf.get(out, 0, w * h)
            pos = w * h
        } else {
            for (row in 0 until h) {
                val rowStart = row * yRowStride
                for (col in 0 until w) {
                    out[pos++] = yBuf.get(rowStart + col * yPixelStride)
                }
            }
        }

        val halfH = h / 2
        val halfW = w / 2
        for (row in 0 until halfH) {
            val uRow = row * uRowStride
            val vRow = row * vRowStride
            for (col in 0 until halfW) {
                out[pos++] = vBuf.get(vRow + col * vPixelStride)
                out[pos++] = uBuf.get(uRow + col * uPixelStride)
            }
        }
    }

    private fun rotateNv21Cw90(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
        val ySize = w * h
        for (y in 0 until h) {
            val rowOff = y * w
            val dstCol = h - 1 - y
            for (x in 0 until w) {
                dst[x * h + dstCol] = src[rowOff + x]
            }
        }
        val halfW = w / 2
        val halfH = h / 2
        for (y in 0 until halfH) {
            val srcRow = ySize + y * w
            val dx = (halfH - 1 - y) * 2
            for (x in 0 until halfW) {
                val srcIdx = srcRow + x * 2
                val dstIdx = ySize + x * h + dx
                dst[dstIdx] = src[srcIdx]
                dst[dstIdx + 1] = src[srcIdx + 1]
            }
        }
    }

    private fun rotateNv21Cw270(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
        val ySize = w * h
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                dst[(w - 1 - x) * h + y] = src[rowOff + x]
            }
        }
        val halfW = w / 2
        val halfH = h / 2
        for (y in 0 until halfH) {
            val srcRow = ySize + y * w
            val dx = y * 2
            for (x in 0 until halfW) {
                val srcIdx = srcRow + x * 2
                val dstIdx = ySize + (halfW - 1 - x) * h + dx
                dst[dstIdx] = src[srcIdx]
                dst[dstIdx + 1] = src[srcIdx + 1]
            }
        }
    }

    private fun rotateNv21180(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
        val ySize = w * h
        for (i in 0 until ySize) {
            dst[ySize - 1 - i] = src[i]
        }
        val halfW = w / 2
        val halfH = h / 2
        for (y in 0 until halfH) {
            val srcRow = ySize + y * w
            val dstRow = ySize + (halfH - 1 - y) * w
            for (x in 0 until halfW) {
                val srcIdx = srcRow + x * 2
                val dstIdx = dstRow + (halfW - 1 - x) * 2
                dst[dstIdx] = src[srcIdx]
                dst[dstIdx + 1] = src[srcIdx + 1]
            }
        }
    }
}
