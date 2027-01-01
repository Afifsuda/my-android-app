package app.cctv.hd

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.YuvImage
import android.graphics.drawable.GradientDrawable
import android.hardware.Camera
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {

    companion object {
        // Daftar model HP untuk masing-masing peran
        private val VIEWER_MODELS = setOf("vivo 1901")
        private val SENDER_MODELS = setOf("vivo 2007")

        // Konfigurasi port jaringan lokal (harus di Wi-Fi / hotspot yang sama)
        private const val DISCOVERY_PORT = 45454
        private const val CONTROL_PORT = 45455
        private const val AUDIO_PORT = 45456
        private const val VIDEO_PORT = 45457
        private const val SENDER_AUDIO_PORT = 45458

        private const val DISCOVERY_MSG = "CCTV_SENDER_HERE"

        // Konfigurasi audio Push-to-Talk (PCM 16kHz 16-bit mono)
        private const val SAMPLE_RATE = 16000
        private const val REQ_PERMISSIONS = 101
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newCachedThreadPool()
    private val videoSendExecutor = Executors.newSingleThreadExecutor()
    private val isSendingFrame = AtomicBoolean(false)

    // Elemen UI utama
    private lateinit var rootLayout: FrameLayout
    private lateinit var viewerScreen: FrameLayout
    private lateinit var viewerVideoView: ImageView
    private lateinit var viewerButtonContainer: FrameLayout
    private lateinit var micBtn: FrameLayout
    private lateinit var flashBtn: FrameLayout

    private lateinit var senderScreen: FrameLayout
    private lateinit var senderTextureView: TextureView
    private lateinit var senderStreamBtn: LinearLayout
    private lateinit var senderStreamLabel: TextView

    // State umum
    private val isDestroyedFlag = AtomicBoolean(false)
    private var isViewerRole = false
    private var isFlashOn = false
    private var isMicTalking = false
    private var isSenderStreaming = false

    // Koneksi jaringan lokal
    @Volatile
    private var senderAddress: InetAddress? = null
    @Volatile
    private var viewerAddress: InetAddress? = null
    @Volatile
    private var controlWriter: PrintWriter? = null
    private var discoverySocket: DatagramSocket? = null
    private var controlServerSocket: ServerSocket? = null
    private var videoServerSocket: ServerSocket? = null
    private var audioReceiveSocket: DatagramSocket? = null
    private var senderAudioReceiveSocket: DatagramSocket? = null

    // Hardware (Sender)
    @Suppress("DEPRECATION")
    private var legacyCamera: Camera? = null
    private var videoOutputStream: DataOutputStream? = null
    private val videoLock = Any()

    // Audio
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var senderAudioRecord: AudioRecord? = null
    private var viewerAudioTrack: AudioTrack? = null
    private val isSenderAudioStreaming = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Jaga layar tetap menyala selama aplikasi aktif
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // Bangun kedua layar
        buildViewerScreen()
        buildSenderScreen()

        rootLayout.addView(
            viewerScreen,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        rootLayout.addView(
            senderScreen,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(rootLayout)

        // Terapkan fullscreen setelah view terpasang agar aman dari NullPointerException
        rootLayout.post {
            hideSystemBars()
        }

        // Terapkan safe-area cutout secara dinamis
        applyDynamicInsets()

        // Tentukan peran berdasarkan model HP
        isViewerRole = when {
            isViewerDevice() -> true
            isSenderDevice() -> false
            else -> false
        }

        if (isViewerRole) {
            showViewerScreen()
            requestNeededPermissions(arrayOf(Manifest.permission.RECORD_AUDIO))
            startViewerDiscoveryAndConnect()
        } else {
            showSenderScreen()
            requestNeededPermissions(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
            startSenderServers()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        isDestroyedFlag.set(true)
        isMicTalking = false
        stopSenderStreaming()
        closeSocketsSafely()
        releaseAudioTrack()
        videoSendExecutor.shutdownNow()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun isViewerDevice(): Boolean {
        val currentModel = Build.MODEL?.trim() ?: ""
        return VIEWER_MODELS.any { it.equals(currentModel, ignoreCase = true) }
    }

    private fun isSenderDevice(): Boolean {
        val currentModel = Build.MODEL?.trim() ?: ""
        return SENDER_MODELS.any { it.equals(currentModel, ignoreCase = true) }
    }

    private fun requestNeededPermissions(perms: Array<String>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val missing = perms.filter {
                checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                requestPermissions(missing.toTypedArray(), REQ_PERMISSIONS)
            }
        }
    }

    /**
     * Fullscreen immersive sticky dengan fallback aman untuk semua versi Android.
     */
    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false)
                window.decorView.windowInsetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    return
                }
            }
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        } catch (_: Exception) {
            // Abaikan error dekorasi window agar tidak force close
        }
    }

    /**
     * Menyesuaikan posisi #viewer-button hanya terhadap displayCutout (poni/kamera).
     */
    private fun applyDynamicInsets() {
        rootLayout.setOnApplyWindowInsetsListener { _, insets ->
            val baseMargin = dp(16)
            var topCutout = 0
            var rightCutout = 0

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                insets.displayCutout?.let { cutout ->
                    topCutout = cutout.safeInsetTop
                    rightCutout = cutout.safeInsetRight
                }
            }

            (viewerButtonContainer.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.topMargin = baseMargin + topCutout
                lp.rightMargin = baseMargin + rightCutout
                viewerButtonContainer.layoutParams = lp
            }
            insets
        }
    }

    // ==================== BUILD UI: SCREEN_VIEWER ====================

    private fun buildViewerScreen() {
        viewerScreen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // Wadah video 16:9 di tengah layar (menerima frame lokal dari Sender)
        viewerVideoView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
        }
        viewerScreen.addView(
            viewerVideoView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        // #viewer-button (Capsule UI di pojok kanan atas)
        viewerButtonContainer = FrameLayout(this)
        val capsule = createCapsuleContainer()

        // Tombol Mic (Push to Talk)
        micBtn = createCircleButton("MIC").apply {
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startPushToTalk()
        // Tombol Mic (Toggle On / Off sekali pencet)
        micBtn = createCircleButton("MIC").apply {
            setOnClickListener {
                if (isMicTalking) {
                    stopPushToTalk()
                } else {
                    startPushToTalk()
                }
            }
        }

        // Tombol Flashlight (Toggle On / Off ke Sender)
        flashBtn = createCircleButton("FLASH").apply {
            setOnClickListener {
                isFlashOn = !isFlashOn
                updateFlashButtonUi(isFlashOn)
                sendControlCommand(if (isFlashOn) "FLASH:ON" else "FLASH:OFF")
            }
        }

        capsule.addView(micBtn, LinearLayout.LayoutParams(dp(36), dp(36)))
        val spacer = View(this)
        capsule.addView(spacer, LinearLayout.LayoutParams(dp(8), dp(1)))
        capsule.addView(flashBtn, LinearLayout.LayoutParams(dp(36), dp(36)))

        viewerButtonContainer.addView(
            capsule,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val btnLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp(16)
            rightMargin = dp(16)
        }
        viewerScreen.addView(viewerButtonContainer, btnLp)
    }

    // ==================== BUILD UI: SCREEN_SENDER ====================

    private fun buildSenderScreen() {
        senderScreen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // Surface kecil agar hardware kamera selalu aktif mengirim preview frame
        senderTextureView = TextureView(this).apply {
            alpha = 0.01f
        }
        senderScreen.addView(
            senderTextureView,
            FrameLayout.LayoutParams(dp(1), dp(1), Gravity.TOP or Gravity.START)
        )

        val capsule = createCapsuleContainer()
        senderStreamBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(22), 0, dp(22), 0)
            background = createPillBackground(
                topColor = Color.parseColor("#FFFFFF"),
                bottomColor = Color.parseColor("#F8FAFC"),
                strokeColor = Color.WHITE
            )
            elevation = dp(2).toFloat()
            setOnClickListener {
                toggleSenderStreaming()
            }
        }

        senderStreamLabel = TextView(this).apply {
            text = "Mulai Kamera & Audio"
            textSize = 14f
            setTextColor(Color.parseColor("#334155"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        senderStreamBtn.addView(senderStreamLabel)

        capsule.addView(
            senderStreamBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(44)
            )
        )

        senderScreen.addView(
            capsule,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
    }

    private fun showViewerScreen() {
        viewerScreen.visibility = View.VISIBLE
        senderScreen.visibility = View.GONE
    }

    private fun showSenderScreen() {
        senderScreen.visibility = View.VISIBLE
        viewerScreen.visibility = View.GONE
    }

    // ==================== STYLE HELPERS (1:1 CAPSULE UI) ====================

    private fun createCapsuleContainer(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = createPillBackground(
                topColor = Color.parseColor("#E2E8F0"),
                bottomColor = Color.parseColor("#E6CBD5E1"),
                strokeColor = Color.parseColor("#5994A3B8")
            )
            elevation = dp(6).toFloat()
        }
    }

    private fun createCircleButton(type: String): FrameLayout {
        val label = TextView(this).apply {
            text = if (type == "MIC") "🎙" else "🔦"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#334155"))
        }
        return FrameLayout(this).apply {
            tag = label
            background = createPillBackground(
                topColor = Color.parseColor("#FFFFFF"),
                bottomColor = Color.parseColor("#F8FAFC"),
                strokeColor = Color.WHITE
            )
            elevation = dp(2).toFloat()
            addView(
                label,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            )
        }
    }

    private fun createPillBackground(
        topColor: Int,
        bottomColor: Int,
        strokeColor: Int
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(topColor, bottomColor)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999).toFloat()
            setStroke(dp(1), strokeColor)
        }
    }

    private fun updateMicButtonUi(active: Boolean) {
        val label = micBtn.tag as? TextView
        if (active) {
            micBtn.background = createPillBackground(
                Color.parseColor("#0F172A"),
                Color.parseColor("#0F172A"),
                Color.parseColor("#0F172A")
            )
            micBtn.scaleX = 0.94f
            micBtn.scaleY = 0.94f
            label?.setTextColor(Color.WHITE)
        } else {
            micBtn.background = createPillBackground(
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            micBtn.scaleX = 1f
            micBtn.scaleY = 1f
            label?.setTextColor(Color.parseColor("#334155"))
        }
    }

    private fun updateFlashButtonUi(on: Boolean) {
        val label = flashBtn.tag as? TextView
        if (on) {
            flashBtn.background = createPillBackground(
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF")
            )
            label?.setTextColor(Color.WHITE)
        } else {
            flashBtn.background = createPillBackground(
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            label?.setTextColor(Color.parseColor("#334155"))
        }
    }

    private fun updateSenderButtonUi(streaming: Boolean) {
        if (streaming) {
            senderStreamBtn.background = createPillBackground(
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF")
            )
            senderStreamLabel.setTextColor(Color.WHITE)
            senderStreamLabel.text = "Hentikan Kamera & Audio"
        } else {
            senderStreamBtn.background = createPillBackground(
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            senderStreamLabel.setTextColor(Color.parseColor("#334155"))
            senderStreamLabel.text = "Mulai Kamera & Audio"
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    // ==================== SENDER: DISCOVERY, SIGNALING, AUDIO, VIDEO ====================

    private fun startSenderServers() {
        // 1. Broadcast keberadaan Sender di jaringan lokal setiap 1.5 detik
        ioExecutor.execute {
            try {
                val socket = DatagramSocket().apply { broadcast = true }
                discoverySocket = socket
                val data = DISCOVERY_MSG.toByteArray(Charsets.UTF_8)
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                while (!isDestroyedFlag.get()) {
                    try {
                        val packet = DatagramPacket(data, data.size, broadcastAddr, DISCOVERY_PORT)
                        socket.send(packet)
                    } catch (_: Exception) {
                    }
                    Thread.sleep(1500)
                }
            } catch (_: Exception) {
            }
        }

        // 2. TCP Control Server (menerima perintah FLASH:ON / FLASH:OFF dari Viewer)
        ioExecutor.execute {
            try {
                val server = ServerSocket(CONTROL_PORT)
                controlServerSocket = server
                while (!isDestroyedFlag.get()) {
                    val client = server.accept()
                    ioExecutor.execute { handleControlClient(client) }
                }
            } catch (_: Exception) {
            }
        }

        // 3. UDP Audio Receiver (menerima suara Push-to-Talk dari Viewer)
        ioExecutor.execute {
            try {
                val socket = DatagramSocket(AUDIO_PORT)
                audioReceiveSocket = socket
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, 4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                audioTrack = track
                track.play()

                val buffer = ByteArray(4096)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    track.write(packet.data, 0, packet.length)
                }
            } catch (_: Exception) {
            }
        }

        // 4. TCP Video Server (mengirim frame kamera JPEG ke Viewer saat streaming aktif)
        ioExecutor.execute {
            try {
                val server = ServerSocket(VIDEO_PORT)
                videoServerSocket = server
                while (!isDestroyedFlag.get()) {
                    val client = server.accept()
                    client.tcpNoDelay = true
                    synchronized(videoLock) {
                        try {
                            videoOutputStream?.close()
                        } catch (_: Exception) {
                        }
                        videoOutputStream = DataOutputStream(client.getOutputStream())
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handleControlClient(client: Socket) {
        try {
            viewerAddress = client.inetAddress
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            while (!isDestroyedFlag.get()) {
                val cmd = reader.readLine() ?: break
                when (cmd.trim()) {
                    "FLASH:ON" -> setSenderFlash(true)
                    "FLASH:OFF" -> setSenderFlash(false)
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun setSenderFlash(enable: Boolean) {
        isFlashOn = enable
        val cam = legacyCamera
        if (cam != null) {
            try {
                val params = cam.parameters
                params.flashMode = if (enable) {
                    Camera.Parameters.FLASH_MODE_TORCH
                } else {
                    Camera.Parameters.FLASH_MODE_OFF
                }
                cam.parameters = params
                return
            } catch (_: Exception) {
            }
        }

        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId != null) {
                cm.setTorchMode(cameraId, enable)
            }
        } catch (_: Exception) {
        }
    }

    private fun toggleSenderStreaming() {
        if (!isSenderStreaming) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNeededPermissions(arrayOf(Manifest.permission.CAMERA))
                return
            }
            startSenderStreaming()
        } else {
            stopSenderStreaming()
        }
    }

    @Suppress("DEPRECATION")
    private fun startSenderStreaming() {
        isSenderStreaming = true
        updateSenderButtonUi(true)
        startSenderAudioStream()

        val surfaceTex = senderTextureView.surfaceTexture
        if (surfaceTex != null) {
            openAndStartCamera(surfaceTex)
        } else {
            senderTextureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(
                    surface: SurfaceTexture,
                    width: Int,
                    height: Int
                ) {
                    if (isSenderStreaming && legacyCamera == null) {
                        openAndStartCamera(surface)
                    }
                }

                override fun onSurfaceTextureSizeChanged(
                    surface: SurfaceTexture,
                    width: Int,
                    height: Int
                ) {}

                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun openAndStartCamera(surface: SurfaceTexture) {
        ioExecutor.execute {
            try {
                val cam = Camera.open(Camera.CameraInfo.CAMERA_FACING_BACK)
                legacyCamera = cam
                val params = cam.parameters
                params.previewFormat = ImageFormat.NV21

                // Prioritaskan 1080p (1920x1080), lalu ukuran 16:9 lain yang paling tinggi
                val supportedSizes = params.supportedPreviewSizes
                val targetRatio = 16f / 9f
                val chosenSize = supportedSizes.firstOrNull { it.width == 1920 && it.height == 1080 }
                    ?: supportedSizes
                        .filter { Math.abs(it.width.toFloat() / it.height.toFloat() - targetRatio) < 0.05f && it.width <= 1920 }
                        .maxByOrNull { it.width }
                    ?: params.previewSize
                params.setPreviewSize(chosenSize.width, chosenSize.height)

                // Set target FPS kamera ke 30fps (nilai dalam skala 1000 di Camera API)
                val targetFps = 30000
                val bestFpsRange = params.supportedPreviewFpsRange
                    ?.filter { it[0] <= targetFps && it[1] >= targetFps }
                    ?.minByOrNull { it[1] - it[0] }
                if (bestFpsRange != null) {
                    params.setPreviewFpsRange(bestFpsRange[0], bestFpsRange[1])
                }

                if (isFlashOn) {
                    params.flashMode = Camera.Parameters.FLASH_MODE_TORCH
                }
                cam.parameters = params
                cam.setPreviewTexture(surface)

                val frameWidth = chosenSize.width
                val frameHeight = chosenSize.height
                var lastSentTime = 0L

                cam.setPreviewCallback { data, _ ->
                    if (!isSenderStreaming || data == null) return@setPreviewCallback
                    val now = System.currentTimeMillis()
                    if (now - lastSentTime < 33L) return@setPreviewCallback // ~30 fps
                    if (videoOutputStream == null) return@setPreviewCallback
                    if (!isSendingFrame.compareAndSet(false, true)) return@setPreviewCallback

                    lastSentTime = now
                    val copy = data.clone()

                    // Kirim di background thread agar terhindar dari NetworkOnMainThreadException
                    videoSendExecutor.execute {
                        try {
                            val out = videoOutputStream ?: return@execute
                            val yuv = YuvImage(copy, ImageFormat.NV21, frameWidth, frameHeight, null)
                            val baos = ByteArrayOutputStream()
                            yuv.compressToJpeg(Rect(0, 0, frameWidth, frameHeight), 55, baos)
                            val jpegBytes = baos.toByteArray()

                            synchronized(videoLock) {
                                out.writeInt(jpegBytes.size)
                                out.write(jpegBytes)
                                out.flush()
                            }
                        } catch (_: Exception) {
                            synchronized(videoLock) {
                                try {
                                    videoOutputStream?.close()
                                } catch (_: Exception) {
                                }
                                videoOutputStream = null
                            }
                        } finally {
                            isSendingFrame.set(false)
                        }
                    }
                }
                cam.startPreview()
            } catch (_: Exception) {
                mainHandler.post {
                    stopSenderStreaming()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun stopSenderStreaming() {
        isSenderStreaming = false
        isSendingFrame.set(false)
        stopSenderAudioStream()
        mainHandler.post {
    private fun startSenderAudioStream() {
        if (!isSenderAudioStreaming.compareAndSet(false, true)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            isSenderAudioStreaming.set(false)
            return
        }

        ioExecutor.execute {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf, 2048)
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                senderAudioRecord = recorder
                DatagramSocket().use { udpSocket ->
                    val buffer = ByteArray(1024)
                    recorder.startRecording()
                    while (isSenderAudioStreaming.get() && isSenderStreaming && !isDestroyedFlag.get()) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        val target = viewerAddress
                        if (read > 0 && target != null) {
                            val packet = DatagramPacket(buffer, read, target, SENDER_AUDIO_PORT)
                            udpSocket.send(packet)
                        }
                    }
                    recorder.stop()
                }
            } catch (_: Exception) {
            } finally {
                isSenderAudioStreaming.set(false)
                try {
                    senderAudioRecord?.release()
                } catch (_: Exception) {
                }
                senderAudioRecord = null
            }
        }
    }

    private fun stopSenderAudioStream() {
        isSenderAudioStreaming.set(false)
    }

    // ==================== VIEWER: DISCOVERY, SIGNALING, AUDIO, VIDEO ====================

    private fun startViewerDiscoveryAndConnect() {
        // Receiver audio dari Sender (diputar terus selama streaming aktif)
        ioExecutor.execute {
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(SENDER_AUDIO_PORT))
                }
                senderAudioReceiveSocket = socket
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, 4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                viewerAudioTrack = track
                track.play()

                val buffer = ByteArray(4096)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    track.write(packet.data, 0, packet.length)
                }
            } catch (_: Exception) {
            }
        }

        ioExecutor.execute {
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                discoverySocket = socket
                val buf = ByteArray(256)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                    if (msg == DISCOVERY_MSG) {
                        val addr = packet.address
                        if (senderAddress == null || senderAddress != addr) {
                            senderAddress = addr
                            connectViewerControl(addr)
                            connectViewerVideo(addr)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun connectViewerControl(addr: InetAddress) {
        ioExecutor.execute {
            try {
                val socket = Socket(addr, CONTROL_PORT)
                controlWriter = PrintWriter(socket.getOutputStream(), true)
            } catch (_: Exception) {
                controlWriter = null
            }
        }
    }

    private fun connectViewerVideo(addr: InetAddress) {
        ioExecutor.execute {
            while (!isDestroyedFlag.get() && senderAddress == addr) {
                try {
                    Socket(addr, VIDEO_PORT).use { socket ->
                        socket.tcpNoDelay = true
                        val dis = DataInputStream(socket.getInputStream())
                        while (!isDestroyedFlag.get()) {
                            val len = dis.readInt()
                            if (len <= 0 || len > 5_000_000) break
                            val bytes = ByteArray(len)
                            dis.readFully(bytes)
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) {
                                mainHandler.post {
                                    viewerVideoView.setImageBitmap(bmp)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    try {
                        Thread.sleep(1000)
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }
    }

    private fun sendControlCommand(cmd: String) {
        ioExecutor.execute {
            try {
                controlWriter?.println(cmd)
            } catch (_: Exception) {
            }
        }
    }

    private fun startPushToTalk() {
        if (isMicTalking) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNeededPermissions(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }

        isMicTalking = true
        updateMicButtonUi(true)

        ioExecutor.execute {
            val target = senderAddress ?: return@execute
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf, 2048)
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                audioRecord = recorder
                DatagramSocket().use { udpSocket ->
                    val buffer = ByteArray(1024)
                    recorder.startRecording()
                    while (isMicTalking && !isDestroyedFlag.get()) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        if (read > 0) {
                            val packet = DatagramPacket(buffer, read, target, AUDIO_PORT)
                            udpSocket.send(packet)
                        }
                    }
                    recorder.stop()
                }
            } catch (_: Exception) {
            } finally {
                try {
                    audioRecord?.release()
                } catch (_: Exception) {
                }
                audioRecord = null
            }
        }
    }

    private fun stopPushToTalk() {
        isMicTalking = false
        updateMicButtonUi(false)
    }

    // ==================== CLEANUP ====================

    private fun closeSocketsSafely() {
        try { discoverySocket?.close() } catch (_: Exception) {}
        try { controlServerSocket?.close() } catch (_: Exception) {}
        try { videoServerSocket?.close() } catch (_: Exception) {}
        try { audioReceiveSocket?.close() } catch (_: Exception) {}
        try { senderAudioReceiveSocket?.close() } catch (_: Exception) {}
        synchronized(videoLock) {
            try { videoOutputStream?.close() } catch (_: Exception) {}
            videoOutputStream = null
        }
    }

    private fun releaseAudioTrack() {
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
        try {
            viewerAudioTrack?.stop()
            viewerAudioTrack?.release()
        } catch (_: Exception) {
        }
        viewerAudioTrack = null
    }
}