package app.cctv.hd

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.YuvImage
import android.hardware.Camera
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Mengelola kamera legacy (NV21, flash, focus), MediaCodec encoder/decoder (H.264/H.265),
 * kompresi/dekode JPEG 80%, serta kontrol bitrate dinamis (400 kbps – 8 Mbps).
 */
@Suppress("DEPRECATION")
class VideoCodecManager(
    private val mainHandler: Handler,
    private val ioExecutor: ExecutorService,
    private val videoEncodeExecutor: ExecutorService,
    private val isDestroyedFlag: AtomicBoolean,
    private val isSenderStreaming: AtomicBoolean,
    private val onSendVideoPacket: (type: Int, data: ByteArray) -> Unit,
    private val onJpegFrameDecoded: (Bitmap) -> Unit,
    private val onCameraStartFailed: () -> Unit
) {
    @Volatile var viewerCodecMode: VideoCodecMode = VideoCodecMode.AVC
        private set
    @Volatile private var senderCodecMode: VideoCodecMode = VideoCodecMode.AVC

    // State kamera Sender
    @Volatile private var legacyCamera: Camera? = null
    @Volatile private var previewWidth = 1280
    @Volatile private var previewHeight = 720

    // State encoder/decoder H.264 / H.265 & JPEG
    @Volatile private var videoEncoder: MediaCodec? = null
    @Volatile private var encoderConfigBytes: ByteArray? = null
    @Volatile private var lastCsdBytes: ByteArray? = null
    @Volatile private var activeSenderMime: String = CctvConfig.VIDEO_MIME_AVC
    @Volatile private var activeViewerMime: String = CctvConfig.VIDEO_MIME_AVC
    @Volatile private var viewerSurface: Surface? = null
    @Volatile private var videoDecoder: MediaCodec? = null
    @Volatile private var isDecoderConfigured = false

    // State bitrate dinamis
    @Volatile private var currentBitrate = CctvConfig.INITIAL_BITRATE
    @Volatile private var lastBitrateAdjustTimeMs = 0L
    @Volatile private var slowSendCount = 0
    @Volatile private var fastSendCount = 0

    private val isJpegRendering = AtomicBoolean(false)
    private val isEncodingFrame = AtomicBoolean(false)
    private var nv21Buffer: ByteArray? = null
    private var nv12Buffer: ByteArray? = null
    private val encoderLock = Any()
    private val decoderLock = Any()
    private var encoderStartTimeNs = 0L

    fun onViewerSurfaceAvailable(surface: SurfaceTexture) {
        viewerSurface = Surface(surface)
        if (viewerCodecMode != VideoCodecMode.JPEG) {
            lastCsdBytes?.let { csd ->
                ioExecutor.execute { configureVideoDecoder(csd) }
            }
        }
    }

    fun onViewerSurfaceDestroyed() {
        releaseVideoDecoder()
        viewerSurface?.release()
        viewerSurface = null
    }

    fun cycleViewerCodecMode(): VideoCodecMode {
        val nextMode = when (viewerCodecMode) {
            VideoCodecMode.AVC -> VideoCodecMode.HEVC
            VideoCodecMode.HEVC -> VideoCodecMode.JPEG
            VideoCodecMode.JPEG -> VideoCodecMode.AVC
        }
        viewerCodecMode = nextMode
        // Reset decoder segera agar frame dari codec lama tidak nyangkut ke decoder baru
        releaseVideoDecoder()
        lastCsdBytes = null
        if (nextMode != VideoCodecMode.JPEG) {
            activeViewerMime = if (nextMode == VideoCodecMode.HEVC) {
                CctvConfig.VIDEO_MIME_HEVC
            } else {
                CctvConfig.VIDEO_MIME_AVC
            }
        }
        return nextMode
    }

    fun getEncoderConfigPacket(): Pair<Int, ByteArray>? {
        val cfg = encoderConfigBytes ?: return null
        val cfgType = if (activeSenderMime == CctvConfig.VIDEO_MIME_HEVC) {
            CctvConfig.PACKET_CONFIG_HEVC
        } else {
            CctvConfig.PACKET_CONFIG_AVC
        }
        return cfgType to cfg
    }

    fun switchSenderCodec(mode: VideoCodecMode) {
        if (senderCodecMode == mode) return
        senderCodecMode = mode
        if (mode == VideoCodecMode.JPEG) {
            videoEncodeExecutor.execute { releaseVideoEncoder() }
            return
        }

        val mime = if (mode == VideoCodecMode.HEVC) {
            CctvConfig.VIDEO_MIME_HEVC
        } else {
            CctvConfig.VIDEO_MIME_AVC
        }
        activeSenderMime = mime
        if (!isSenderStreaming.get()) return
        videoEncodeExecutor.execute {
            try {
                setupVideoEncoder(previewWidth, previewHeight)
            } catch (_: Exception) {
                // Fallback ke H.264 jika encoder H.265 tidak didukung perangkat
                if (mime == CctvConfig.VIDEO_MIME_HEVC) {
                    senderCodecMode = VideoCodecMode.AVC
                    activeSenderMime = CctvConfig.VIDEO_MIME_AVC
                    try {
                        setupVideoEncoder(previewWidth, previewHeight)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun setFlash(enabled: Boolean) {
        mainHandler.post {
            try {
                val cam = legacyCamera
                if (cam != null) {
                    val params = cam.parameters
                    params.flashMode = if (enabled) {
                        Camera.Parameters.FLASH_MODE_TORCH
                    } else {
                        Camera.Parameters.FLASH_MODE_OFF
                    }
                    cam.parameters = params
                }
            } catch (_: Exception) {
            }
        }
    }

    fun triggerFocus(normX: Float, normY: Float) {
        mainHandler.post {
            try {
                val cam = legacyCamera ?: return@post
                val params = cam.parameters
                if (params.maxNumFocusAreas <= 0) return@post

                val cx = (normX * 2000f - 1000f).toInt().coerceIn(-900, 900)
                val cy = (normY * 2000f - 1000f).toInt().coerceIn(-900, 900)
                val focusRect = Rect(cx - 100, cy - 100, cx + 100, cy + 100)

                val supported = params.supportedFocusModes
                if (supported.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
                    params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
                }
                params.focusAreas = listOf(Camera.Area(focusRect, 1000))
                if (params.maxNumMeteringAreas > 0) {
                    params.meteringAreas = listOf(Camera.Area(focusRect, 1000))
                }
                cam.cancelAutoFocus()
                cam.parameters = params
                cam.autoFocus { _, _ -> }
            } catch (_: Exception) {
            }
        }
    }

    fun hasActiveCamera(): Boolean = legacyCamera != null

    fun openAndStartCamera(surfaceTexture: SurfaceTexture) {
        try {
            val cam = Camera.open()
            legacyCamera = cam
            val params = cam.parameters

            val bestSize = params.supportedPreviewSizes
                .filter { it.width >= 640 && it.height >= 360 }
                .minByOrNull { abs(it.width - 1280) + abs(it.height - 720) }
                ?: params.supportedPreviewSizes.first()

            previewWidth = bestSize.width
            previewHeight = bestSize.height
            params.setPreviewSize(previewWidth, previewHeight)
            params.previewFormat = ImageFormat.NV21
            if (params.supportedFocusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO
            }
            cam.parameters = params

            if (senderCodecMode != VideoCodecMode.JPEG) {
                setupVideoEncoder(previewWidth, previewHeight)
            }

            cam.setPreviewTexture(surfaceTexture)
            cam.setPreviewCallback { data, _ ->
                if (isSenderStreaming.get() && data != null) {
                    // Lewati frame baru jika frame sebelumnya masih diproses agar antrean RAM tidak menumpuk
                    if (!isEncodingFrame.compareAndSet(false, true)) return@setPreviewCallback
                    val w = previewWidth
                    val h = previewHeight
                    val buf = nv21Buffer?.takeIf { it.size == data.size }
                        ?: ByteArray(data.size).also { nv21Buffer = it }
                    System.arraycopy(data, 0, buf, 0, data.size)
                    videoEncodeExecutor.execute {
                        try {
                            if (senderCodecMode == VideoCodecMode.JPEG) {
                                val yuv = YuvImage(buf, ImageFormat.NV21, w, h, null)
                                val baos = ByteArrayOutputStream()
                                yuv.compressToJpeg(Rect(0, 0, w, h), CctvConfig.JPEG_QUALITY, baos)
                                onSendVideoPacket(CctvConfig.PACKET_JPEG_FRAME, baos.toByteArray())
                            } else {
                                encodeAndSendFrame(buf, w, h)
                            }
                        } catch (_: Exception) {
                        } finally {
                            isEncodingFrame.set(false)
                        }
                    }
                }
            }
            cam.startPreview()
        } catch (_: Exception) {
            onCameraStartFailed()
        }
    }

    fun stopCameraAndEncoder(syncRelease: Boolean = false) {
        isEncodingFrame.set(false)
        // Hentikan kamera terlebih dahulu agar tidak ada callback frame baru saat encoder dilepas
        try {
            legacyCamera?.setPreviewCallback(null)
            legacyCamera?.stopPreview()
            legacyCamera?.release()
        } catch (_: Exception) {
        }
        legacyCamera = null

        if (syncRelease) {
            releaseVideoEncoder()
        } else {
            try {
                videoEncodeExecutor.execute { releaseVideoEncoder() }
            } catch (_: Exception) {
                releaseVideoEncoder()
            }
        }
    }

    /**
     * Menyesuaikan bitrate encoder secara dinamis berdasarkan latensi pengiriman TCP.
     */
    fun adjustDynamicBitrate(sendDurationMs: Long) {
        if (senderCodecMode == VideoCodecMode.JPEG) return

        // > 25ms menandakan antrean buffer TCP mulai penuh (jaringan melambat)
        if (sendDurationMs > 25L) {
            slowSendCount++
            fastSendCount = 0
        } else if (sendDurationMs < 8L) {
            fastSendCount++
            slowSendCount = 0
        }

        val now = System.currentTimeMillis()
        if (now - lastBitrateAdjustTimeMs < CctvConfig.BITRATE_ADJUST_INTERVAL_MS) return

        val newBitrate = when {
            slowSendCount >= 3 ->
                (currentBitrate - CctvConfig.BITRATE_STEP_DOWN).coerceAtLeast(CctvConfig.MIN_BITRATE)
            fastSendCount >= 15 ->
                (currentBitrate + CctvConfig.BITRATE_STEP_UP).coerceAtMost(CctvConfig.MAX_BITRATE)
            else -> currentBitrate
        }

        if (newBitrate != currentBitrate) {
            currentBitrate = newBitrate
            lastBitrateAdjustTimeMs = now
            slowSendCount = 0
            fastSendCount = 0
            applyEncoderBitrate(newBitrate)
        }
    }

    fun onVideoPacketReceived(type: Int, data: ByteArray) {
        when (type) {
            CctvConfig.PACKET_CONFIG_AVC, CctvConfig.PACKET_CONFIG_HEVC -> {
                activeViewerMime = if (type == CctvConfig.PACKET_CONFIG_HEVC) {
                    CctvConfig.VIDEO_MIME_HEVC
                } else {
                    CctvConfig.VIDEO_MIME_AVC
                }
                lastCsdBytes = data
                val expectedMode = if (type == CctvConfig.PACKET_CONFIG_HEVC) {
                    VideoCodecMode.HEVC
                } else {
                    VideoCodecMode.AVC
                }
                if (viewerCodecMode == expectedMode) {
                    configureVideoDecoder(data)
                }
            }
            CctvConfig.PACKET_JPEG_FRAME -> {
                if (viewerCodecMode == VideoCodecMode.JPEG && isJpegRendering.compareAndSet(false, true)) {
                    try {
                        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size)
                        if (bmp != null) {
                            mainHandler.post {
                                try {
                                    if (!isDestroyedFlag.get() && viewerCodecMode == VideoCodecMode.JPEG) {
                                        onJpegFrameDecoded(bmp)
                                    }
                                } catch (_: Exception) {
                                } finally {
                                    isJpegRendering.set(false)
                                }
                            }
                        } else {
                            isJpegRendering.set(false)
                        }
                    } catch (_: Exception) {
                        isJpegRendering.set(false)
                    } catch (_: OutOfMemoryError) {
                        isJpegRendering.set(false)
                    }
                }
            }
            else -> {
                if (viewerCodecMode != VideoCodecMode.JPEG) {
                    if (!isDecoderConfigured) {
                        lastCsdBytes?.let { configureVideoDecoder(it) }
                    }
                    decodeVideoFrame(data)
                }
            }
        }
    }

    fun releaseVideoDecoder() {
        synchronized(decoderLock) {
            isDecoderConfigured = false
            val dec = videoDecoder
            videoDecoder = null
            try {
                dec?.stop()
            } catch (_: Exception) {
            }
            try {
                dec?.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun setupVideoEncoder(width: Int, height: Int) {
        releaseVideoEncoder()
        encoderConfigBytes = null
        currentBitrate = CctvConfig.INITIAL_BITRATE
        slowSendCount = 0
        fastSendCount = 0
        lastBitrateAdjustTimeMs = System.currentTimeMillis()
        encoderStartTimeNs = System.nanoTime()

        val format = MediaFormat.createVideoFormat(activeSenderMime, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            )
            setInteger(MediaFormat.KEY_BIT_RATE, currentBitrate)
            setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
            )
            setInteger(MediaFormat.KEY_FRAME_RATE, CctvConfig.TARGET_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, CctvConfig.I_FRAME_INTERVAL)
        }

        val codec = MediaCodec.createEncoderByType(activeSenderMime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        synchronized(encoderLock) {
            videoEncoder = codec
        }
    }

    private fun applyEncoderBitrate(bitrateBps: Int) {
        synchronized(encoderLock) {
            val encoder = videoEncoder ?: return
            try {
                val params = Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitrateBps)
                }
                encoder.setParameters(params)
            } catch (_: Exception) {
            }
        }
    }

    private fun encodeAndSendFrame(nv21: ByteArray, width: Int, height: Int) {
        if (!isSenderStreaming.get()) return
        synchronized(encoderLock) {
            val encoder = videoEncoder ?: return
            try {
                val nv12 = nv21ToNv12(nv21, width, height)
                val inputIndex = encoder.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    val inputBuffer = encoder.getInputBuffer(inputIndex)
                    inputBuffer?.clear()
                    inputBuffer?.put(nv12)
                    val ptsUs = (System.nanoTime() - encoderStartTimeNs) / 1000L
                    encoder.queueInputBuffer(inputIndex, 0, nv12.size, ptsUs, 0)
                }

                val bufferInfo = MediaCodec.BufferInfo()
                var outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
                while (outputIndex >= 0) {
                    val outputBuffer = encoder.getOutputBuffer(outputIndex)
                    if (outputBuffer != null && bufferInfo.size > 0) {
                        val outData = ByteArray(bufferInfo.size)
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        outputBuffer.get(outData)

                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val packetType = when {
                            isConfig && activeSenderMime == CctvConfig.VIDEO_MIME_HEVC ->
                                CctvConfig.PACKET_CONFIG_HEVC
                            isConfig -> CctvConfig.PACKET_CONFIG_AVC
                            else -> CctvConfig.PACKET_VIDEO_FRAME
                        }
                        if (isConfig) {
                            encoderConfigBytes = outData
                        }
                        onSendVideoPacket(packetType, outData)
                    }
                    encoder.releaseOutputBuffer(outputIndex, false)
                    outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseVideoEncoder() {
        synchronized(encoderLock) {
            val enc = videoEncoder
            videoEncoder = null
            try {
                enc?.stop()
            } catch (_: Exception) {
            }
            try {
                enc?.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun configureVideoDecoder(csd: ByteArray) {
        val surface = viewerSurface ?: return
        synchronized(decoderLock) {
            releaseVideoDecoder()
            try {
                val format = MediaFormat.createVideoFormat(activeViewerMime, 1280, 720).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                }
                val decoder = MediaCodec.createDecoderByType(activeViewerMime)
                decoder.configure(format, surface, null, 0)
                decoder.start()
                videoDecoder = decoder
                isDecoderConfigured = true
            } catch (_: Exception) {
                isDecoderConfigured = false
            }
        }
    }

    private fun decodeVideoFrame(frame: ByteArray) {
        synchronized(decoderLock) {
            val decoder = videoDecoder ?: return
            if (!isDecoderConfigured) return
            try {
                val inputIndex = decoder.dequeueInputBuffer(15000)
                if (inputIndex >= 0) {
                    val inputBuffer = decoder.getInputBuffer(inputIndex)
                    inputBuffer?.clear()
                    inputBuffer?.put(frame)
                    decoder.queueInputBuffer(inputIndex, 0, frame.size, System.nanoTime() / 1000L, 0)
                }

                val info = MediaCodec.BufferInfo()
                var outputIndex = decoder.dequeueOutputBuffer(info, 0)
                while (outputIndex >= 0) {
                    decoder.releaseOutputBuffer(outputIndex, true)
                    outputIndex = decoder.dequeueOutputBuffer(info, 0)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun nv21ToNv12(nv21: ByteArray, width: Int, height: Int): ByteArray {
        val frameSize = width * height
        val nv12 = nv12Buffer?.takeIf { it.size == nv21.size }
            ?: ByteArray(nv21.size).also { nv12Buffer = it }
        System.arraycopy(nv21, 0, nv12, 0, frameSize)
        var i = frameSize
        while (i < nv21.size - 1) {
            nv12[i] = nv21[i + 1]
            nv12[i + 1] = nv21[i]
            i += 2
        }
        return nv12
    }
}