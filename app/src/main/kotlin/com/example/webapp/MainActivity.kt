package com.example.webapp

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import org.json.JSONArray
import org.webrtc.*
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val signalBase = "https://webrtc-signal.sudaapip.workers.dev"
    private val roomCodeDefault = "123456"
    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    private val io = Executors.newCachedThreadPool()
    private val signalQueue = Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var role = "unknown"
    private var roomCode = roomCodeDefault
    private var cursor = 0L
    private var peer: PeerConnection? = null
    private var factory: PeerConnectionFactory? = null
    private var egl: EglBase? = null
    private var capturer: CameraVideoCapturer? = null
    private var videoSource: VideoSource? = null
    private var audioSource: AudioSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var localAudioTrack: AudioTrack? = null
    private var talkbackTrack: AudioTrack? = null
    private var talkbackSource: AudioSource? = null
    private var videoSender: RtpSender? = null
    private var audioSender: RtpSender? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var polling = false
    private var torchEnabled = false
    private var frontCamera = false
    private var cameraIdForTorch: String? = null
    private var currentVideoBitrate = 1_800_000
    private var currentAudioBitrate = 64_000
    private var currentFps = 30
    private var currentWidth = 1280
    private var currentHeight = 720
    private var micEnabled = false
    private lateinit var root: FrameLayout
    private lateinit var status: TextView
    private lateinit var debug: TextView
    private lateinit var batteryText: TextView
    private lateinit var cameraMessage: TextView
    private lateinit var homeScreen: LinearLayout
    private lateinit var detailScreen: FrameLayout
    private lateinit var cameraScreen: LinearLayout
    private lateinit var micButton: Button
    private lateinit var flashlightButton: Button
    private lateinit var cameraButton: Button
    private lateinit var codeInput: EditText
    private lateinit var qualitySpinner: Spinner
    private lateinit var bitrateSpinner: Spinner
    private lateinit var fpsSpinner: Spinner
    private lateinit var audioBitrateSpinner: Spinner
    private var cameraPermissionPending = false
    private val diagnosticLog = StringBuilder()
    @Volatile private var errorConsoleShown = false
    private var previousExceptionHandler: Thread.UncaughtExceptionHandler? = null

    private fun installCrashHandler() {
        previousExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val report = buildString {
                append("RUMAH CCTV CRASH REPORT\n")
                append("Thread: ").append(thread.name).append("\n")
                append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n\n")
                append(android.util.Log.getStackTraceString(error))
                synchronized(diagnosticLog) {
                    if (diagnosticLog.isNotEmpty()) append("\n\n--- APP LOG ---\n").append(diagnosticLog)
                }
            }
            copyDiagnostic(report)
            try {
                if (thread === mainLooper.thread) {
                    runOnUiThread { showErrorConsole(report) }
                } else {
                    mainHandler.post { showErrorConsole(report) }
                }
            } catch (_: Throwable) {}
                // Keep the process alive where Android permits it so the report remains visible.
        }
    }

    private fun copyDiagnostic(value: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Rumah CCTV error report", value))
        } catch (_: Throwable) {}
    }

    private fun showErrorConsole(report: String) {
        if (errorConsoleShown) return
        errorConsoleShown = true
        copyDiagnostic(report)
        val content = TextView(this).apply {
            text = report
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(255, 220, 220))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(18, 18, 18))
            addView(content)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Aplikasi mengalami error")
            .setMessage("Laporan error sudah otomatis disalin ke clipboard. Salinannya bisa langsung kamu paste ke chat.")
            .setView(scroll)
            .setCancelable(false)
            .setPositiveButton("Tutup", null)
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashHandler()
        try {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.decorView.systemUiVisibility = 0
        role = when {
            Build.MODEL.contains("1901", true) -> "viewer"
            Build.MODEL.contains("2007", true) -> "camera"
            else -> "unknown"
        }
        buildUi()
        log("INFO", "Model: ${Build.MANUFACTURER} ${Build.MODEL} • mode: $role")
        log("INFO", "Native Kotlin UI • WebRTC • Worker D1 signaling")
        if (role == "viewer") {
            showDetail()
            startViewer()
        } else if (role == "camera") {
            showCamera()
            ensureMediaPermissions { startCameraSender() }
        } else {
            showHome()
            setStatus("Perangkat belum dikonfigurasi")
            log("WARN", "Model perangkat belum dikenali sebagai vivo 1901 / vivo 2007.")
        }
        updateBattery()
        } catch (error: Throwable) {
        } catch (error: Throwable) {
            val report = buildString {
                append("RUMAH CCTV STARTUP ERROR\n")
                append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n\n")
                append(android.util.Log.getStackTraceString(error))
                synchronized(diagnosticLog) {
                    if (diagnosticLog.isNotEmpty()) append("\n\n--- APP LOG ---\n").append(diagnosticLog)
                }
            }
            copyDiagnostic(report)
            try {
                if (::root.isInitialized) showErrorConsole(report)
                else {
                    val fallback = TextView(this).apply {
                        text = "Aplikasi mengalami error saat dibuka. Laporan otomatis disalin ke clipboard.\n\n$report"
                        setTextColor(Color.WHITE)
                        setBackgroundColor(Color.BLACK)
                        textSize = 11f
                        typeface = Typeface.MONOSPACE
                        setPadding(20, 20, 20, 20)
                        setTextIsSelectable(true)
                    }
                    setContentView(ScrollView(this).apply { addView(fallback) })
                }
            } catch (_: Throwable) {}
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(245, 245, 245)) }
        homeScreen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        val homeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            setPadding(dp(18), dp(15), dp(18), dp(15))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(70, 76, 78), Color.rgb(35, 38, 38))
            ).apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0x55ffffff) }
            elevation = dp(5).toFloat()
        }
        val cardTop = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        cardTop.addView(text("●  Rumah", 16f, Color.WHITE, true), LinearLayout.LayoutParams(0, dp(32), 1f))
        batteryText = text("▣ --%", 14f, Color.WHITE, true)
        cardTop.addView(batteryText)
        homeCard.addView(cardTop)
        homeCard.layoutParams = LinearLayout.LayoutParams(dp(320), dp(170))
        homeCard.setOnClickListener { showDetail(); startViewer() }
        homeScreen.addView(homeCard)
        val cameraMode = Button(this).apply {
            text = "Gunakan HP ini sebagai kamera"
            setOnClickListener { showCamera(); roomCode = roomCodeDefault }
        }
        homeScreen.addView(cameraMode, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)).apply { topMargin = dp(24) })

        detailScreen = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        remoteRenderer = SurfaceViewRenderer(this).apply {
            setZOrderMediaOverlay(false)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        }
        detailScreen.addView(remoteRenderer, FrameLayout.LayoutParams(-1, -1))
        status = text("Menyiapkan koneksi kamera…", 12f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xBB101010.toInt()); cornerRadius = dp(22).toFloat()
            }
        }
        detailScreen.addView(status, FrameLayout.LayoutParams(-2, dp(38), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(18) })
        val back = Button(this).apply {
            text = "‹"
            textSize = 32f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { showHome() }
        }
        detailScreen.addView(back, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.START).apply { topMargin = dp(8); leftMargin = dp(8) })
        val capsule = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(245,245,245)); cornerRadius = dp(40).toFloat()
                setStroke(dp(1), 0x22000000)
            }
            elevation = dp(10).toFloat()
        }
        fun control(label: String): Button = Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.rgb(35,35,35))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE); cornerRadius = dp(30).toFloat(); setStroke(dp(1), 0xffd7d7d7.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(4); marginEnd = dp(4) }
        }
        micButton = control("🎙")
        cameraButton = control("⟳")
        flashlightButton = control("☼")
        micButton.setOnClickListener { toggleTalkback() }
        cameraButton.setOnClickListener { sendControl(JSONObject().put("action", "switch-camera")) }
        flashlightButton.setOnClickListener {
            torchEnabled = !torchEnabled
            flashlightButton.text = if (torchEnabled) "☼ ON" else "☼"
            sendControl(JSONObject().put("action", "torch").put("enabled", torchEnabled))
        }
        capsule.addView(micButton); capsule.addView(cameraButton); capsule.addView(flashlightButton)
        detailScreen.addView(capsule, FrameLayout.LayoutParams(-2, dp(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(20) })

        cameraScreen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(22), dp(16), dp(24))
            setBackgroundColor(Color.rgb(16,16,16))
        }
        cameraScreen.addView(text("Mode Kamera", 19f, Color.WHITE, true), LinearLayout.LayoutParams(-2, dp(38)))
        cameraScreen.addView(text("Masukkan kode 6 digit dari HP utama", 13f, 0xffd0d0d0.toInt()), LinearLayout.LayoutParams(-1, dp(32)))
        codeInput = EditText(this).apply {
            setText(roomCodeDefault); setTextColor(Color.WHITE); setHintTextColor(0xff999999.toInt())
            setHint("000000"); textSize = 22f; gravity = Gravity.CENTER
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(6))
            setBackgroundColor(0xff202020.toInt())
        }
        cameraScreen.addView(codeInput, LinearLayout.LayoutParams(dp(320), dp(50)))
        val applyCode = Button(this).apply {
            text = "Gunakan kode"
            setOnClickListener {
                val value = codeInput.text.toString()
                if (!value.matches(Regex("\\d{6}"))) {
                    setStatus("Kode harus terdiri dari 6 angka.")
                } else {
                    roomCode = value
                    setStatus("Kode tujuan: $roomCode")
                    ensureMediaPermissions { startCameraSender() }
                }
            }
        }
        cameraScreen.addView(applyCode, LinearLayout.LayoutParams(dp(320), dp(48)).apply { topMargin = dp(8) })
        cameraScreen.addView(text("Resolusi video", 13f, 0xffd0d0d0.toInt()), LinearLayout.LayoutParams(-1, dp(32)))
        qualitySpinner = spinner(listOf("480p · 854 × 480", "720p · 1280 × 720", "1080p · 1920 × 1080"), 1)
        cameraScreen.addView(qualitySpinner, LinearLayout.LayoutParams(dp(320), dp(48)))
        cameraScreen.addView(text("Bitrate video", 13f, 0xffd0d0d0.toInt()), LinearLayout.LayoutParams(-1, dp(32)))
        bitrateSpinner = spinner(listOf("0,5 Mbps · sangat hemat", "1 Mbps", "1,8 Mbps · seimbang", "2,5 Mbps", "3,5 Mbps", "5 Mbps · tinggi", "8 Mbps · maksimum"), 2)
        cameraScreen.addView(bitrateSpinner, LinearLayout.LayoutParams(dp(320), dp(48)))
        cameraScreen.addView(text("Frame rate", 13f, 0xffd0d0d0.toInt()), LinearLayout.LayoutParams(-1, dp(32)))
        fpsSpinner = spinner(listOf("15 FPS · hemat", "24 FPS", "30 FPS · normal", "60 FPS · lebih halus"), 2)
        cameraScreen.addView(fpsSpinner, LinearLayout.LayoutParams(dp(320), dp(48)))
        cameraScreen.addView(text("Bitrate audio", 13f, 0xffd0d0d0.toInt()), LinearLayout.LayoutParams(-1, dp(32)))
        audioBitrateSpinner = spinner(listOf("32 kbps · hemat", "64 kbps · normal", "96 kbps · tinggi", "128 kbps · maksimum"), 1)
        cameraScreen.addView(audioBitrateSpinner, LinearLayout.LayoutParams(dp(320), dp(48)))
        cameraScreen.addView(text("Pengaturan diterapkan saat kamera dimulai. Nilai aktual dibatasi kemampuan perangkat dan jaringan.", 11f, 0xff929292.toInt()), LinearLayout.LayoutParams(dp(320), dp(42)))
        localRenderer = SurfaceViewRenderer(this).apply {
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            visibility = View.GONE
        }
        cameraScreen.addView(localRenderer, LinearLayout.LayoutParams(dp(260), dp(170)).apply { topMargin = dp(10) })
        cameraMessage = text("Menyiapkan kamera otomatis…", 14f, 0xffc8c8c8.toInt())
        cameraScreen.addView(cameraMessage, LinearLayout.LayoutParams(-1, dp(40)))
        debug = text("[console] Menyiapkan halaman kamera…", 10f, 0xffd7f7d7.toInt()).apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(5,5,5)); cornerRadius = dp(10).toFloat(); setStroke(dp(1), 0xff393939.toInt())
            }
        }
        debug.visibility = View.GONE
        cameraScreen.addView(debug, LinearLayout.LayoutParams(-1, dp(190)).apply { topMargin = dp(8) })
        val cameraBack = Button(this).apply { text = "Kembali"; setOnClickListener { stopAll(); showHome(); } }
        cameraScreen.addView(cameraBack, LinearLayout.LayoutParams(-2, dp(44)).apply { topMargin = dp(6) })

        root.addView(homeScreen, FrameLayout.LayoutParams(-1, -1))
        root.addView(detailScreen, FrameLayout.LayoutParams(-1, -1))
        val cameraScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(cameraScreen, ViewGroup.LayoutParams(-1, -2))
        }
        root.addView(cameraScroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        initRenderers()
    }

    private fun spinner(items: List<String>, selected: Int): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected)
    }

    private fun initRenderers() {
        egl = EglBase.create()
        remoteRenderer?.init(egl!!.eglBaseContext, null)
        localRenderer?.init(egl!!.eglBaseContext, null)
    }

    private fun showHome() {
        homeScreen.visibility = View.VISIBLE
        detailScreen.visibility = View.GONE
        cameraScreen.visibility = View.GONE
    }
    private fun showDetail() {
        homeScreen.visibility = View.GONE
        detailScreen.visibility = View.VISIBLE
        cameraScreen.visibility = View.GONE
    }
    private fun showCamera() {
        homeScreen.visibility = View.GONE
        detailScreen.visibility = View.GONE
        cameraScreen.visibility = View.VISIBLE
    }

    private fun setStatus(message: String) {
        runOnUiThread {
            if (::status.isInitialized) status.text = message
            if (::cameraMessage.isInitialized) cameraMessage.text = message
            log("INFO", message)
        }
    }

    private fun log(level: String, message: String) {
        val line = "[${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())}] [$level] $message"
        android.util.Log.println(
            when (level) { "ERROR" -> android.util.Log.ERROR; "WARN" -> android.util.Log.WARN; else -> android.util.Log.INFO },
            "RumahCCTV", line
        )
        synchronized(diagnosticLog) {
            diagnosticLog.append(line).append('\n')
            if (diagnosticLog.length > 24000) diagnosticLog.delete(0, diagnosticLog.length - 24000)
        }
        if (::debug.isInitialized) runOnUiThread {
            debug.append("\n$line")
            val layout = debug.layout
            if (layout != null) debug.scrollTo(0, layout.getLineTop(debug.lineCount) - debug.height)
        }
        if (level == "ERROR") {
            val report = synchronized(diagnosticLog) { diagnosticLog.toString() }
            runOnUiThread {
                showErrorConsole("RUMAH CCTV ERROR REPORT\nDevice: ${Build.MANUFACTURER} ${Build.MODEL}\n\n$report")
            }
        }
    }

    private fun updateBattery() {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (::batteryText.isInitialized) batteryText.text = "▣ ${if (pct >= 0) "$pct%" else "--%"}"
    }

    private fun ensureMediaPermissions(onGranted: () -> Unit) {
        val missing = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) onGranted()
        else {
            cameraPermissionPending = true
            pendingStart = onGranted
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 701)
        }
    }
    private var pendingStart: (() -> Unit)? = null
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 701) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (granted) pendingStart?.invoke() else setStatus("Izin kamera ditolak.")
            pendingStart = null
        }
    }

    private fun initWebRtc() {
        if (factory != null) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions()
        )
        val options = PeerConnectionFactory.Options()
        factory = PeerConnectionFactory.builder()
            .setOptions(options)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl!!.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl!!.eglBaseContext))
            .createPeerConnectionFactory()
        log("SUCCESS", "WebRTC native factory siap.")
    }

    private fun createPeer(): PeerConnection? {
        initWebRtc()
        try { peer?.close() } catch (_: Exception) {}
        cursor = 0
        val ice = listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        val config = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        peer = factory?.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) { log("INFO", "Signaling: $state") }
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) { log("INFO", "ICE: $state") }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) { log("INFO", "ICE gathering: $state") }
            override fun onIceCandidate(candidate: IceCandidate) {
                sendSignal("candidate", JSONObject().put("sdpMid", candidate.sdpMid).put("sdpMLineIndex", candidate.sdpMLineIndex).put("candidate", candidate.sdp))
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                val track = receiver.track()
                if (track is VideoTrack) {
                    remoteVideoTrack = track
                    runOnUiThread { remoteRenderer?.visibility = View.VISIBLE; track.addSink(remoteRenderer) }
                    setStatus("Kamera terhubung")
                } else if (track is AudioTrack) {
                    track.setEnabled(true)
                    log("SUCCESS", if (role == "camera") "Audio talkback diterima." else "Audio kamera diterima.")
                }
            }
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                log("INFO", "WebRTC state: $newState")
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> setStatus("Kamera terhubung")
                    PeerConnection.PeerConnectionState.DISCONNECTED, PeerConnection.PeerConnectionState.FAILED -> {
                        setStatus("Koneksi terputus • mencoba ulang…")
                        if (role == "camera") mainHandler.postDelayed({ if (localVideoTrack != null) connectCamera() }, 3000)
                        else mainHandler.postDelayed({ if (role == "viewer") startViewer() }, 2500)
                    }
                    else -> {}
                }
            }
            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    remoteVideoTrack = track
                    runOnUiThread { remoteRenderer?.visibility = View.VISIBLE; track.addSink(remoteRenderer) }
                    setStatus("Kamera terhubung")
                } else if (track is AudioTrack) {
                    track.setEnabled(true)
                    log("SUCCESS", if (role == "camera") "Audio talkback diterima." else "Audio kamera diterima.")
                }
            }
        })
        return peer
    }

    private fun startViewer() {
        if (role != "viewer") return
        roomCode = roomCodeDefault
        setStatus("Menunggu kamera melalui signaling…")
        val pc = createPeer() ?: return
        pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV))
        startPolling()
    }

    private fun qualityValues() {
        when (qualitySpinner.selectedItemPosition) {
            0 -> { currentWidth = 854; currentHeight = 480 }
            1 -> { currentWidth = 1280; currentHeight = 720 }
            else -> { currentWidth = 1920; currentHeight = 1080 }
        }
        currentVideoBitrate = listOf(500000,1000000,1800000,2500000,3500000,5000000,8000000)[bitrateSpinner.selectedItemPosition]
        currentFps = listOf(15,24,30,60)[fpsSpinner.selectedItemPosition]
        currentAudioBitrate = listOf(32000,64000,96000,128000)[audioBitrateSpinner.selectedItemPosition]
    }

    private fun startCameraSender() {
        if (localVideoTrack != null) return
        qualityValues()
        roomCode = roomCode.ifBlank { roomCodeDefault }
        setStatus("Meminta akses kamera belakang…")
        log("INFO", "Membuka kamera native: ${currentWidth}x$currentHeight @ $currentFps FPS")
        try {
            initWebRtc()
            val enumerator = Camera2Enumerator(this)
            val backName = enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }
            val chosen = backName ?: enumerator.deviceNames.firstOrNull()
            if (chosen == null) throw IllegalStateException("Tidak ada kamera yang tersedia.")
            cameraIdForTorch = chosen
            frontCamera = enumerator.isFrontFacing(chosen)
            capturer = enumerator.createCapturer(chosen, null)
                ?: throw IllegalStateException("Gagal membuat camera capturer.")
            videoSource = factory!!.createVideoSource(false)
            val surfaceHelper = SurfaceTextureHelper.create("CCTV-Capture", egl!!.eglBaseContext)
            capturer!!.initialize(surfaceHelper, this, videoSource!!.capturerObserver)
            capturer!!.startCapture(currentWidth, currentHeight, currentFps)
            localVideoTrack = factory!!.createVideoTrack("camera-video", videoSource)
            localRenderer?.visibility = View.VISIBLE
            localVideoTrack?.addSink(localRenderer)
            audioSource = factory!!.createAudioSource(MediaConstraints())
            localAudioTrack = factory!!.createAudioTrack("camera-audio", audioSource)
            localAudioTrack?.setEnabled(true)
            log("SUCCESS", "Video track aktif.")
            log("SUCCESS", "Audio track native disiapkan.")
            createPeer()
            connectCamera()
        } catch (e: Exception) {
            log("ERROR", "Gagal membuka media: ${e.message}")
            setStatus("Tidak bisa membuka kamera: ${e.message}")
        }
    }

    private fun connectCamera() {
        val pc = peer ?: createPeer() ?: return
        if (pc.connectionState() == PeerConnection.PeerConnectionState.CONNECTED ||
            pc.connectionState() == PeerConnection.PeerConnectionState.CONNECTING) return
        try {
            videoSender = pc.addTrack(localVideoTrack, listOf("camera-stream"))
            audioSender = pc.addTrack(localAudioTrack, listOf("camera-stream"))
            applySenderParameters(videoSender, currentVideoBitrate, currentFps)
            applySenderParameters(audioSender, currentAudioBitrate, null)
            val constraints = MediaConstraints()
            pc.createOffer(object : SdpObserver {
                override fun onCreateSuccess(desc: SessionDescription) {
                    pc.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            sendSignal("offer", JSONObject().put("type", desc.type.canonicalForm()).put("sdp", desc.description))
                            startPolling()
                            setStatus("Menunggu viewer…")
                            log("SUCCESS", "Offer native dikirim melalui Worker.")
                        }
                        override fun onSetFailure(error: String) { log("ERROR", "Set local SDP: $error") }
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onCreateFailure(p0: String?) {}
                    }, desc)
                }
                override fun onSetSuccess() {}
                override fun onCreateFailure(error: String) { log("ERROR", "Create offer: $error") }
                override fun onSetFailure(error: String) {}
            }, constraints)
        } catch (e: Exception) {
            log("ERROR", "Gagal membuat offer: ${e.message}")
            mainHandler.postDelayed({ connectCamera() }, 3000)
        }
    }

    private fun applySenderParameters(sender: RtpSender?, bitrate: Int, fps: Int?) {
        if (sender == null) return
        try {
            val p = sender.parameters
            if (p.encodings.isNotEmpty()) {
                p.encodings[0].maxBitrateBps = bitrate
                if (fps != null) p.encodings[0].maxFramerate = fps
                sender.parameters = p
            }
        } catch (e: Exception) { log("WARN", "Gagal menerapkan bitrate: ${e.message}") }
    }

    private fun startPolling() {
        if (polling) return
        polling = true
        io.execute {
            while (polling) {
                try {
                    val url = "$signalBase/signal/$roomCode?role=$role&after=$cursor"
                    val request = Request.Builder().url(url).get().build()
                    http.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            val json = JSONObject(response.body?.string().orEmpty())
                            val messages = json.optJSONArray("messages") ?: JSONArray()
                            for (i in 0 until messages.length()) {
                                val msg = messages.getJSONObject(i)
                                cursor = maxOf(cursor, msg.optLong("id"))
                                handleSignal(msg)
                            }
                        } else log("WARN", "Polling HTTP ${response.code}")
                    }
                } catch (e: Exception) { log("WARN", "Polling signaling: ${e.message}") }
                try { Thread.sleep(1200) } catch (_: InterruptedException) { break }
            }
        }
    }

    private fun sendSignal(type: String, data: JSONObject) {
        signalQueue.execute {
            try {
                val body = JSONObject().put("type", type).put("data", data)
                    .toString().toRequestBody("application/json".toMediaType())
                val request = Request.Builder().url("$signalBase/signal/$roomCode?role=$role").post(body).build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) log("WARN", "Signal POST HTTP ${response.code}")
                }
            } catch (e: Exception) { log("WARN", "Gagal kirim $type: ${e.message}") }
        }
    }

    private fun handleSignal(msg: JSONObject) {
        val pc = peer ?: return
        val type = msg.optString("type")
        val data = msg.optJSONObject("data") ?: return
        when (type) {
            "offer" -> {
                val desc = SessionDescription(SessionDescription.Type.fromCanonicalForm(data.optString("type")), data.optString("sdp"))
                pc.setRemoteDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        pc.createAnswer(object : SdpObserver {
                            override fun onCreateSuccess(answer: SessionDescription) {
                                pc.setLocalDescription(object : SdpObserver {
                                    override fun onSetSuccess() {
                                        sendSignal("answer", JSONObject().put("type", answer.type.canonicalForm()).put("sdp", answer.description))
                                        log("SUCCESS", "Offer diterima; answer dikirim.")
                                    }
                                    override fun onSetFailure(error: String) { log("ERROR", error) }
                                    override fun onCreateSuccess(p0: SessionDescription?) {}
                                    override fun onCreateFailure(p0: String?) {}
                                }, answer)
                            }
                            override fun onSetSuccess() {}
                            override fun onCreateFailure(error: String) { log("ERROR", "Create answer: $error") }
                            override fun onSetFailure(error: String) {}
                        }, MediaConstraints())
                    }
                    override fun onSetFailure(error: String) { log("ERROR", "Remote offer: $error") }
                    override fun onCreateSuccess(p0: SessionDescription?) {}
                    override fun onCreateFailure(p0: String?) {}
                }, desc)
            }
            "answer" -> {
                val desc = SessionDescription(SessionDescription.Type.fromCanonicalForm(data.optString("type")), data.optString("sdp"))
                pc.setRemoteDescription(object : SdpObserver {
                    override fun onSetSuccess() { log("SUCCESS", "Answer remote diterima.") }
                    override fun onSetFailure(error: String) { log("ERROR", "Remote answer: $error") }
                    override fun onCreateSuccess(p0: SessionDescription?) {}
                    override fun onCreateFailure(p0: String?) {}
                }, desc)
            }
            "candidate" -> {
                val candidate = IceCandidate(data.optString("sdpMid"), data.optInt("sdpMLineIndex"), data.optString("candidate"))
                try { pc.addIceCandidate(candidate) } catch (e: Exception) { log("WARN", "ICE candidate: ${e.message}") }
            }
            "control" -> if (role == "camera") handleRemoteControl(data)
        }
    }

    private fun handleRemoteControl(data: JSONObject) {
        when (data.optString("action")) {
            "switch-camera" -> {
                capturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                    override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                        frontCamera = isFrontCamera
                        cameraIdForTorch = Camera2Enumerator(this@MainActivity).deviceNames.firstOrNull {
                            if (isFrontCamera) Camera2Enumerator(this@MainActivity).isFrontFacing(it)
                            else Camera2Enumerator(this@MainActivity).isBackFacing(it)
                        }
                        log("SUCCESS", "Kamera diganti: ${if (isFrontCamera) "depan" else "belakang"}")
                    }
                    override fun onCameraSwitchError(error: String) { log("ERROR", "Tukar kamera: $error") }
                })
            }
            "torch" -> setTorch(data.optBoolean("enabled"))
        }
    }

    private fun setTorch(enabled: Boolean) {
        try {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cameraIdForTorch ?: manager.cameraIdList.first()
            manager.setTorchMode(id, enabled)
            torchEnabled = enabled
            log("SUCCESS", "Senter ${if (enabled) "ON" else "OFF"}")
        } catch (e: Exception) {
            log("WARN", "Torch tidak tersedia: ${e.message}")
        }
    }

    private fun sendControl(data: JSONObject) {
        sendSignal("control", data)
    }

    private fun toggleTalkback() {
        if (role != "viewer" || peer == null) return
        if (!micEnabled) {
            ensureMediaPermissions {
                try {
                    talkbackSource = factory!!.createAudioSource(MediaConstraints())
                    talkbackTrack = factory!!.createAudioTrack("viewer-talkback", talkbackSource)
                    talkbackTrack?.setEnabled(true)
                    val sender = peer!!.senders.firstOrNull { it.track()?.kind() == "audio" }
                    if (sender != null) sender.setTrack(talkbackTrack, false)
                    else peer!!.addTrack(talkbackTrack, listOf("talkback"))
                    micEnabled = true
                    micButton.text = "🎙 ON"
                    log("SUCCESS", "Talkback aktif: suara pemantau dikirim ke HP kamera.")
                } catch (e: Exception) {
                    micEnabled = false
                    micButton.text = "🎙"
                    log("ERROR", "Talkback gagal: ${e.message}")
                }
            }
        } else {
            talkbackTrack?.setEnabled(false)
            talkbackTrack?.dispose()
            talkbackSource?.dispose()
            talkbackTrack = null
            talkbackSource = null
            micEnabled = false
            micButton.text = "🎙"
            log("INFO", "Talkback dimatikan.")
        }
    }

    private fun stopAll() {
        polling = false
        try { peer?.close() } catch (_: Exception) {}
        peer = null
        try { capturer?.stopCapture() } catch (_: Exception) {}
        try { capturer?.dispose() } catch (_: Exception) {}
        capturer = null
        localVideoTrack?.dispose(); localVideoTrack = null
        localAudioTrack?.dispose(); localAudioTrack = null
        videoSource?.dispose(); videoSource = null
        audioSource?.dispose(); audioSource = null
        talkbackTrack?.dispose(); talkbackTrack = null
        talkbackSource?.dispose(); talkbackSource = null
        remoteVideoTrack = null
        videoSender = null; audioSender = null
        micEnabled = false; torchEnabled = false
        try { remoteRenderer?.clearImage() } catch (_: Exception) {}
        try { localRenderer?.clearImage() } catch (_: Exception) {}
        log("INFO", "Sesi kamera dihentikan.")
    }

    override fun onDestroy() {
        stopAll()
        try { remoteRenderer?.release() } catch (_: Exception) {}
        try { localRenderer?.release() } catch (_: Exception) {}
        try { factory?.dispose() } catch (_: Exception) {}
        try { egl?.release() } catch (_: Exception) {}
        io.shutdownNow()
        signalQueue.shutdownNow()
        super.onDestroy()
    }
}
