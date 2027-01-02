package app.cctv.hd

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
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
import android.os.BatteryManager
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
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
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
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {

    companion object {
        private const val REQ_PERMISSIONS = 1001

        // Port jaringan
        private const val VIDEO_PORT = 5000
        private const val CONTROL_PORT = 5001
        private const val AUDIO_SENDER_TO_VIEWER_PORT = 5002
        private const val AUDIO_VIEWER_TO_SENDER_PORT = 5003
        private const val DISCOVERY_PORT = 5004
        private const val DISCOVERY_MAGIC = "CCTV_HD_DISCOVER"
        private const val DISCOVERY_REPLY = "CCTV_HD_HERE"

        // Konfigurasi video (stabil & anti-patah-patah)
        private const val VIDEO_WIDTH = 1280
        private const val VIDEO_HEIGHT = 720
        private const val VIDEO_FPS = 30
        private const val TARGET_BITRATE = 4_000_000 // 4 Mbps
        private const val I_FRAME_INTERVAL = 1
        private const val JPEG_QUALITY = 75

        // Konfigurasi audio hemat kuota (16 kHz, 16-bit mono, 20 ms = 640 byte)
        private const val SAMPLE_RATE = 16000
        private const val AUDIO_PACKET_BYTES = 640

        // Tipe paket video
        private const val PACKET_H264_CONFIG: Byte = 1
        private const val PACKET_H264_FRAME: Byte = 2
        private const val PACKET_H265_CONFIG: Byte = 3
        private const val PACKET_H265_FRAME: Byte = 4
        private const val PACKET_JPEG_FRAME: Byte = 5

        // Mode codec
        private const val CODEC_H264 = "H.264"
        private const val CODEC_H265 = "H.265"
        private const val CODEC_JPEG = "JPEG"

        // Preferensi
        private const val PREFS_NAME = "cctv_hd_prefs"
        private const val KEY_LAST_VPN_IP = "last_vpn_ip"
    }

    // State global
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isDestroyedFlag = AtomicBoolean(false)
    private val isSenderMode = AtomicBoolean(false)
    private val isSenderStreaming = AtomicBoolean(false)
    private val isEncodingFrame = AtomicBoolean(false)
    private val isJpegRendering = AtomicBoolean(false)
    private val isViewerMicActive = AtomicBoolean(false)
    private val isFlashOn = AtomicBoolean(false)

    // Executor terpisah
    private val ioExecutor = Executors.newCachedThreadPool()
    private val videoEncodeExecutor = Executors.newSingleThreadExecutor()

    // Lock sinkronisasi agar tidak force close saat stop/switch
    private val encoderLock = Any()
    private val decoderLock = Any()
    private val videoOutLock = Any()
    private val controlWriteLock = Any()

    // UI references
    private lateinit var rootContainer: FrameLayout
    private lateinit var textureView: TextureView
    private lateinit var jpegImageView: ImageView
    private lateinit var statusText: TextView
    private lateinit var codecButton: TextView
    private lateinit var ipButton: TextView
    private lateinit var batteryBadge: TextView
    private lateinit var micButton: TextView
    private lateinit var flashButton: TextView
    private lateinit var senderToggleBtn: Button

    // Codec state
    @Volatile private var currentCodec: String = CODEC_H264
    private var videoEncoder: MediaCodec? = null
    private var videoDecoder: MediaCodec? = null
    private var decoderSurface: Surface? = null
    private var decoderCodecName: String? = null
    private var encoderConfigBytes: ByteArray? = null

    // Buffer reuse anti-OOM untuk HP Sender RAM 3 GB
    private var nv21Buffer: ByteArray? = null
    private var nv12Buffer: ByteArray? = null

    // Kamera legacy (kompatibel luas di HP lawas & background)
    @Suppress("DEPRECATION")
    private var legacyCamera: Camera? = null
    private var previewWidth = VIDEO_WIDTH
    private var previewHeight = VIDEO_HEIGHT
    private var dummySurfaceTexture: SurfaceTexture? = null

    // Socket & jaringan
    @Volatile private var remoteViewerAddress: InetAddress? = null
    @Volatile private var remoteSenderAddress: InetAddress? = null
    private var videoServerSocket: ServerSocket? = null
    private var controlServerSocket: ServerSocket? = null
    private var discoverySocket: DatagramSocket? = null
    private var videoClientSocket: Socket? = null
    private var videoDataOut: DataOutputStream? = null
    private var controlSocket: Socket? = null
    private var controlWriter: BufferedWriter? = null

    // Audio
    private var senderAudioRecord: AudioRecord? = null
    private var senderAudioTrack: AudioTrack? = null
    private var senderAudioOutSocket: DatagramSocket? = null
    private var senderAudioInSocket: DatagramSocket? = null
    private var viewerAudioTrack: AudioTrack? = null
    private var viewerAudioRecord: AudioRecord? = null
    private var viewerAudioInSocket: DatagramSocket? = null
    private var viewerAudioOutSocket: DatagramSocket? = null

    // Monitoring baterai Sender
    private var batteryReceiverRegistered = false
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isSenderMode.get() && intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                if (level >= 0 && scale > 0) {
                    val pct = (level * 100) / scale
                    sendBatteryStatus(pct, charging)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        setContentView(rootContainer)

        checkAndRequestPermissions()
        showRoleSelectionScreen()
    }

    override fun onDestroy() {
        isDestroyedFlag.set(true)
        unregisterBatteryReceiverSafely()
        stopViewerMic()
        stopSenderStreaming()
        releaseVideoDecoder()
        releaseAudioTrack(viewerAudioTrack)
        viewerAudioTrack = null
        releaseAudioTrack(senderAudioTrack)
        senderAudioTrack = null
        closeSocketsSafely()
        try {
            ioExecutor.shutdownNow()
        } catch (_: Exception) {
        }
        try {
            videoEncodeExecutor.shutdownNow()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    // -------------------------------------------------------------------------
    // Permissions
    // -------------------------------------------------------------------------
    private fun checkAndRequestPermissions() {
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
            requestPermissions(missing.toTypedArray(), REQ_PERMISSIONS)
        }
    }

    // -------------------------------------------------------------------------
    // UI: Pemilihan Peran (Sender / Viewer)
    // -------------------------------------------------------------------------
    private fun showRoleSelectionScreen() {
        rootContainer.removeAllViews()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0D0F14"))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        val title = TextView(this).apply {
            text = "CCTV HD"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            gravity = Gravity.CENTER
        }
        layout.addView(title, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val subtitle = TextView(this).apply {
            text = "Pilih peran perangkat ini"
            setTextColor(Color.parseColor("#9BA3B4"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
        }
        layout.addView(subtitle, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(32) })

        val btnSender = Button(this).apply {
            text = "Kamera (Sender)"
            setTextColor(Color.WHITE)
            background = createRoundDrawable(Color.parseColor("#2563EB"), 16)
            setOnClickListener { enterSenderMode() }
        }
        layout.addView(btnSender, LinearLayout.LayoutParams(
            dp(240), dp(54)
        ).apply { bottomMargin = dp(16) })

        val btnViewer = Button(this).apply {
            text = "Pemantau (Viewer)"
            setTextColor(Color.WHITE)
            background = createRoundDrawable(Color.parseColor("#16A34A"), 16)
            setOnClickListener { enterViewerMode() }
        }
        layout.addView(btnViewer, LinearLayout.LayoutParams(
            dp(240), dp(54)
        ))

        rootContainer.addView(layout, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
    }

    // -------------------------------------------------------------------------
    // UI: Mode Viewer
    // -------------------------------------------------------------------------
    private fun enterViewerMode() {
        isSenderMode.set(false)
        buildViewerScreen()
        startViewerAudioReceiver()
        startViewerDiscoveryAndConnect()
    }

    private fun buildViewerScreen() {
        rootContainer.removeAllViews()

        textureView = TextureView(this).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    synchronized(decoderLock) {
                        decoderSurface = Surface(st)
                        if (currentCodec != CODEC_JPEG) {
                            configureVideoDecoder(currentCodec, null)
                        }
                    }
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    releaseVideoDecoder()
                    synchronized(decoderLock) {
                        decoderSurface?.release()
                        decoderSurface = null
                    }
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP) {
                    val nx = (event.x / v.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val ny = (event.y / v.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    sendControlCommand("FOCUS:$nx:$ny")
                }
                true
            }
        }
        rootContainer.addView(textureView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        ))

        jpegImageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP) {
                    val nx = (event.x / v.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val ny = (event.y / v.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    sendControlCommand("FOCUS:$nx:$ny")
                }
                true
            }
        }
        rootContainer.addView(jpegImageView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        ))

        // Bar atas kiri (Codec, VPN, Baterai Sender)
        val topLeftRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        codecButton = TextView(this).apply {
            text = currentCodec
            setTextColor(Color.parseColor("#111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = createRoundDrawable(Color.WHITE, 20)
            setOnClickListener { cycleViewerCodec() }
        }
        topLeftRow.addView(codecButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        ipButton = TextView(this).apply {
            text = "VPN"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = createRoundDrawable(Color.parseColor("#4F46E5"), 20)
            setOnClickListener { showManualIpDialog() }
        }
        topLeftRow.addView(ipButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = dp(8)
        })

        topLeftRow.addView(createBatteryBadge(), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = dp(8)
        })

        rootContainer.addView(topLeftRow, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply {
            setMargins(dp(14), dp(14), dp(14), dp(14))
        })

        // Bar atas kanan (Kapsul Mic & Flash)
        val topRightCapsule = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = createRoundDrawable(Color.parseColor("#E2E8F0"), 24)
        }

        micButton = TextView(this).apply {
            text = "🎤"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = createRoundDrawable(Color.WHITE, 20)
            setOnClickListener {
                if (isViewerMicActive.get()) {
                    stopViewerMic()
                } else {
                    startViewerMic()
                }
            }
        }
        topRightCapsule.addView(micButton, LinearLayout.LayoutParams(dp(36), dp(36)))

        flashButton = TextView(this).apply {
            text = "🔦"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = createRoundDrawable(Color.WHITE, 20)
            setOnClickListener {
                val next = !isFlashOn.get()
                isFlashOn.set(next)
                flashButton.background = createRoundDrawable(
                    if (next) Color.parseColor("#FDE047") else Color.WHITE, 20
                )
                sendControlCommand(if (next) "FLASH_ON" else "FLASH_OFF")
            }
        }
        topRightCapsule.addView(flashButton, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
            leftMargin = dp(4)
        })

        rootContainer.addView(topRightCapsule, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            setMargins(dp(14), dp(14), dp(14), dp(14))
        })

        // Status koneksi bawah
        statusText = TextView(this).apply {
            text = "Mencari Sender..."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = createRoundDrawable(Color.parseColor("#88000000"), 14)
        }
        rootContainer.addView(statusText, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = dp(18)
        })
    }

    private fun createBatteryBadge(): TextView {
        batteryBadge = TextView(this).apply {
            text = "🔋 --%"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = createRoundDrawable(Color.parseColor("#374151"), 20)
        }
        return batteryBadge
    }

    private fun handleBatteryMessage(line: String): Boolean {
        if (!line.startsWith("BAT:")) return false
        val parts = line.split(":")
        if (parts.size < 3) return true
        val pct = parts[1].toIntOrNull() ?: return true
        val charging = parts[2] == "1"
        mainHandler.post {
            if (!::batteryBadge.isInitialized) return@post
            val icon = if (charging) "⚡" else "🔋"
            batteryBadge.text = "$icon $pct%"
            val bgColor = when {
                pct <= 15 -> Color.parseColor("#DC2626")
                pct <= 30 -> Color.parseColor("#D97706")
                charging -> Color.parseColor("#16A34A")
                else -> Color.parseColor("#374151")
            }
            batteryBadge.background = createRoundDrawable(bgColor, 20)
        }
        return true
    }

    private fun cycleViewerCodec() {
        val next = when (currentCodec) {
            CODEC_H264 -> CODEC_H265
            CODEC_H265 -> CODEC_JPEG
            else -> CODEC_H264
        }
        currentCodec = next
        codecButton.text = next
        codecButton.background = createRoundDrawable(
            when (next) {
                CODEC_H265 -> Color.parseColor("#F59E0B")
                CODEC_JPEG -> Color.parseColor("#38BDF8")
                else -> Color.WHITE
            }, 20
        )

        // Reset decoder segera agar frame codec lama tidak nyangkut
        releaseVideoDecoder()
        if (next == CODEC_JPEG) {
            textureView.visibility = View.GONE
            jpegImageView.visibility = View.VISIBLE
            sendControlCommand("CODEC_JPEG")
        } else {
            jpegImageView.visibility = View.GONE
            textureView.visibility = View.VISIBLE
            sendControlCommand(if (next == CODEC_H265) "CODEC_H265" else "CODEC_H264")
        }
    }

    private fun showManualIpDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "Contoh: 100.x.y.z (Tailscale)"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString(KEY_LAST_VPN_IP, ""))
        }
        AlertDialog.Builder(this)
            .setTitle("Konek IP Sender / Tailscale")
            .setView(input)
            .setPositiveButton("Konek") { _, _ ->
                val ipStr = input.text.toString().trim()
                if (ipStr.isNotEmpty()) {
                    prefs.edit().putString(KEY_LAST_VPN_IP, ipStr).apply()
                    ioExecutor.execute {
                        try {
                            val addr = InetAddress.getByName(ipStr)
                            remoteSenderAddress = addr
                            connectViewerToSender(addr)
                        } catch (e: Exception) {
                            updateStatus("IP tidak valid: ${e.message}")
                        }
                    }
                }
            }
            .setNegativeButton("Cari Otomatis") { _, _ ->
                startViewerDiscoveryAndConnect()
            }
            .setNeutralButton("Batal", null)
            .show()
    }

    // -------------------------------------------------------------------------
    // UI: Mode Sender
    // -------------------------------------------------------------------------
    private fun enterSenderMode() {
        isSenderMode.set(true)
        buildSenderScreen()
        registerBatteryReceiver()
        startSenderAudioReceiver()
        startSenderServers()
        startSenderStreaming()
    }

    private fun buildSenderScreen() {
        rootContainer.removeAllViews()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0A0A0A"))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        statusText = TextView(this).apply {
            text = "Sender siap..."
            setTextColor(Color.parseColor("#D1D5DB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }
        layout.addView(statusText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(24) })

        senderToggleBtn = Button(this).apply {
            text = "Hentikan"
            setTextColor(Color.WHITE)
            background = createRoundDrawable(Color.parseColor("#DC2626"), 16)
            setOnClickListener { toggleSenderStreaming() }
        }
        layout.addView(senderToggleBtn, LinearLayout.LayoutParams(dp(200), dp(52)))

        rootContainer.addView(layout, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
    }

    private fun registerBatteryReceiver() {
        if (batteryReceiverRegistered) return
        try {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterBatteryReceiverSafely() {
        if (!batteryReceiverRegistered) return
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {
        }
        batteryReceiverRegistered = false
    }

    private fun sendBatteryStatus(percent: Int? = null, charging: Boolean? = null) {
        var pct = percent ?: -1
        var isChg = charging ?: false
        if (pct < 0) {
            try {
                val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val statusIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                isChg = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            } catch (_: Exception) {
            }
        }
        if (pct in 0..100) {
            val flag = if (isChg) "1" else "0"
            sendControlCommand("BAT:$pct:$flag")
        }
    }

    // -------------------------------------------------------------------------
    // Sender: Server TCP & Discovery
    // -------------------------------------------------------------------------
    private fun startSenderServers() {
        // Discovery UDP listener
        ioExecutor.execute {
            try {
                discoverySocket = DatagramSocket(DISCOVERY_PORT).apply {
                    broadcast = true
                }
                val buf = ByteArray(256)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    discoverySocket?.receive(packet)
                    val msg = String(packet.data, 0, packet.length)
                    if (msg.startsWith(DISCOVERY_MAGIC)) {
                        val reply = DISCOVERY_REPLY.toByteArray()
                        val resp = DatagramPacket(reply, reply.size, packet.address, packet.port)
                        discoverySocket?.send(resp)
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Video TCP Server
        ioExecutor.execute {
            try {
                videoServerSocket = ServerSocket(VIDEO_PORT).apply {
                    reuseAddress = true
                }
                while (!isDestroyedFlag.get()) {
                    val client = videoServerSocket?.accept() ?: break
                    client.tcpNoDelay = true
                    synchronized(videoOutLock) {
                        try {
                            videoClientSocket?.close()
                        } catch (_: Exception) {
                        }
                        videoClientSocket = client
                        videoDataOut = DataOutputStream(BufferedOutputStream(client.getOutputStream(), 65536))
                        remoteViewerAddress = client.inetAddress
                        // Kirim config SPS/PPS / VPS langsung agar Viewer cepat menampilkan gambar
                        val cfg = encoderConfigBytes
                        if (cfg != null && currentCodec != CODEC_JPEG) {
                            val type = if (currentCodec == CODEC_H265) PACKET_H265_CONFIG else PACKET_H264_CONFIG
                            sendVideoPacketLocked(type, cfg)
                        }
                    }
                    updateStatus("Viewer terhubung: ${client.inetAddress.hostAddress}")
                }
            } catch (_: Exception) {
            }
        }

        // Control TCP Server
        ioExecutor.execute {
            try {
                controlServerSocket = ServerSocket(CONTROL_PORT).apply {
                    reuseAddress = true
                }
                while (!isDestroyedFlag.get()) {
                    val client = controlServerSocket?.accept() ?: break
                    client.tcpNoDelay = true
                    handleControlClient(client)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handleControlClient(socket: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            synchronized(controlWriteLock) {
                try {
                    controlSocket?.close()
                } catch (_: Exception) {
                }
                controlSocket = socket
                controlWriter = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
            }
            sendBatteryStatus()
            while (!isDestroyedFlag.get() && !socket.isClosed) {
                val cmd = reader.readLine() ?: break
                when {
                    cmd == "FLASH_ON" -> setSenderFlash(true)
                    cmd == "FLASH_OFF" -> setSenderFlash(false)
                    cmd == "CODEC_H264" -> switchSenderCodec(CODEC_H264)
                    cmd == "CODEC_H265" -> switchSenderCodec(CODEC_H265)
                    cmd == "CODEC_JPEG" -> switchSenderCodec(CODEC_JPEG)
                    cmd.startsWith("FOCUS:") -> {
                        val parts = cmd.split(":")
                        if (parts.size >= 3) {
                            val nx = parts[1].toFloatOrNull() ?: 0.5f
                            val ny = parts[2].toFloatOrNull() ?: 0.5f
                            triggerSenderFocus(nx, ny)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun sendControlCommand(cmd: String) {
        ioExecutor.execute {
            synchronized(controlWriteLock) {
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
    }

    private fun switchSenderCodec(codec: String) {
        if (currentCodec == codec) return
        currentCodec = codec
        encoderConfigBytes = null
        releaseVideoEncoder()
        if (codec != CODEC_JPEG && isSenderStreaming.get()) {
            try {
                setupVideoEncoder(codec, previewWidth, previewHeight)
            } catch (_: Exception) {
                currentCodec = CODEC_H264
                try {
                    setupVideoEncoder(CODEC_H264, previewWidth, previewHeight)
                } catch (_: Exception) {
                }
            }
        }
        updateStatus("Streaming ($currentCodec)")
    }

    @Suppress("DEPRECATION")
    private fun setSenderFlash(on: Boolean) {
        try {
            val cam = legacyCamera ?: return
            val params = cam.parameters
            params.flashMode = if (on) Camera.Parameters.FLASH_MODE_TORCH else Camera.Parameters.FLASH_MODE_OFF
            cam.parameters = params
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun triggerSenderFocus(nx: Float, ny: Float) {
        try {
            val cam = legacyCamera ?: return
            val params = cam.parameters
            if (params.maxNumFocusAreas > 0) {
                val x = (nx * 2000f - 1000f).toInt().coerceIn(-1000, 1000)
                val y = (ny * 2000f - 1000f).toInt().coerceIn(-1000, 1000)
                val rect = Rect(
                    (x - 150).coerceAtLeast(-1000),
                    (y - 150).coerceAtLeast(-1000),
                    (x + 150).coerceAtMost(1000),
                    (y + 150).coerceAtMost(1000)
                )
                params.focusAreas = listOf(Camera.Area(rect, 1000))
                params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
                cam.parameters = params
            }
            cam.autoFocus { _, _ -> }
        } catch (_: Exception) {
        }
    }

    // -------------------------------------------------------------------------
    // Sender: Kamera, Encoder MediaCodec (Anti-OOM + Aman saat Stop)
    // -------------------------------------------------------------------------
    private fun toggleSenderStreaming() {
        if (isSenderStreaming.get()) {
            stopSenderStreaming()
            senderToggleBtn.text = "Mulai"
            senderToggleBtn.background = createRoundDrawable(Color.parseColor("#16A34A"), 16)
            updateStatus("Streaming dihentikan")
        } else {
            startSenderStreaming()
            senderToggleBtn.text = "Hentikan"
            senderToggleBtn.background = createRoundDrawable(Color.parseColor("#DC2626"), 16)
        }
    }

    private fun startSenderStreaming() {
        if (isSenderStreaming.getAndSet(true)) return
        startKeepAliveService()
        startSenderAudioStream()
        updateStatus("Membuka kamera...")
        mainHandler.post {
            if (isSenderStreaming.get()) {
                openAndStartCamera()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun openAndStartCamera() {
        try {
            val cam = Camera.open()
            legacyCamera = cam
            val params = cam.parameters
            val bestSize = params.supportedPreviewSizes
                .minByOrNull { kotlin.math.abs(it.width - VIDEO_WIDTH) + kotlin.math.abs(it.height - VIDEO_HEIGHT) }
            if (bestSize != null) {
                previewWidth = bestSize.width
                previewHeight = bestSize.height
            }
            params.setPreviewSize(previewWidth, previewHeight)
            params.previewFormat = ImageFormat.NV21
            if (params.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO) == true) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO
            }
            cam.parameters = params

            if (currentCodec != CODEC_JPEG) {
                setupVideoEncoder(currentCodec, previewWidth, previewHeight)
            }

            dummySurfaceTexture = SurfaceTexture(10)
            cam.setPreviewTexture(dummySurfaceTexture)

            val expectedSize = previewWidth * previewHeight * 3 / 2
            val callbackBuffer = ByteArray(expectedSize)
            cam.addCallbackBuffer(callbackBuffer)
            cam.setPreviewCallbackWithBuffer { data, camera ->
                if (!isSenderStreaming.get() || data == null) return@setPreviewCallbackWithBuffer
                // Anti-OOM: skip frame jika frame sebelumnya masih diproses
                if (isEncodingFrame.compareAndSet(false, true)) {
                    var reusable = nv21Buffer
                    if (reusable == null || reusable.size != data.size) {
                        reusable = ByteArray(data.size)
                        nv21Buffer = reusable
                    }
                    System.arraycopy(data, 0, reusable, 0, data.size)
                    val frameRef = reusable
                    val w = previewWidth
                    val h = previewHeight
                    val codecSnapshot = currentCodec
                    videoEncodeExecutor.execute {
                        try {
                            if (isSenderStreaming.get()) {
                                if (codecSnapshot == CODEC_JPEG) {
                                    val yuv = YuvImage(frameRef, ImageFormat.NV21, w, h, null)
                                    val baos = ByteArrayOutputStream()
                                    yuv.compressToJpeg(Rect(0, 0, w, h), JPEG_QUALITY, baos)
                                    sendVideoPacket(PACKET_JPEG_FRAME, baos.toByteArray())
                                } else {
                                    encodeAndSendFrame(frameRef, w, h, codecSnapshot)
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            isEncodingFrame.set(false)
                        }
                    }
                }
                try {
                    camera.addCallbackBuffer(data)
                } catch (_: Exception) {
                }
            }
            cam.startPreview()
            updateStatus("Streaming ($currentCodec ${previewWidth}x${previewHeight})")
        } catch (e: Exception) {
            updateStatus("Gagal kamera: ${e.message}")
            stopSenderStreaming()
        }
    }

    private fun setupVideoEncoder(codecName: String, width: Int, height: Int) {
        synchronized(encoderLock) {
            releaseVideoEncoderLocked()
            val mime = if (codecName == CODEC_H265) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
            val format = MediaFormat.createVideoFormat(mime, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
                setInteger(MediaFormat.KEY_BIT_RATE, TARGET_BITRATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL)
            }
            val encoder = MediaCodec.createEncoderByType(mime)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            videoEncoder = encoder
        }
    }

    private fun encodeAndSendFrame(nv21: ByteArray, width: Int, height: Int, codecName: String) {
        val nv12 = nv21ToNv12(nv21, width, height)
        synchronized(encoderLock) {
            val encoder = videoEncoder ?: return
            try {
                val inputIndex = encoder.dequeueInputBuffer(10_000)
                if (inputIndex >= 0) {
                    val inputBuffer = encoder.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        inputBuffer.clear()
                        inputBuffer.put(nv12, 0, minOf(nv12.size, inputBuffer.remaining()))
                        encoder.queueInputBuffer(
                            inputIndex, 0, minOf(nv12.size, nv12.size),
                            System.nanoTime() / 1000L, 0
                        )
                    }
                }

                val bufferInfo = MediaCodec.BufferInfo()
                while (true) {
                    val outIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
                    if (outIndex < 0) break
                    val outBuffer = encoder.getOutputBuffer(outIndex)
                    if (outBuffer != null && bufferInfo.size > 0) {
                        outBuffer.position(bufferInfo.offset)
                        outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        val outBytes = ByteArray(bufferInfo.size)
                        outBuffer.get(outBytes)

                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (isConfig) {
                            encoderConfigBytes = outBytes
                            val type = if (codecName == CODEC_H265) PACKET_H265_CONFIG else PACKET_H264_CONFIG
                            sendVideoPacket(type, outBytes)
                        } else {
                            val type = if (codecName == CODEC_H265) PACKET_H265_FRAME else PACKET_H264_FRAME
                            sendVideoPacket(type, outBytes)
                        }
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun nv21ToNv12(nv21: ByteArray, width: Int, height: Int): ByteArray {
        val frameSize = width * height
        var out = nv12Buffer
        if (out == null || out.size != nv21.size) {
            out = ByteArray(nv21.size)
            nv12Buffer = out
        }
        System.arraycopy(nv21, 0, out, 0, frameSize)
        var i = frameSize
        while (i < nv21.size - 1) {
            out[i] = nv21[i + 1]
            out[i + 1] = nv21[i]
            i += 2
        }
        return out
    }

    private fun sendVideoPacket(type: Byte, data: ByteArray) {
        synchronized(videoOutLock) {
            sendVideoPacketLocked(type, data)
        }
    }

    private fun sendVideoPacketLocked(type: Byte, data: ByteArray) {
        val out = videoDataOut ?: return
        try {
            out.writeByte(type.toInt())
            out.writeInt(data.size)
            out.write(data)
            out.flush()
        } catch (_: Exception) {
            try {
                videoClientSocket?.close()
            } catch (_: Exception) {
            }
            videoClientSocket = null
            videoDataOut = null
        }
    }

    private fun releaseVideoEncoder() {
        synchronized(encoderLock) {
            releaseVideoEncoderLocked()
        }
    }

    private fun releaseVideoEncoderLocked() {
        try {
            videoEncoder?.stop()
        } catch (_: Exception) {
        }
        try {
            videoEncoder?.release()
        } catch (_: Exception) {
        }
        videoEncoder = null
    }

    @Suppress("DEPRECATION")
    private fun stopSenderStreaming() {
        isSenderStreaming.set(false)
        stopSenderAudioStream()
        stopKeepAliveService()
        // Stop kamera lebih dulu sebelum encoder dilepas agar tidak force close
        try {
            legacyCamera?.setPreviewCallbackWithBuffer(null)
            legacyCamera?.stopPreview()
            legacyCamera?.release()
        } catch (_: Exception) {
        }
        legacyCamera = null
        try {
            dummySurfaceTexture?.release()
        } catch (_: Exception) {
        }
        dummySurfaceTexture = null
        releaseVideoEncoder()
        isEncodingFrame.set(false)
    }

    // -------------------------------------------------------------------------
    // Viewer: Discovery, Koneksi & Decoder MediaCodec
    // -------------------------------------------------------------------------
    private fun startViewerDiscoveryAndConnect() {
        updateStatus("Mencari Sender di LAN...")
        ioExecutor.execute {
            try {
                val sock = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 2500
                }
                val req = DISCOVERY_MAGIC.toByteArray()
                val packet = DatagramPacket(req, req.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT)
                sock.send(packet)

                val buf = ByteArray(256)
                val resp = DatagramPacket(buf, buf.size)
                sock.receive(resp)
                val msg = String(resp.data, 0, resp.length)
                sock.close()
                if (msg.startsWith(DISCOVERY_REPLY)) {
                    remoteSenderAddress = resp.address
                    connectViewerToSender(resp.address)
                    return@execute
                }
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) {
            }

            // Fallback ke IP VPN terakhir jika ada
            val lastIp = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_LAST_VPN_IP, null)
            if (!lastIp.isNullOrBlank()) {
                try {
                    val addr = InetAddress.getByName(lastIp)
                    remoteSenderAddress = addr
                    connectViewerToSender(addr)
                    return@execute
                } catch (_: Exception) {
                }
            }
            updateStatus("Sender belum ditemukan. Tap VPN untuk IP manual.")
        }
    }

    private fun connectViewerToSender(address: InetAddress) {
        connectViewerControl(address)
        connectViewerVideo(address)
    }

    private fun connectViewerControl(address: InetAddress) {
        ioExecutor.execute {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(address, CONTROL_PORT), 5000)
                socket.tcpNoDelay = true
                synchronized(controlWriteLock) {
                    try {
                        controlSocket?.close()
                    } catch (_: Exception) {
                    }
                    controlSocket = socket
                    controlWriter = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
                }
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                while (!isDestroyedFlag.get() && !socket.isClosed) {
                    val line = reader.readLine() ?: break
                    if (handleBatteryMessage(line)) continue
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun connectViewerVideo(address: InetAddress) {
        ioExecutor.execute {
            try {
                updateStatus("Menghubungkan ke ${address.hostAddress}...")
                val socket = Socket()
                socket.connect(InetSocketAddress(address, VIDEO_PORT), 5000)
                socket.tcpNoDelay = true
                socket.receiveBufferSize = 131072
                synchronized(videoOutLock) {
                    try {
                        videoClientSocket?.close()
                    } catch (_: Exception) {
                    }
                    videoClientSocket = socket
                }
                updateStatus("Terhubung: ${address.hostAddress}")

                val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 65536))
                while (!isDestroyedFlag.get() && !socket.isClosed) {
                    val type = input.readByte()
                    val length = input.readInt()
                    if (length <= 0 || length > 8_000_000) continue
                    val data = ByteArray(length)
                    input.readFully(data)

                    when (type) {
                        PACKET_JPEG_FRAME -> renderJpegSafely(data)
                        PACKET_H264_CONFIG -> configureVideoDecoder(CODEC_H264, data)
                        PACKET_H265_CONFIG -> configureVideoDecoder(CODEC_H265, data)
                        PACKET_H264_FRAME -> {
                            synchronized(decoderLock) {
                                if (videoDecoder == null || decoderCodecName != CODEC_H264) {
                                    configureVideoDecoder(CODEC_H264, null)
                                }
                            }
                            decodeVideoFrame(data)
                        }
                        PACKET_H265_FRAME -> {
                            synchronized(decoderLock) {
                                if (videoDecoder == null || decoderCodecName != CODEC_H265) {
                                    configureVideoDecoder(CODEC_H265, null)
                                }
                            }
                            decodeVideoFrame(data)
                        }
                    }
                }
            } catch (e: Exception) {
                updateStatus("Terputus: ${e.message}")
            }
        }
    }

    private fun renderJpegSafely(data: ByteArray) {
        if (!isJpegRendering.compareAndSet(false, true)) return
        try {
            val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size)
            if (bitmap != null) {
                mainHandler.post {
                    try {
                        jpegImageView.setImageBitmap(bitmap)
                    } catch (_: Exception) {
                    } finally {
                        isJpegRendering.set(false)
                    }
                }
            } else {
                isJpegRendering.set(false)
            }
        } catch (_: OutOfMemoryError) {
            isJpegRendering.set(false)
        } catch (_: Exception) {
            isJpegRendering.set(false)
        }
    }

    private fun configureVideoDecoder(codecName: String, csd: ByteArray?) {
        synchronized(decoderLock) {
            val surface = decoderSurface ?: return
            try {
                releaseVideoDecoderLocked()
                val mime = if (codecName == CODEC_H265) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
                val format = MediaFormat.createVideoFormat(mime, VIDEO_WIDTH, VIDEO_HEIGHT)
                if (csd != null && csd.isNotEmpty()) {
                    format.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(csd))
                }
                val decoder = MediaCodec.createDecoderByType(mime)
                decoder.configure(format, surface, null, 0)
                decoder.start()
                videoDecoder = decoder
                decoderCodecName = codecName
            } catch (_: Exception) {
            }
        }
    }

    private fun decodeVideoFrame(data: ByteArray) {
        synchronized(decoderLock) {
            val decoder = videoDecoder ?: return
            try {
                val inputIndex = decoder.dequeueInputBuffer(15_000)
                if (inputIndex >= 0) {
                    val inputBuffer = decoder.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        inputBuffer.clear()
                        inputBuffer.put(data, 0, minOf(data.size, inputBuffer.remaining()))
                        decoder.queueInputBuffer(
                            inputIndex, 0, minOf(data.size, data.size),
                            System.nanoTime() / 1000L, 0
                        )
                    }
                }

                val info = MediaCodec.BufferInfo()
                while (true) {
                    val outIndex = decoder.dequeueOutputBuffer(info, 0)
                    if (outIndex < 0) break
                    decoder.releaseOutputBuffer(outIndex, true)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseVideoDecoder() {
        synchronized(decoderLock) {
            releaseVideoDecoderLocked()
        }
    }

    private fun releaseVideoDecoderLocked() {
        try {
            videoDecoder?.stop()
        } catch (_: Exception) {
        }
        try {
            videoDecoder?.release()
        } catch (_: Exception) {
        }
        videoDecoder = null
        decoderCodecName = null
    }

    // -------------------------------------------------------------------------
    // Audio (16 kHz, 640 byte/paket, buffer stabil)
    // -------------------------------------------------------------------------
    private fun startSenderAudioStream() {
        ioExecutor.execute {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf * 2, 8192)
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    rec.release()
                    return@execute
                }
                senderAudioRecord = rec
                val sock = DatagramSocket().apply { sendBufferSize = 65536 }
                senderAudioOutSocket = sock
                rec.startRecording()

                val pcm = ByteArray(AUDIO_PACKET_BYTES)
                while (isSenderStreaming.get() && !isDestroyedFlag.get()) {
                    val read = rec.read(pcm, 0, pcm.size)
                    val target = remoteViewerAddress
                    if (read > 0 && target != null) {
                        val packet = DatagramPacket(pcm, read, target, AUDIO_SENDER_TO_VIEWER_PORT)
                        try {
                            sock.send(packet)
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun stopSenderAudioStream() {
        try {
            senderAudioRecord?.stop()
            senderAudioRecord?.release()
        } catch (_: Exception) {
        }
        senderAudioRecord = null
        try {
            senderAudioOutSocket?.close()
        } catch (_: Exception) {
        }
        senderAudioOutSocket = null
    }

    private fun startSenderAudioReceiver() {
        ioExecutor.execute {
            try {
                val track = createAudioTrack() ?: return@execute
                senderAudioTrack = track
                track.play()
                val sock = DatagramSocket(AUDIO_VIEWER_TO_SENDER_PORT).apply { receiveBufferSize = 65536 }
                senderAudioInSocket = sock
                val buf = ByteArray(2048)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    sock.receive(packet)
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
                val track = createAudioTrack() ?: return@execute
                viewerAudioTrack = track
                track.play()
                val sock = DatagramSocket(AUDIO_SENDER_TO_VIEWER_PORT).apply { receiveBufferSize = 65536 }
                viewerAudioInSocket = sock
                val buf = ByteArray(2048)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    sock.receive(packet)
                    if (packet.length > 0) {
                        track.write(packet.data, 0, packet.length)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startViewerMic() {
        if (isViewerMicActive.getAndSet(true)) return
        mainHandler.post {
            micButton.background = createRoundDrawable(Color.parseColor("#86EFAC"), 20)
        }
        ioExecutor.execute {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf * 2, 8192)
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    rec.release()
                    isViewerMicActive.set(false)
                    return@execute
                }
                viewerAudioRecord = rec
                val sock = DatagramSocket().apply { sendBufferSize = 65536 }
                viewerAudioOutSocket = sock
                rec.startRecording()

                val pcm = ByteArray(AUDIO_PACKET_BYTES)
                while (isViewerMicActive.get() && !isDestroyedFlag.get()) {
                    val read = rec.read(pcm, 0, pcm.size)
                    val target = remoteSenderAddress
                    if (read > 0 && target != null) {
                        val packet = DatagramPacket(pcm, read, target, AUDIO_VIEWER_TO_SENDER_PORT)
                        try {
                            sock.send(packet)
                        } catch (_: Exception) {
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
        if (::micButton.isInitialized) {
            mainHandler.post {
                micButton.background = createRoundDrawable(Color.WHITE, 20)
            }
        }
        try {
            viewerAudioRecord?.stop()
            viewerAudioRecord?.release()
        } catch (_: Exception) {
        }
        viewerAudioRecord = null
        try {
            viewerAudioOutSocket?.close()
        } catch (_: Exception) {
        }
        viewerAudioOutSocket = null
    }

    private fun createAudioTrack(): AudioTrack? {
        return try {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val bufSize = maxOf(minBuf * 2, 8192)
            val track = AudioTrack(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
                bufSize,
                AudioTrack.MODE_STREAM,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )
            if (track.state == AudioTrack.STATE_INITIALIZED) track else {
                track.release()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun releaseAudioTrack(track: AudioTrack?) {
        try {
            track?.stop()
            track?.release()
        } catch (_: Exception) {
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------
    private fun closeSocketsSafely() {
        listOf(
            videoServerSocket, controlServerSocket, videoClientSocket, controlSocket,
            discoverySocket, senderAudioInSocket, senderAudioOutSocket, viewerAudioInSocket, viewerAudioOutSocket
        ).forEach {
            try {
                it?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun updateStatus(text: String) {
        mainHandler.post {
            if (::statusText.isInitialized) {
                statusText.text = text
            }
        }
    }

    private fun createRoundDrawable(color: Int, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    // -------------------------------------------------------------------------
    // Foreground Service anti-kill untuk Sender
    // -------------------------------------------------------------------------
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

    class CctvService : Service() {
        private var wakeLock: PowerManager.WakeLock? = null

        override fun onCreate() {
            super.onCreate()
            val channelId = "cctv_hd_channel"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "CCTV HD Service",
                    NotificationManager.IMPORTANCE_LOW
                )
                val nm = getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(channel)
            }

            val launchIntent = Intent(this, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                this, 0, launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }.setContentTitle("CCTV HD Aktif")
                .setContentText("Kamera & audio berjalan di latar belakang")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentIntent(pi)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    1,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(1, notification)
            }

            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cctv:hd_wakelock").apply {
                acquire(12 * 60 * 60 * 1000L)
            }
        }

        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
            return START_STICKY
        }

        override fun onDestroy() {
            try {
                wakeLock?.release()
            } catch (_: Exception) {
            }
            super.onDestroy()
        }

        override fun onBind(intent: Intent?): IBinder? = null
    }
}