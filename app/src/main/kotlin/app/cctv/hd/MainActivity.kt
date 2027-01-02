package app.cctv.hd

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.YuvImage
import android.graphics.drawable.GradientDrawable
import android.hardware.Camera
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

@Suppress("DEPRECATION")
class MainActivity : Activity() {

    companion object {
        private const val REQUEST_PERMISSIONS = 1001
        private const val PREFS_NAME = "cctv_prefs"
        private const val KEY_MANUAL_IP = "manual_sender_ip"

        private const val DISCOVERY_PORT = 45454
        private const val CONTROL_PORT = 45455
        private const val VIEWER_AUDIO_PORT = 45456
        private const val VIDEO_PORT = 45457
        private const val SENDER_AUDIO_PORT = 45458
        private const val DISCOVERY_MSG = "CCTV_SENDER_HERE"

        // Audio 16kHz PCM 16-bit mono (20ms frame = 640 byte)
        private const val SAMPLE_RATE = 16000
        private const val AUDIO_CHUNK_BYTES = 640

        private const val VIDEO_MIME_AVC = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val VIDEO_MIME_HEVC = MediaFormat.MIMETYPE_VIDEO_HEVC

        // Rentang bitrate dinamis (adaptif terhadap kecepatan kirim jaringan)
        private const val MIN_BITRATE = 400_000        // 400 kbps (jaringan lambat)
        private const val INITIAL_BITRATE = 1_500_000  // 1.5 Mbps (awal)
        private const val MAX_BITRATE = 8_000_000      // 8.0 Mbps (maksimal, jaringan lancar)
        private const val BITRATE_STEP_UP = 500_000
        private const val BITRATE_STEP_DOWN = 600_000
        private const val BITRATE_ADJUST_INTERVAL_MS = 1500L

        private const val TARGET_FPS = 30
        private const val I_FRAME_INTERVAL = 1
        private const val JPEG_QUALITY = 80
    }

    private enum class ScreenMode {
        SCREEN_VIEWER,
        SCREEN_SENDER
    }

    private enum class VideoCodecMode {
        AVC,
        HEVC,
        JPEG
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newCachedThreadPool()
    private val videoEncodeExecutor = Executors.newSingleThreadExecutor()

    private val isDestroyedFlag = AtomicBoolean(false)
    private val isSenderStreaming = AtomicBoolean(false)
    private val isViewerMicActive = AtomicBoolean(false)
    private val isSenderAudioStreaming = AtomicBoolean(false)
    private val isFlashOn = AtomicBoolean(false)

    @Volatile private var viewerCodecMode: VideoCodecMode = VideoCodecMode.AVC
    @Volatile private var senderCodecMode: VideoCodecMode = VideoCodecMode.AVC

    // UI Root & Screens
    private lateinit var rootContainer: FrameLayout
    private lateinit var viewerScreen: FrameLayout
    private lateinit var senderScreen: FrameLayout

    // Viewer UI
    private lateinit var viewerVideoView: TextureView
    private lateinit var viewerJpegView: ImageView
    private lateinit var focusIndicatorView: View
    private lateinit var micButton: FrameLayout
    private lateinit var micIcon: TextView
    private lateinit var flashButton: FrameLayout
    private lateinit var flashIcon: TextView
    private lateinit var codecButton: LinearLayout
    private lateinit var codecLabel: TextView
    private lateinit var ipButton: LinearLayout
    private lateinit var ipLabel: TextView

    // Sender UI
    private lateinit var senderPreviewView: TextureView
    private lateinit var senderStreamButton: LinearLayout
    private lateinit var senderStreamLabel: TextView
    private lateinit var senderStreamIcon: TextView

    // Network State
    @Volatile private var senderAddress: InetAddress? = null
    @Volatile private var viewerAddress: InetAddress? = null
    @Volatile private var controlWriter: BufferedWriter? = null
    @Volatile private var discoverySocket: DatagramSocket? = null
    @Volatile private var controlServerSocket: ServerSocket? = null
    @Volatile private var videoServerSocket: ServerSocket? = null
    @Volatile private var videoOutputStream: DataOutputStream? = null
    private val videoLock = Any()

    // Dynamic Bitrate State
    @Volatile private var currentBitrate = INITIAL_BITRATE
    @Volatile private var lastBitrateAdjustTimeMs = 0L
    @Volatile private var slowSendCount = 0
    @Volatile private var fastSendCount = 0

