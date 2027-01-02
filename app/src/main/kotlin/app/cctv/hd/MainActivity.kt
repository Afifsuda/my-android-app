package app.cctv.hd

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrator utama aplikasi CCTV: membangun layout Viewer/Sender,
 * mengatur izin serta fullscreen, dan menghubungkan Network, Video, serta Audio manager.
 */
class MainActivity : Activity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newCachedThreadPool()
    private val videoEncodeExecutor = Executors.newSingleThreadExecutor()

    private val isDestroyedFlag = AtomicBoolean(false)
    private val isSenderStreaming = AtomicBoolean(false)
    private val isFlashOn = AtomicBoolean(false)

    private lateinit var networkManager: NetworkManager
    private lateinit var videoCodecManager: VideoCodecManager
    private lateinit var audioManager: CctvAudioManager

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

        initManagers()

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
            val savedIp = getSharedPreferences(CctvConfig.PREFS_NAME, MODE_PRIVATE)
                .getString(CctvConfig.KEY_MANUAL_IP, "")
                ?.trim()
                .orEmpty()
            if (savedIp.isNotEmpty()) {
                UiComponents.updateIpButtonUi(this, ipButton, ipLabel, savedIp)
                networkManager.connectToManualIp(savedIp)
            } else {
                networkManager.startViewerDiscoveryAndConnect()
            }
            audioManager.startViewerAudioReceiver()
        } else {
            showSenderScreen()
            networkManager.startSenderServers()
            audioManager.startSenderAudioReceiver()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableImmersiveFullscreen()
        if (::viewerVideoView.isInitialized) viewerVideoView.requestLayout()
        if (::viewerJpegView.isInitialized) viewerJpegView.requestLayout()
        if (::focusIndicatorView.isInitialized) focusIndicatorView.visibility = View.GONE
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
    }

    override fun onDestroy() {
        isDestroyedFlag.set(true)
        stopSenderStreaming(syncRelease = true)
        audioManager.release()
        videoCodecManager.releaseVideoDecoder()
        networkManager.closeSocketsSafely()
        ioExecutor.shutdownNow()
        videoEncodeExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun initManagers() {
        videoCodecManager = VideoCodecManager(
            mainHandler = mainHandler,
            ioExecutor = ioExecutor,
            videoEncodeExecutor = videoEncodeExecutor,
            isDestroyedFlag = isDestroyedFlag,
            isSenderStreaming = isSenderStreaming,
            onSendVideoPacket = { type, data -> networkManager.sendVideoPacket(type, data) },
            onJpegFrameDecoded = { bmp -> viewerJpegView.setImageBitmap(bmp) },
            onCameraStartFailed = { stopSenderStreaming() }
        )

        networkManager = NetworkManager(
            ioExecutor = ioExecutor,
            isDestroyedFlag = isDestroyedFlag,
            getEncoderConfigPacket = { videoCodecManager.getEncoderConfigPacket() },
            onControlCommand = { cmd -> handleControlCommand(cmd) },
            onVideoPacketReceived = { type, data -> videoCodecManager.onVideoPacketReceived(type, data) },
            onVideoPacketSent = { elapsedMs -> videoCodecManager.adjustDynamicBitrate(elapsedMs) }
        )

        audioManager = CctvAudioManager(
            mainHandler = mainHandler,
            ioExecutor = ioExecutor,
            isDestroyedFlag = isDestroyedFlag,
            getSenderAddress = { networkManager.senderAddress },
            getViewerAddress = { networkManager.viewerAddress },
            hasRecordAudioPermission = {
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            },
            onRequestPermission = { requestNeededPermissions() },
            onViewerMicStateChanged = { active ->
                if (::micButton.isInitialized && ::micIcon.isInitialized) {
                    UiComponents.updateMicButtonUi(this, micButton, micIcon, active)
                }
            }
        )
    }

    private fun handleControlCommand(line: String) {
        when {
            line == "FLASH:ON" -> videoCodecManager.setFlash(true)
            line == "FLASH:OFF" -> videoCodecManager.setFlash(false)
            line == "CODEC:HEVC" -> videoCodecManager.switchSenderCodec(VideoCodecMode.HEVC)
            line == "CODEC:AVC" -> videoCodecManager.switchSenderCodec(VideoCodecMode.AVC)
            line == "CODEC:JPEG" -> videoCodecManager.switchSenderCodec(VideoCodecMode.JPEG)
            line.startsWith("FOCUS:") -> {
                val parts = line.removePrefix("FOCUS:").split(",")
                if (parts.size == 2) {
                    val nx = parts[0].toFloatOrNull()
                    val ny = parts[1].toFloatOrNull()
                    if (nx != null && ny != null) {
                        videoCodecManager.triggerFocus(nx, ny)
                    }
                }
            }
        }
    }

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
        UiComponents.updateSenderButtonUi(this, senderStreamButton, senderStreamLabel, true)
        CctvService.start(this)
        audioManager.startSenderAudioStream()

        val st = senderPreviewView.surfaceTexture
        if (st != null) {
            videoCodecManager.openAndStartCamera(st)
        } else {
            senderPreviewView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    if (isSenderStreaming.get() && !videoCodecManager.hasActiveCamera()) {
                        videoCodecManager.openAndStartCamera(surface)
                    }
                }
                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
        }
    }

    private fun stopSenderStreaming(syncRelease: Boolean = false) {
        isSenderStreaming.set(false)
        audioManager.stopSenderAudioStream()
        videoCodecManager.stopCameraAndEncoder(syncRelease)
        CctvService.stop(this)
        if (!isDestroyedFlag.get() && ::senderStreamButton.isInitialized) {
            mainHandler.post {
                UiComponents.updateSenderButtonUi(this, senderStreamButton, senderStreamLabel, false)
            }
        }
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
            requestPermissions(missing.toTypedArray(), CctvConfig.REQUEST_PERMISSIONS)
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

    private fun buildViewerScreen() {
        viewerScreen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        viewerVideoView = UiComponents.createAspectRatioTextureView(this).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    videoCodecManager.onViewerSurfaceAvailable(surface)
                }
                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    videoCodecManager.onViewerSurfaceDestroyed()
                    return true
                }
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
            attachFocusTouchListener(this)
        }

        viewerScreen.addView(
            viewerVideoView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        viewerJpegView = UiComponents.createAspectRatioImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            attachFocusTouchListener(this)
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
                setStroke(UiComponents.dp(this@MainActivity, 2), Color.parseColor("#FFD60A"))
            }
        }
        val focusSize = UiComponents.dp(this, 64)
        viewerScreen.addView(focusIndicatorView, FrameLayout.LayoutParams(focusSize, focusSize))

        val capsule = UiComponents.createCapsuleContainer(this)

        micIcon = TextView(this).apply {
            text = "\uD83C\uDFA4"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }
        micButton = UiComponents.createCircleButton(this, micIcon).apply {
            setOnClickListener { audioManager.toggleViewerMic() }
        }

        flashIcon = TextView(this).apply {
            text = "\uD83D\uDD26"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }
        flashButton = UiComponents.createCircleButton(this, flashIcon).apply {
            setOnClickListener {
                val next = !isFlashOn.get()
                isFlashOn.set(next)
                UiComponents.updateFlashButtonUi(this@MainActivity, this, next)
                networkManager.sendControlCommand(if (next) "FLASH:ON" else "FLASH:OFF")
            }
        }

        val btnSize = UiComponents.dp(this, 36)
        capsule.addView(micButton, LinearLayout.LayoutParams(btnSize, btnSize))
        capsule.addView(View(this), LinearLayout.LayoutParams(UiComponents.dp(this, 8), UiComponents.dp(this, 1)))
        capsule.addView(flashButton, LinearLayout.LayoutParams(btnSize, btnSize))

        val capsuleLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = UiComponents.dp(this@MainActivity, 20)
            rightMargin = UiComponents.dp(this@MainActivity, 20)
        }
        viewerScreen.addView(capsule, capsuleLp)

        // Baris tombol pojok kiri atas: Codec (H.264 / H.265 / JPEG) + IP Tailscale
        val topLeftRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val padH = UiComponents.dp(this, 14)
        val padV = UiComponents.dp(this, 8)

        codecLabel = TextView(this).apply {
            text = "H.264"
            setTextColor(Color.parseColor("#334155"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
        }
        codecButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(padH, padV, padH, padV)
            background = UiComponents.createPillBackground(
                this@MainActivity,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(codecLabel)
            setOnClickListener {
                val nextMode = videoCodecManager.cycleViewerCodecMode()
                UiComponents.updateCodecButtonUi(this@MainActivity, this, codecLabel, nextMode)
                if (nextMode == VideoCodecMode.JPEG) {
                    viewerVideoView.visibility = View.GONE
                    viewerJpegView.visibility = View.VISIBLE
                    networkManager.sendControlCommand("CODEC:JPEG")
                } else {
                    viewerJpegView.visibility = View.GONE
                    viewerVideoView.visibility = View.VISIBLE
                    networkManager.sendControlCommand(
                        if (nextMode == VideoCodecMode.HEVC) "CODEC:HEVC" else "CODEC:AVC"
                    )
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
            setPadding(padH, padV, padH, padV)
            background = UiComponents.createPillBackground(
                this@MainActivity,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(ipLabel)
            setOnClickListener { openManualIpDialog() }
        }

        topLeftRow.addView(codecButton)
        topLeftRow.addView(View(this), LinearLayout.LayoutParams(UiComponents.dp(this, 8), UiComponents.dp(this, 1)))
        topLeftRow.addView(ipButton)

        val topLeftLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply {
            topMargin = UiComponents.dp(this@MainActivity, 20)
            leftMargin = UiComponents.dp(this@MainActivity, 20)
        }
        viewerScreen.addView(topLeftRow, topLeftLp)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachFocusTouchListener(targetView: View) {
        targetView.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP && view.width > 0 && view.height > 0) {
                val normX = (event.x / view.width).coerceIn(0f, 1f)
                val normY = (event.y / view.height).coerceIn(0f, 1f)
                UiComponents.showFocusIndicator(
                    this,
                    focusIndicatorView,
                    mainHandler,
                    view.left + event.x,
                    view.top + event.y
                )
                val fx = String.format(Locale.US, "%.3f", normX)
                val fy = String.format(Locale.US, "%.3f", normY)
                networkManager.sendControlCommand("FOCUS:$fx,$fy")
            }
            true
        }
    }

    private fun openManualIpDialog() {
        val prefs = getSharedPreferences(CctvConfig.PREFS_NAME, MODE_PRIVATE)
        val currentIp = prefs.getString(CctvConfig.KEY_MANUAL_IP, "").orEmpty()
        UiComponents.showManualIpDialog(
            context = this,
            currentIp = currentIp,
            onConnect = { ip ->
                prefs.edit().putString(CctvConfig.KEY_MANUAL_IP, ip).apply()
                UiComponents.updateIpButtonUi(this, ipButton, ipLabel, ip)
                if (ip.isEmpty()) {
                    networkManager.resetToLocalDiscovery()
                } else {
                    networkManager.connectToManualIp(ip)
                }
            },
            onResetLocal = {
                prefs.edit().remove(CctvConfig.KEY_MANUAL_IP).apply()
                UiComponents.updateIpButtonUi(this, ipButton, ipLabel, "")
                networkManager.resetToLocalDiscovery()
            }
        )
    }

    // =========================================================================
    // UI: SENDER SCREEN (vivo 2007)
    // =========================================================================

    private fun buildSenderScreen() {
        senderScreen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val oneDp = UiComponents.dp(this, 1)
        senderPreviewView = TextureView(this)
        senderScreen.addView(senderPreviewView, FrameLayout.LayoutParams(oneDp, oneDp))

        val capsule = UiComponents.createCapsuleContainer(this)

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

        val padH = UiComponents.dp(this, 20)
        senderStreamButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(padH, 0, padH, 0)
            background = UiComponents.createPillBackground(
                this@MainActivity,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(senderStreamIcon)
            addView(View(this@MainActivity), LinearLayout.LayoutParams(UiComponents.dp(this@MainActivity, 8), oneDp))
            addView(senderStreamLabel)
            setOnClickListener { toggleSenderStreaming() }
        }

        capsule.addView(
            senderStreamButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                UiComponents.dp(this, 44)
            )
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
}