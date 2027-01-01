package app.cctv.hd

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.Camera
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.BufferedReader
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

        // Konfigurasi audio High Quality (PCM 48kHz 16-bit mono)
        private const val SAMPLE_RATE = 48000
        private const val REQ_PERMISSIONS = 101
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newCachedThreadPool()
    private val videoSendExecutor = Executors.newSingleThreadExecutor()
    private val isSendingFrame = AtomicBoolean(false)

    // Elemen UI utama
    private lateinit var rootLayout: FrameLayout
    private lateinit var viewerScreen: FrameLayout
    private lateinit var viewerVideoView: TextureView
    private lateinit var focusIndicatorView: View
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

    // Flag anti-dengung (half-duplex otomatis saat mic Viewer aktif)
    private val isViewerMicActiveOnSender = AtomicBoolean(false)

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
    private var videoEncoder: MediaCodec? = null
    private var videoOutputStream: DataOutputStream? = null
    private val videoLock = Any()
    private var encoderStartTimeNs = 0L
    @Volatile
    private var cachedSpsPps: ByteArray? = null
    private val needSendConfig = AtomicBoolean(true)

    // Hardware (Viewer)
    private var viewerSurface: Surface? = null
    private var videoDecoder: MediaCodec? = null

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

        // Wadah video H.264 16:9 di tengah layar (di-render langsung ke Surface oleh MediaCodec)
        viewerVideoView = object : TextureView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxW = View.MeasureSpec.getSize(widthMeasureSpec)
                val maxH = View.MeasureSpec.getSize(heightMeasureSpec)
                val targetRatio = 16f / 9f
                val measuredW: Int
                val measuredH: Int
                if (maxW.toFloat() / maxH.toFloat() > targetRatio) {
                    measuredH = maxH
                    measuredW = (maxH * targetRatio).toInt()
                } else {
                    measuredW = maxW
                    measuredH = (maxW / targetRatio).toInt()
                }
                setMeasuredDimension(measuredW, measuredH)
            }
        }.apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(
                    surface: SurfaceTexture,
                    width: Int,
                    height: Int
                ) {
                    viewerSurface = Surface(surface)
                }

                override fun onSurfaceTextureSizeChanged(
                    surface: SurfaceTexture,
                    width: Int,
                    height: Int
                ) {}

                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    releaseVideoDecoder()
                    viewerSurface?.release()
                    viewerSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }

            // Tap-to-Focus: sentuh titik mana pun di video untuk memfokuskan kamera Sender
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP && v.width > 0 && v.height > 0) {
                    val normX = (event.x / v.width).coerceIn(0f, 1f)
                    val normY = (event.y / v.height).coerceIn(0f, 1f)
                    showFocusIndicator(v.x + event.x, v.y + event.y)
                    sendControlCommand(String.format("FOCUS:%.3f,%.3f", normX, normY))
                }
                true
            }
        }
        viewerScreen.addView(
            viewerVideoView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        // Indikator lingkaran Tap-to-Focus
        focusIndicatorView = View(this).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.parseColor("#FFD60A"))
            }
        }
        viewerScreen.addView(
            focusIndicatorView,
            FrameLayout.LayoutParams(dp(56), dp(56))
        )

        // #viewer-button (Capsule UI di pojok kanan atas)
        viewerButtonContainer = FrameLayout(this)
        val capsule = createCapsuleContainer()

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

    private fun showFocusIndicator(rawX: Float, rawY: Float) {
        val size = dp(56)
        focusIndicatorView.x = rawX - size / 2f
        focusIndicatorView.y = rawY - size / 2f
        focusIndicatorView.visibility = View.VISIBLE
        focusIndicatorView.alpha = 1f
        focusIndicatorView.scaleX = 1.25f
        focusIndicatorView.scaleY = 1.25f
        focusIndicatorView.animate().cancel()
        focusIndicatorView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(0f)
            .setDuration(700)
            .withEndAction {
                focusIndicatorView.visibility = View.GONE
            }
            .start()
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

        // 2. TCP Control Server (menerima perintah FLASH, FOCUS, MIC dari Viewer)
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

        // 3. UDP Audio Receiver (menerima suara dari Viewer)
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
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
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

        // 4. TCP Video Server (mengirim stream H.264 ke Viewer saat streaming aktif)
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
                        needSendConfig.set(true)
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
                val cmd = reader.readLine()?.trim() ?: break
                when {
                    cmd == "FLASH:ON" -> setSenderFlash(true)
                    cmd == "FLASH:OFF" -> setSenderFlash(false)
                    cmd == "MIC:ON" -> isViewerMicActiveOnSender.set(true)
                    cmd == "MIC:OFF" -> isViewerMicActiveOnSender.set(false)
                    cmd.startsWith("FOCUS:") -> {
                        val parts = cmd.removePrefix("FOCUS:").split(",")
                        if (parts.size == 2) {
                            val nx = parts[0].toFloatOrNull()
                            val ny = parts[1].toFloatOrNull()
                            if (nx != null && ny != null) {
                                focusSenderCamera(nx, ny)
                            }
                        }
                    }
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
    private fun focusSenderCamera(normX: Float, normY: Float) {
        val cam = legacyCamera ?: return
        try {
            val params = cam.parameters
            // Konversi koordinat normalisasi [0..1] ke sistem koordinat kamera [-1000..1000]
            val cx = (normX * 2000f - 1000f).toInt().coerceIn(-1000, 1000)
            val cy = (normY * 2000f - 1000f).toInt().coerceIn(-1000, 1000)
            val half = 120
            val rect = Rect(
                (cx - half).coerceIn(-1000, 1000),
                (cy - half).coerceIn(-1000, 1000),
                (cx + half).coerceIn(-1000, 1000),
                (cy + half).coerceIn(-1000, 1000)
            )
            val area = Camera.Area(rect, 1000)

            if (params.maxNumFocusAreas > 0) {
                params.focusAreas = listOf(area)
            }
            if (params.maxNumMeteringAreas > 0) {
                params.meteringAreas = listOf(area)
            }
            if (params.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_AUTO) == true) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
            }
            cam.cancelAutoFocus()
            cam.parameters = params
            cam.autoFocus { _, _ -> }
        } catch (_: Exception) {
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

                // Aktifkan autofocus kontinu untuk video agar tidak blur saat pertama dibuka
                val focusModes = params.supportedFocusModes
                if (focusModes != null) {
                    when {
                        focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO) ->
                            params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO
                        focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) ->
                            params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                        focusModes.contains(Camera.Parameters.FOCUS_MODE_AUTO) ->
                            params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
                    }
                }

                // Prioritaskan 720p (1280x720), lalu ukuran 16:9 lain maksimal 1280px agar HP tetap dingin
                val supportedSizes = params.supportedPreviewSizes
                val targetRatio = 16f / 9f
                val chosenSize = supportedSizes.firstOrNull { it.width == 1280 && it.height == 720 }
                    ?: supportedSizes
                        .filter { Math.abs(it.width.toFloat() / it.height.toFloat() - targetRatio) < 0.05f && it.width <= 1280 }
                        .maxByOrNull { it.width }
                    ?: params.previewSize
                params.setPreviewSize(chosenSize.width, chosenSize.height)

                // Rentang FPS dinamis (mis. 10-30fps atau 15-30fps) agar saat malam tetap terang
                val targetMaxFps = 30000
                val bestFpsRange = params.supportedPreviewFpsRange
                    ?.filter { it[1] >= targetMaxFps }
                    ?.minByOrNull { it[0] }
                    ?: params.supportedPreviewFpsRange?.maxByOrNull { it[1] }
                if (bestFpsRange != null) {
                    params.setPreviewFpsRange(bestFpsRange[0], bestFpsRange[1])
                }

                // Aktifkan exposure compensation sedikit positif (+1 stop) jika didukung
                if (params.maxExposureCompensation > 0) {
                    params.exposureCompensation = minOf(1, params.maxExposureCompensation)
                }

                if (isFlashOn) {
                    params.flashMode = Camera.Parameters.FLASH_MODE_TORCH
                }
                cam.parameters = params
                cam.setPreviewTexture(surface)

                val frameWidth = chosenSize.width
                val frameHeight = chosenSize.height
                initVideoEncoder(frameWidth, frameHeight)

                cam.setPreviewCallback { data, _ ->
                    if (!isSenderStreaming || data == null) return@setPreviewCallback
                    if (videoOutputStream == null) return@setPreviewCallback
                    if (!isSendingFrame.compareAndSet(false, true)) return@setPreviewCallback

                    val copy = data.clone()

                    // Encode & kirim H.264 di background thread
                    videoSendExecutor.execute {
                        try {
                            encodeAndSendH264Frame(copy)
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

    private fun initVideoEncoder(width: Int, height: Int) {
        releaseVideoEncoder()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            )
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000) // ~2 Mbps untuk 720p
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1) // I-frame tiap 1 detik
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        videoEncoder = encoder
        encoderStartTimeNs = System.nanoTime()
        cachedSpsPps = null
        needSendConfig.set(true)
    }

    private fun encodeAndSendH264Frame(nv21: ByteArray) {
        val encoder = videoEncoder ?: return
        val out = videoOutputStream ?: return

        // Konversi NV21 (VU) ke NV12 (UV) agar sesuai COLOR_FormatYUV420SemiPlanar
        val frameSize = nv21.size * 2 / 3
        var i = frameSize
        while (i < nv21.size - 1) {
            val tmp = nv21[i]
            nv21[i] = nv21[i + 1]
            nv21[i + 1] = tmp
            i += 2
        }

        val inputIndex = encoder.dequeueInputBuffer(10_000)
        if (inputIndex >= 0) {
            val inputBuffer = encoder.getInputBuffer(inputIndex)
            inputBuffer?.clear()
            inputBuffer?.put(nv21)
            val ptsUs = (System.nanoTime() - encoderStartTimeNs) / 1000L
            encoder.queueInputBuffer(inputIndex, 0, nv21.size, ptsUs, 0)
        }

        val bufferInfo = MediaCodec.BufferInfo()
        var outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
        while (outputIndex >= 0) {
            val outputBuffer = encoder.getOutputBuffer(outputIndex)
            if (outputBuffer != null && bufferInfo.size > 0) {
                outputBuffer.position(bufferInfo.offset)
                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                val chunk = ByteArray(bufferInfo.size)
                outputBuffer.get(chunk)

                val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                if (isConfig) {
                    cachedSpsPps = chunk
                }

                synchronized(videoLock) {
                    if (needSendConfig.get() && cachedSpsPps != null && !isConfig) {
                        val cfg = cachedSpsPps!!
                        out.writeByte(0) // 0 = codec config (SPS/PPS)
                        out.writeInt(cfg.size)
                        out.write(cfg)
                        needSendConfig.set(false)
                    }
                    if (!isConfig) {
                        out.writeByte(1) // 1 = H.264 video frame
                        out.writeInt(chunk.size)
                        out.write(chunk)
                        out.flush()
                    }
                }
            }
            encoder.releaseOutputBuffer(outputIndex, false)
            outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
        }
    }

    private fun releaseVideoEncoder() {
        try {
            videoEncoder?.stop()
            videoEncoder?.release()
        } catch (_: Exception) {
        }
        videoEncoder = null
    }

    @Suppress("DEPRECATION")
    private fun stopSenderStreaming() {
        isSenderStreaming = false
        isSendingFrame.set(false)
        stopSenderAudioStream()
        mainHandler.post {
            updateSenderButtonUi(false)
        }
        try {
            legacyCamera?.stopPreview()
            legacyCamera?.release()
        } catch (_: Exception) {
        }
        legacyCamera = null
        releaseVideoEncoder()
    }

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
                val bufSize = maxOf(minBuf, 4096)
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                senderAudioRecord = recorder
                attachAudioEffects(recorder.audioSessionId)

                DatagramSocket().use { udpSocket ->
                    val buffer = ByteArray(1400)
                    recorder.startRecording()
                    while (isSenderAudioStreaming.get() && isSenderStreaming && !isDestroyedFlag.get()) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        val target = viewerAddress
                        // Jangan kirim audio dari Sender saat mic Viewer sedang menyala (anti dengung)
                        if (read > 0 && target != null && !isViewerMicActiveOnSender.get()) {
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

    private fun attachAudioEffects(audioSessionId: Int) {
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(audioSessionId)?.enabled = true
            }
        } catch (_: Exception) {
        }
        try {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(audioSessionId)?.enabled = true
            }
        } catch (_: Exception) {
        }
    }

    // ==================== VIEWER: DISCOVERY, SIGNALING, AUDIO, VIDEO ====================

    private fun startViewerDiscoveryAndConnect() {
        // Receiver audio dari Sender (diputar terus, otomatis mute saat mic Viewer menyala)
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
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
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
                    // Mute speaker Viewer saat mic Viewer aktif agar tidak dengung / feedback loop
                    if (!isMicTalking) {
                        track.write(packet.data, 0, packet.length)
                    }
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
                            val type = dis.readUnsignedByte()
                            val len = dis.readInt()
                            if (len <= 0 || len > 5_000_000) break
                            val bytes = ByteArray(len)
                            dis.readFully(bytes)

                            if (type == 0) {
                                // SPS/PPS config diterima -> siapkan/reset decoder H.264
                                initVideoDecoder(bytes)
                            } else if (type == 1) {
                                decodeH264Frame(bytes)
                            }
                        }
                    }
                } catch (_: Exception) {
                    releaseVideoDecoder()
                    try {
                        Thread.sleep(1000)
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }
    }

    private fun initVideoDecoder(configBytes: ByteArray) {
        val surface = viewerSurface ?: return
        releaseVideoDecoder()
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1280, 720)
            format.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(configBytes))
            val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            decoder.configure(format, surface, null, 0)
            decoder.start()
            videoDecoder = decoder
        } catch (_: Exception) {
            releaseVideoDecoder()
        }
    }

    private fun decodeH264Frame(frameBytes: ByteArray) {
        val decoder = videoDecoder ?: return
        try {
            val inputIndex = decoder.dequeueInputBuffer(10_000)
            if (inputIndex >= 0) {
                val inputBuffer = decoder.getInputBuffer(inputIndex)
                inputBuffer?.clear()
                inputBuffer?.put(frameBytes)
                decoder.queueInputBuffer(inputIndex, 0, frameBytes.size, System.nanoTime() / 1000L, 0)
            }
            val bufferInfo = MediaCodec.BufferInfo()
            var outputIndex = decoder.dequeueOutputBuffer(bufferInfo, 0)
            while (outputIndex >= 0) {
                decoder.releaseOutputBuffer(outputIndex, true) // true = render ke Surface
                outputIndex = decoder.dequeueOutputBuffer(bufferInfo, 0)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseVideoDecoder() {
        try {
            videoDecoder?.stop()
            videoDecoder?.release()
        } catch (_: Exception) {
        }
        videoDecoder = null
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
        sendControlCommand("MIC:ON")

        ioExecutor.execute {
            val target = senderAddress ?: return@execute
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf, 4096)
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                audioRecord = recorder
                attachAudioEffects(recorder.audioSessionId)

                DatagramSocket().use { udpSocket ->
                    val buffer = ByteArray(1400)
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
        sendControlCommand("MIC:OFF")
    }

    // ==================== CLEANUP ====================

    private fun closeSocketsSafely() {
        releaseVideoEncoder()
        releaseVideoDecoder()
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