    // Audio State
    @Volatile private var senderAudioReceiveSocket: DatagramSocket? = null
    @Volatile private var viewerAudioReceiveSocket: DatagramSocket? = null
    @Volatile private var senderAudioTrack: AudioTrack? = null
    @Volatile private var viewerAudioTrack: AudioTrack? = null
    @Volatile private var viewerAudioRecord: AudioRecord? = null
    @Volatile private var senderAudioRecord: AudioRecord? = null
    @Volatile private var viewerEchoCanceler: AcousticEchoCanceler? = null
    @Volatile private var viewerNoiseSuppressor: NoiseSuppressor? = null

    // Camera & H.264 / H.265 / JPEG Codec State
    @Volatile private var legacyCamera: Camera? = null
    @Volatile private var previewWidth = 1280
    @Volatile private var previewHeight = 720
    @Volatile private var videoEncoder: MediaCodec? = null
    @Volatile private var encoderConfigBytes: ByteArray? = null
    @Volatile private var lastCsdBytes: ByteArray? = null
    @Volatile private var activeSenderMime: String = VIDEO_MIME_AVC
    @Volatile private var activeViewerMime: String = VIDEO_MIME_AVC
    @Volatile private var viewerSurface: Surface? = null
    @Volatile private var videoDecoder: MediaCodec? = null
    @Volatile private var isDecoderConfigured = false
    private val isJpegRendering = AtomicBoolean(false)
    private val isEncodingFrame = AtomicBoolean(false)
    private var nv21Buffer: ByteArray? = null
    private var nv12Buffer: ByteArray? = null
    private val encoderLock = Any()
    private val decoderLock = Any()
    private var encoderStartTimeNs = 0L

    private val currentMode: ScreenMode
        get() {
            val model = Build.MODEL?.lowercase() ?: ""
            return if (model.contains("1901")) {
                ScreenMode.SCREEN_VIEWER
            } else {
                ScreenMode.SCREEN_SENDER
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        buildViewerScreen()
        buildSenderScreen()

        rootContainer.addView(
            viewerScreen,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        rootContainer.addView(
            senderScreen,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootContainer)

        rootContainer.post { enableImmersiveFullscreen() }

        requestNeededPermissions()

        if (currentMode == ScreenMode.SCREEN_VIEWER) {
            showViewerScreen()
            val savedIp = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString(KEY_MANUAL_IP, "")
                ?.trim()
                .orEmpty()
            if (savedIp.isNotEmpty()) {
                connectToManualIp(savedIp)
            } else {
                startViewerDiscoveryAndConnect()
            }
            startViewerAudioReceiver()
        } else {
            showSenderScreen()
            startSenderServers()
            startSenderAudioReceiver()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableImmersiveFullscreen()
        if (::viewerVideoView.isInitialized) {
            viewerVideoView.requestLayout()
        }
        if (::viewerJpegView.isInitialized) {
            viewerJpegView.requestLayout()
        }
        if (::focusIndicatorView.isInitialized) {
            focusIndicatorView.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
    }

    override fun onDestroy() {
        isDestroyedFlag.set(true)
        isViewerMicActive.set(false)
        releaseViewerAudioFx()
        stopSenderStreaming()
        releaseVideoDecoder()
        releaseAudioTrack(senderAudioTrack)
        releaseAudioTrack(viewerAudioTrack)
        closeSocketsSafely()
        ioExecutor.shutdownNow()
        videoEncodeExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
        }
    }

    private fun enableImmersiveFullscreen() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window?.setDecorFitsSystemWindows(false)
                window?.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window?.decorView?.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                    )
            }
        } catch (_: Exception) {
        }
    }

    // =========================================================================
    // UI: VIEWER SCREEN (vivo 1901)
    // =========================================================================

    @SuppressLint("ClickableViewAccessibility")
    private fun buildViewerScreen() {
        viewerScreen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // TextureView dengan penguncian rasio 16:9 agar tidak gepeng/melar
        viewerVideoView = object : TextureView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxWidth = MeasureSpec.getSize(widthMeasureSpec)
                val maxHeight = MeasureSpec.getSize(heightMeasureSpec)
                val targetRatio = 16f / 9f
                var width = maxWidth
                var height = (width / targetRatio).toInt()
                if (height > maxHeight) {
                    height = maxHeight
                    width = (height * targetRatio).toInt()
                }
                setMeasuredDimension(width, height)
            }
        }.apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    viewerSurface = Surface(surface)
                    if (viewerCodecMode != VideoCodecMode.JPEG) {
                        lastCsdBytes?.let { csd ->
                            ioExecutor.execute { configureVideoDecoder(csd) }
                        }
                    }
                }

                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}

                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    releaseVideoDecoder()
                    viewerSurface?.release()
                    viewerSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }

            setOnTouchListener { view, event ->
                if (event.action == MotionEvent.ACTION_UP && view.width > 0 && view.height > 0) {
                    val normX = (event.x / view.width).coerceIn(0f, 1f)
                    val normY = (event.y / view.height).coerceIn(0f, 1f)
                    showFocusIndicator(view.left + event.x, view.top + event.y)
                    sendControlCommand("FOCUS:${"%.3f".format(normX)},${"%.3f".format(normY)}")
                }
                true
            }
        }

        viewerScreen.addView(
            viewerVideoView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        // ImageView khusus mode JPEG 80% dengan rasio 16:9
        viewerJpegView = object : ImageView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxWidth = MeasureSpec.getSize(widthMeasureSpec)
                val maxHeight = MeasureSpec.getSize(heightMeasureSpec)
                val targetRatio = 16f / 9f
                var width = maxWidth
                var height = (width / targetRatio).toInt()
                if (height > maxHeight) {
                    height = maxHeight
                    width = (height * targetRatio).toInt()
                }
                setMeasuredDimension(width, height)
            }
        }.apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            setOnTouchListener { view, event ->
                if (event.action == MotionEvent.ACTION_UP && view.width > 0 && view.height > 0) {
                    val normX = (event.x / view.width).coerceIn(0f, 1f)
                    val normY = (event.y / view.height).coerceIn(0f, 1f)
                    showFocusIndicator(view.left + event.x, view.top + event.y)
                    sendControlCommand("FOCUS:${"%.3f".format(normX)},${"%.3f".format(normY)}")
                }
                true
            }
        }

        viewerScreen.addView(
            viewerJpegView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        focusIndicatorView = View(this).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.parseColor("#FFD60A"))
            }
        }
        viewerScreen.addView(focusIndicatorView, FrameLayout.LayoutParams(dp(64), dp(64)))

        val capsule = createCapsuleContainer()

        micIcon = TextView(this).apply {
            text = "\uD83C\uDFA4"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }
        micButton = createCircleButton(micIcon).apply {
            setOnClickListener {
                if (isViewerMicActive.get()) {
                    stopViewerMic()
                } else {
                    startViewerMic()
                }
            }
        }

        flashIcon = TextView(this).apply {
            text = "\uD83D\uDD26"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }
        flashButton = createCircleButton(flashIcon).apply {
            setOnClickListener {
                val next = !isFlashOn.get()
                isFlashOn.set(next)
                updateFlashButtonUi(next)
                sendControlCommand(if (next) "FLASH:ON" else "FLASH:OFF")
            }
        }

        capsule.addView(micButton, LinearLayout.LayoutParams(dp(36), dp(36)))
        capsule.addView(View(this), LinearLayout.LayoutParams(dp(8), dp(1)))
        capsule.addView(flashButton, LinearLayout.LayoutParams(dp(36), dp(36)))

        val capsuleLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp(20)
            rightMargin = dp(20)
        }
        viewerScreen.addView(capsule, capsuleLp)

        // Baris tombol pojok kiri atas: Codec (H.264 / H.265 / JPEG) + IP Tailscale
        val topLeftRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        codecLabel = TextView(this).apply {
            text = "H.264"
            setTextColor(Color.parseColor("#334155"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
        }
        codecButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = createPillBackground(
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(codecLabel)
            setOnClickListener {
                val nextMode = when (viewerCodecMode) {
                    VideoCodecMode.AVC -> VideoCodecMode.HEVC
                    VideoCodecMode.HEVC -> VideoCodecMode.JPEG
                    VideoCodecMode.JPEG -> VideoCodecMode.AVC
                }
                viewerCodecMode = nextMode
                updateCodecButtonUi(nextMode)
                // Reset decoder segera agar frame dari codec lama tidak nyangkut ke decoder baru
                releaseVideoDecoder()
                lastCsdBytes = null
                if (nextMode == VideoCodecMode.JPEG) {
                    viewerVideoView.visibility = View.GONE
                    viewerJpegView.visibility = View.VISIBLE
                    sendControlCommand("CODEC:JPEG")
                } else {
                    viewerJpegView.visibility = View.GONE
                    viewerVideoView.visibility = View.VISIBLE
                    activeViewerMime = if (nextMode == VideoCodecMode.HEVC) VIDEO_MIME_HEVC else VIDEO_MIME_AVC
                    sendControlCommand(if (nextMode == VideoCodecMode.HEVC) "CODEC:HEVC" else "CODEC:AVC")
                }
            }
        }

        ipLabel = TextView(this).apply {
            text = "IP"
            setTextColor(Color.parseColor("#334155"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
        }
        ipButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = createPillBackground(
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(ipLabel)
            setOnClickListener { showManualIpDialog() }
        }

        topLeftRow.addView(codecButton)
        topLeftRow.addView(View(this), LinearLayout.LayoutParams(dp(8), dp(1)))
        topLeftRow.addView(ipButton)

        val topLeftLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply {
            topMargin = dp(20)
            leftMargin = dp(20)
        }
        viewerScreen.addView(topLeftRow, topLeftLp)
    }

    private fun showManualIpDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val currentIp = prefs.getString(KEY_MANUAL_IP, "").orEmpty()
        val input = EditText(this).apply {
            hint = "Contoh: 100.82.14.9 (kosongkan = Lokal)"
            setText(currentIp)
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle("IP Sender (Tailscale)")
            .setMessage("Masukkan IP Tailscale HP Sender (100.x.y.z) untuk akses beda jaringan / Symmetric NAT.")
            .setView(input)
            .setPositiveButton("Konek") { _, _ ->
                val ip = input.text.toString().trim()
                prefs.edit().putString(KEY_MANUAL_IP, ip).apply()
                if (ip.isEmpty()) {
                    senderAddress = null
                    updateIpButtonUi("")
                    startViewerDiscoveryAndConnect()
                } else {
                    connectToManualIp(ip)
                }
            }
            .setNeutralButton("Reset Lokal") { _, _ ->
                prefs.edit().remove(KEY_MANUAL_IP).apply()
                senderAddress = null
                updateIpButtonUi("")
                startViewerDiscoveryAndConnect()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun connectToManualIp(ip: String) {
        updateIpButtonUi(ip)
        ioExecutor.execute {
            try {
                val addr = InetAddress.getByName(ip)
                senderAddress = addr
                connectViewerControl(addr)
                connectViewerVideo(addr)
            } catch (_: Exception) {
            }
        }
    }

    private fun updateIpButtonUi(ip: String) {
        mainHandler.post {
            if (ip.isEmpty()) {
                ipButton.background = createPillBackground(
                    Color.WHITE,
                    Color.parseColor("#F8FAFC"),
                    Color.WHITE
                )
                ipLabel.setTextColor(Color.parseColor("#334155"))
                ipLabel.text = "IP"
            } else {
                ipButton.background = createPillBackground(
                    Color.parseColor("#5856D6"),
                    Color.parseColor("#5856D6"),
                    Color.parseColor("#5856D6")
                )
                ipLabel.setTextColor(Color.WHITE)
                ipLabel.text = "VPN"
            }
        }
    }

    private fun showFocusIndicator(x: Float, y: Float) {
        val size = dp(64)
        val lp = focusIndicatorView.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = (x - size / 2f).toInt()
        lp.topMargin = (y - size / 2f).toInt()
        focusIndicatorView.layoutParams = lp
        focusIndicatorView.alpha = 1f
        focusIndicatorView.scaleX = 1.25f
        focusIndicatorView.scaleY = 1.25f
        focusIndicatorView.visibility = View.VISIBLE
        focusIndicatorView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180)
            .withEndAction {
                mainHandler.postDelayed({
                    focusIndicatorView.animate()
                        .alpha(0f)
                        .setDuration(250)
                        .withEndAction { focusIndicatorView.visibility = View.GONE }
                        .start()
                }, 650)
            }
            .start()
    }

    // =========================================================================
    // UI: SENDER SCREEN (vivo 2007)
    // =========================================================================

    private fun buildSenderScreen() {
        senderScreen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        senderPreviewView = TextureView(this)
        senderScreen.addView(senderPreviewView, FrameLayout.LayoutParams(dp(1), dp(1)))

        val capsule = createCapsuleContainer()

        senderStreamIcon = TextView(this).apply {
            text = "\uD83C\uDFA5"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }
        senderStreamLabel = TextView(this).apply {
            text = "Mulai Kamera & Audio"
            setTextColor(Color.parseColor("#334155"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }

        senderStreamButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(20), 0, dp(20), 0)
            background = createPillBackground(
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(senderStreamIcon)
            addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(8), dp(1)))
            addView(senderStreamLabel)
            setOnClickListener {
                toggleSenderStreaming()
            }
        }

        capsule.addView(
            senderStreamButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44))
        )

        senderScreen.addView(
            capsule,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
    }

    private fun showViewerScreen() {
        viewerScreen.visibility = View.VISIBLE
        senderScreen.visibility = View.GONE
    }

    private fun showSenderScreen() {
        viewerScreen.visibility = View.GONE
        senderScreen.visibility = View.VISIBLE
    }

    // =========================================================================
    // UI HELPERS
    // =========================================================================

    private fun createCapsuleContainer(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = createPillBackground(
                Color.parseColor("#E2E8F0"),
                Color.parseColor("#CBD5E1"),
                Color.parseColor("#5994A3B8")
            )
        }
    }

    private fun createCircleButton(content: View): FrameLayout {
        return FrameLayout(this).apply {
            background = createPillBackground(
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(
                content,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            )
        }
    }

    private fun createPillBackground(topColor: Int, bottomColor: Int, strokeColor: Int): GradientDrawable {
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
        if (active) {
            micButton.background = createPillBackground(
                Color.parseColor("#0F172A"),
                Color.parseColor("#0F172A"),
                Color.parseColor("#0F172A")
            )
            micIcon.alpha = 1f
        } else {
            micButton.background = createPillBackground(
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            micIcon.alpha = 0.85f
        }
    }

    private fun updateFlashButtonUi(on: Boolean) {
        if (on) {
            flashButton.background = createPillBackground(
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF")
            )
        } else {
            flashButton.background = createPillBackground(
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
        }
    }

    private fun updateCodecButtonUi(mode: VideoCodecMode) {
        when (mode) {
            VideoCodecMode.AVC -> {
                codecButton.background = createPillBackground(
                    Color.WHITE,
                    Color.parseColor("#F8FAFC"),
                    Color.WHITE
                )
                codecLabel.setTextColor(Color.parseColor("#334155"))
                codecLabel.text = "H.264"
            }
            VideoCodecMode.HEVC -> {
                codecButton.background = createPillBackground(
                    Color.parseColor("#FF9500"),
                    Color.parseColor("#FF9500"),
                    Color.parseColor("#FF9500")
                )
                codecLabel.setTextColor(Color.WHITE)
                codecLabel.text = "H.265"
            }
            VideoCodecMode.JPEG -> {
                codecButton.background = createPillBackground(
                    Color.parseColor("#34C759"),
                    Color.parseColor("#34C759"),
                    Color.parseColor("#34C759")
                )
                codecLabel.setTextColor(Color.WHITE)
                codecLabel.text = "JPEG 80%"
            }
        }
    }

    private fun updateSenderButtonUi(streaming: Boolean) {
        if (streaming) {
            senderStreamButton.background = createPillBackground(
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF")
            )
            senderStreamLabel.setTextColor(Color.WHITE)
            senderStreamLabel.text = "Hentikan Kamera & Audio"
        } else {
            senderStreamButton.background = createPillBackground(
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            senderStreamLabel.setTextColor(Color.parseColor("#334155"))
            senderStreamLabel.text = "Mulai Kamera & Audio"
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    // =========================================================================
    // SENDER: SERVERS (DISCOVERY, CONTROL, VIDEO H.264 / H.265 / JPEG)
    // =========================================================================

    private fun startSenderServers() {
        ioExecutor.execute {
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    val data = DISCOVERY_MSG.toByteArray()
                    val broadcastAddr = InetAddress.getByName("255.255.255.255")
                    while (!isDestroyedFlag.get()) {
                        try {
                            socket.send(DatagramPacket(data, data.size, broadcastAddr, DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                        Thread.sleep(1500)
                    }
                }
            } catch (_: Exception) {
            }
        }

        ioExecutor.execute {
            try {
                val server = ServerSocket(CONTROL_PORT)
                controlServerSocket = server
                while (!isDestroyedFlag.get()) {
                    val client = server.accept()
                    viewerAddress = client.inetAddress
                    ioExecutor.execute { handleControlClient(client) }
                }
            } catch (_: Exception) {
            }
        }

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
                        encoderConfigBytes?.let { cfg ->
                            try {
                                val cfgType = if (activeSenderMime == VIDEO_MIME_HEVC) 2 else 0
                                videoOutputStream?.writeByte(cfgType)
                                videoOutputStream?.writeInt(cfg.size)
                                videoOutputStream?.write(cfg)
                                videoOutputStream?.flush()
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startViewerDiscoveryAndConnect() {
        ioExecutor.execute {
            try {
                val socket = DatagramSocket(DISCOVERY_PORT)
                socket.broadcast = true
                discoverySocket = socket
                val buf = ByteArray(256)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length)
                    if (msg == DISCOVERY_MSG) {
                        val addr = packet.address
                        if (senderAddress != addr) {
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

    private fun connectViewerControl(address: InetAddress) {
        ioExecutor.execute {
            try {
                val socket = Socket(address, CONTROL_PORT)
                controlWriter = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
            } catch (_: Exception) {
                controlWriter = null
            }
        }
    }

    private fun handleControlClient(client: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            while (!isDestroyedFlag.get() && !client.isClosed) {
                val line = reader.readLine() ?: break
                when {
                    line == "FLASH:ON" -> setSenderFlash(true)
                    line == "FLASH:OFF" -> setSenderFlash(false)
                    line == "CODEC:HEVC" -> switchSenderCodec(VideoCodecMode.HEVC)
                    line == "CODEC:AVC" -> switchSenderCodec(VideoCodecMode.AVC)
                    line == "CODEC:JPEG" -> switchSenderCodec(VideoCodecMode.JPEG)
                    line.startsWith("FOCUS:") -> {
                        val parts = line.removePrefix("FOCUS:").split(",")
                        if (parts.size == 2) {
                            val nx = parts[0].toFloatOrNull()
                            val ny = parts[1].toFloatOrNull()
                            if (nx != null && ny != null) {
                                triggerSenderFocus(nx, ny)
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

    private fun switchSenderCodec(mode: VideoCodecMode) {
        if (senderCodecMode == mode) return
        senderCodecMode = mode
        if (mode == VideoCodecMode.JPEG) {
            videoEncodeExecutor.execute {
                releaseVideoEncoder()
            }
            return
        }

        val mime = if (mode == VideoCodecMode.HEVC) VIDEO_MIME_HEVC else VIDEO_MIME_AVC
        activeSenderMime = mime
        if (!isSenderStreaming.get()) return
        videoEncodeExecutor.execute {
            try {
                setupVideoEncoder(previewWidth, previewHeight)
            } catch (_: Exception) {
                if (mime == VIDEO_MIME_HEVC) {
                    senderCodecMode = VideoCodecMode.AVC
                    activeSenderMime = VIDEO_MIME_AVC
                    try {
                        setupVideoEncoder(previewWidth, previewHeight)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun setSenderFlash(enabled: Boolean) {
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

    private fun triggerSenderFocus(normX: Float, normY: Float) {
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

    // =========================================================================
    // SENDER: CAMERA + H.264 / H.265 HARDWARE ENCODER + JPEG 80%
    // =========================================================================

    private fun toggleSenderStreaming() {
        if (!isSenderStreaming.get()) {
            startSenderStreaming()
        } else {
            stopSenderStreaming()
        }
    }

    private fun startSenderStreaming() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions()
            return
        }
        isSenderStreaming.set(true)
        updateSenderButtonUi(true)
        startKeepAliveService()
        startSenderAudioStream()

        // Kembali menggunakan SurfaceTexture dari senderPreviewView agar tidak patah-patah
        val st = senderPreviewView.surfaceTexture
        if (st != null) {
            openAndStartCamera(st)
        } else {
            senderPreviewView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    if (isSenderStreaming.get() && legacyCamera == null) {
                        openAndStartCamera(surface)
                    }
                }
                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
        }
    }

    private fun openAndStartCamera(surfaceTexture: SurfaceTexture) {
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
                    // Skip frame baru jika frame sebelumnya masih diproses agar antrean RAM tidak menumpuk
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
                                yuv.compressToJpeg(Rect(0, 0, w, h), JPEG_QUALITY, baos)
                                sendVideoPacket(3, baos.toByteArray())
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
            stopSenderStreaming()
        }
    }

    private fun startKeepAliveService() {
        try {
            val intent = Intent(this, CctvService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (_: Exception) {
        }
    }

    private fun stopKeepAliveService() {
        try {
            stopService(Intent(this, CctvService::class.java))
        } catch (_: Exception) {
        }
    }

    private fun setupVideoEncoder(width: Int, height: Int) {
        releaseVideoEncoder()
        encoderConfigBytes = null
        currentBitrate = INITIAL_BITRATE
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
            setInteger(MediaFormat.KEY_FRAME_RATE, TARGET_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL)
        }

        val codec = MediaCodec.createEncoderByType(activeSenderMime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        synchronized(encoderLock) {
            videoEncoder = codec
        }
    }

    /**
     * Menyesuaikan bitrate encoder secara dinamis berdasarkan latensi pengiriman TCP.
     */
    private fun adjustDynamicBitrate(sendDurationMs: Long) {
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
        if (now - lastBitrateAdjustTimeMs < BITRATE_ADJUST_INTERVAL_MS) return

        val newBitrate = when {
            slowSendCount >= 3 -> (currentBitrate - BITRATE_STEP_DOWN).coerceAtLeast(MIN_BITRATE)
            fastSendCount >= 15 -> (currentBitrate + BITRATE_STEP_UP).coerceAtMost(MAX_BITRATE)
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
                            isConfig && activeSenderMime == VIDEO_MIME_HEVC -> 2
                            isConfig -> 0
                            else -> 1
                        }
                        if (isConfig) {
                            encoderConfigBytes = outData
                        }
                        sendVideoPacket(packetType, outData)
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

    private fun stopSenderStreaming() {
        isSenderStreaming.set(false)
        isEncodingFrame.set(false)
        stopSenderAudioStream()
        // Stop kamera dulu agar tidak ada callback frame baru saat encoder dilepas
        try {
            legacyCamera?.setPreviewCallback(null)
            legacyCamera?.stopPreview()
            legacyCamera?.release()
        } catch (_: Exception) {
        }
        legacyCamera = null
        // Lepas encoder lewat executor supaya tidak bentrok dengan encodeAndSendFrame
        try {
            videoEncodeExecutor.execute { releaseVideoEncoder() }
        } catch (_: Exception) {
            releaseVideoEncoder()
        }
        stopKeepAliveService()
        mainHandler.post {
            updateSenderButtonUi(false)
        }
    }

    private fun sendControlCommand(cmd: String) {
        ioExecutor.execute {
            try {
                controlWriter?.apply {
                    write(cmd)
                    newLine()
                    flush()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun connectViewerVideo(address: InetAddress) {
        ioExecutor.execute {
            while (!isDestroyedFlag.get() && senderAddress == address) {
                try {
                    Socket(address, VIDEO_PORT).use { socket ->
                        socket.tcpNoDelay = true
                        val input = DataInputStream(socket.getInputStream())
                        while (!isDestroyedFlag.get()) {
                            val type = input.readByte().toInt()
                            val size = input.readInt()
                            if (size <= 0 || size > 6_000_000) continue
                            val data = ByteArray(size)
                            input.readFully(data)
                            when (type) {
                                0, 2 -> {
                                    activeViewerMime = if (type == 2) VIDEO_MIME_HEVC else VIDEO_MIME_AVC
                                    lastCsdBytes = data
                                    val expectedMode = if (type == 2) VideoCodecMode.HEVC else VideoCodecMode.AVC
                                    if (viewerCodecMode == expectedMode) {
                                        configureVideoDecoder(data)
                                    }
                                }
                                3 -> {
                                    if (viewerCodecMode == VideoCodecMode.JPEG && isJpegRendering.compareAndSet(false, true)) {
                                        try {
                                            val bmp = BitmapFactory.decodeByteArray(data, 0, data.size)
                                            if (bmp != null) {
                                                mainHandler.post {
                                                    try {
                                                        if (!isDestroyedFlag.get() && viewerCodecMode == VideoCodecMode.JPEG) {
                                                            viewerJpegView.setImageBitmap(bmp)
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
                    }
                } catch (_: Exception) {
                    Thread.sleep(1000)
                }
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

    private fun releaseVideoDecoder() {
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

    private fun sendVideoPacket(type: Int, data: ByteArray) {
        synchronized(videoLock) {
            val out = videoOutputStream ?: return
            val startNs = System.nanoTime()
            try {
                out.writeByte(type)
                out.writeInt(data.size)
                out.write(data)
                out.flush()
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                adjustDynamicBitrate(elapsedMs)
            } catch (_: Exception) {
                try {
                    out.close()
                } catch (_: Exception) {
                }
                videoOutputStream = null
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

    // =========================================================================
    // AUDIO: SENDER & VIEWER (16kHz PCM)
    // =========================================================================

    private fun startSenderAudioReceiver() {
        ioExecutor.execute {
            try {
                val track = createPcmAudioTrack()
                senderAudioTrack = track
                track.play()
                val socket = DatagramSocket(VIEWER_AUDIO_PORT).apply {
                    receiveBufferSize = 32768
                }
                senderAudioReceiveSocket = socket
                val buf = ByteArray(2048)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    if (packet.length > 0) {
                        track.write(packet.data, 0, packet.length)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startViewerAudioReceiver() {
        ioExecutor.execute {
            try {
                val track = createPcmAudioTrack()
                viewerAudioTrack = track
                track.play()
                val socket = DatagramSocket(SENDER_AUDIO_PORT).apply {
                    receiveBufferSize = 32768
                }
                viewerAudioReceiveSocket = socket
                val buf = ByteArray(2048)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    if (!isViewerMicActive.get() && packet.length > 0) {
                        track.write(packet.data, 0, packet.length)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startSenderAudioStream() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (isSenderAudioStreaming.getAndSet(true)) return
        ioExecutor.execute {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val record = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, 4096)
                )
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    record.release()
                    return@execute
                }
                senderAudioRecord = record
                record.startRecording()
                DatagramSocket().use { socket ->
                    socket.sendBufferSize = 32768
                    val buf = ByteArray(AUDIO_CHUNK_BYTES)
                    while (!isDestroyedFlag.get() && isSenderAudioStreaming.get()) {
                        val read = record.read(buf, 0, buf.size)
                        val addr = viewerAddress
                        if (read > 0 && addr != null) {
                            try {
                                socket.send(DatagramPacket(buf, read, addr, SENDER_AUDIO_PORT))
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                stopSenderAudioStream()
            }
        }
    }

    private fun stopSenderAudioStream() {
        isSenderAudioStreaming.set(false)
        try {
            senderAudioRecord?.stop()
            senderAudioRecord?.release()
        } catch (_: Exception) {
        }
        senderAudioRecord = null
    }

    @SuppressLint("MissingPermission")
    private fun startViewerMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions()
            return
        }
        isViewerMicActive.set(true)
        updateMicButtonUi(true)
        ioExecutor.execute {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val record = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, 4096)
                )
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    record.release()
                    return@execute
                }
                viewerAudioRecord = record
                if (AcousticEchoCanceler.isAvailable()) {
                    viewerEchoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                        enabled = true
                    }
                }
                if (NoiseSuppressor.isAvailable()) {
                    viewerNoiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.apply {
                        enabled = true
                    }
                }
                record.startRecording()
                DatagramSocket().use { socket ->
                    socket.sendBufferSize = 32768
                    val buf = ByteArray(AUDIO_CHUNK_BYTES)
                    while (!isDestroyedFlag.get() && isViewerMicActive.get()) {
                        val read = record.read(buf, 0, buf.size)
                        val addr = senderAddress
                        if (read > 0 && addr != null) {
                            try {
                                socket.send(DatagramPacket(buf, read, addr, VIEWER_AUDIO_PORT))
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                stopViewerMic()
            }
        }
    }

    private fun stopViewerMic() {
        isViewerMicActive.set(false)
        mainHandler.post { updateMicButtonUi(false) }
        try {
            viewerAudioRecord?.stop()
            viewerAudioRecord?.release()
        } catch (_: Exception) {
        }
        viewerAudioRecord = null
        releaseViewerAudioFx()
    }

    private fun releaseViewerAudioFx() {
        try {
            viewerEchoCanceler?.release()
        } catch (_: Exception) {
        }
        viewerEchoCanceler = null
        try {
            viewerNoiseSuppressor?.release()
        } catch (_: Exception) {
        }
        viewerNoiseSuppressor = null
    }

    // =========================================================================
    // AUDIO & SOCKET UTILITIES
    // =========================================================================

    private fun createPcmAudioTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        return AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
            maxOf(minBuf * 2, 4096),
            AudioTrack.MODE_STREAM,
            AudioManager.AUDIO_SESSION_ID_GENERATE
        )
    }

    private fun releaseAudioTrack(track: AudioTrack?) {
        try {
            track?.stop()
            track?.release()
        } catch (_: Exception) {
        }
    }

    private fun closeSocketsSafely() {
        try {
            discoverySocket?.close()
        } catch (_: Exception) {
        }
        try {
            controlServerSocket?.close()
        } catch (_: Exception) {
        }
        try {
            videoServerSocket?.close()
        } catch (_: Exception) {
        }
        try {
            videoOutputStream?.close()
        } catch (_: Exception) {
        }
        try {
            senderAudioReceiveSocket?.close()
        } catch (_: Exception) {
        }
        try {
            viewerAudioReceiveSocket?.close()
        } catch (_: Exception) {
        }
    }

    // =========================================================================
    // FOREGROUND SERVICE + WAKELOCK + WIFILOCK (ANTI-KILL SAAT LAYAR MATI)
    // =========================================================================

    class CctvService : Service() {
        private var wakeLock: PowerManager.WakeLock? = null
        private var wifiLock: WifiManager.WifiLock? = null

        override fun onCreate() {
            super.onCreate()
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "apphd:cctv_wake").apply {
                setReferenceCounted(false)
                acquire()
            }

            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "apphd:cctv_wifi").apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
            val channelId = "cctv_service_channel"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = getSystemService(NotificationManager::class.java)
                val channel = NotificationChannel(
                    channelId,
                    "CCTV Streaming Aktif",
                    NotificationManager.IMPORTANCE_LOW
                )
                manager?.createNotificationChannel(channel)
            }

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
            } else {
                Notification.Builder(this)
            }
            val notification = builder
                .setContentTitle("CCTV Aktif")
                .setContentText("Kamera & audio tetap berjalan saat layar mati")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    1001,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(1001, notification)
            }
            return START_STICKY
        }

        override fun onDestroy() {
            try {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            } catch (_: Exception) {
            }
            try {
                if (wifiLock?.isHeld == true) wifiLock?.release()
            } catch (_: Exception) {
            }
            super.onDestroy()
        }

        override fun onBind(intent: Intent?): IBinder? = null
    }
}