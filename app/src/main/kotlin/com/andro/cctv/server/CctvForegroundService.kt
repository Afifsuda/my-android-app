package com.andro.cctv.server

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.andro.cctv.MainActivity
import com.andro.cctv.core.AppConfig
import com.andro.cctv.core.CameraEngine
import com.andro.cctv.core.NetworkUtils
import com.andro.cctv.core.QualityPreset

@Immutable
data class TxRuntimeState(
    val running: Boolean = false,
    val fps: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val clients: Int = 0,
    val torchOn: Boolean = false,
    val flashAvailable: Boolean = false,
    val useBackCamera: Boolean = true,
    val quality: QualityPreset = QualityPreset.BALANCED,
    val roomLabel: String = "CAM 01 - RUANG DEPAN",
    val port: Int = 8080,
    val pttActive: Boolean = false,
    val micActive: Boolean = false,
    val addresses: List<Pair<String, String>> = emptyList(),
    val error: String? = null
)

object CctvServiceBus {
    val state = mutableStateOf(TxRuntimeState())
    @Volatile var serviceRef: CctvForegroundService? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun update(transform: (TxRuntimeState) -> TxRuntimeState) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            state.value = transform(state.value)
        } else {
            mainHandler.post { state.value = transform(state.value) }
        }
    }
}

class CctvForegroundService : Service() {
    companion object {
        private const val CHANNEL_ID = "androcctv_tx_channel"
        private const val NOTIF_ID = 1042

        const val ACTION_START = "com.andro.cctv.action.START"
        const val ACTION_STOP = "com.andro.cctv.action.STOP"
        const val ACTION_TOGGLE_TORCH = "com.andro.cctv.action.TOGGLE_TORCH"
        const val ACTION_SWITCH_CAM = "com.andro.cctv.action.SWITCH_CAM"

        const val EXTRA_PORT = "extra_port"
        const val EXTRA_ROOM = "extra_room"
        const val EXTRA_BACK_CAM = "extra_back_cam"
        const val EXTRA_QUALITY = "extra_quality"

        fun start(
            context: Context,
            port: Int,
            room: String,
            useBackCamera: Boolean,
            quality: QualityPreset
        ) {
            val intent = Intent(context, CctvForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_ROOM, room)
                putExtra(EXTRA_BACK_CAM, useBackCamera)
                putExtra(EXTRA_QUALITY, quality.key)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CctvForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    private var cameraEngine: CameraEngine? = null
    private var httpServer: CctvHttpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var appConfig: AppConfig
    private var pendingSurface: Surface? = null

    @Volatile private var currentRoom: String = "CAM 01 - RUANG DEPAN"

    override fun onCreate() {
        super.onCreate()
        appConfig = AppConfig(this)
        CctvServiceBus.serviceRef = this
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopStreaming()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_TORCH -> {
                toggleTorch()
                return START_STICKY
            }
            ACTION_SWITCH_CAM -> {
                switchCamera()
                return START_STICKY
            }
            else -> {
                val saved = appConfig.load()
                val port = intent?.getIntExtra(EXTRA_PORT, saved.serverPort) ?: saved.serverPort
                val room = intent?.getStringExtra(EXTRA_ROOM) ?: saved.roomLabel
                val backCam = intent?.getBooleanExtra(EXTRA_BACK_CAM, saved.useBackCamera) ?: saved.useBackCamera
                val quality = QualityPreset.fromKey(intent?.getStringExtra(EXTRA_QUALITY) ?: saved.quality.key)
                currentRoom = room.ifBlank { "CAM 01" }
                promoteForeground("Aktif di port $port")
                startStreaming(port, backCam, quality)
            }
        }
        return START_STICKY
    }

    private fun startStreaming(port: Int, backCam: Boolean, quality: QualityPreset) {
        stopStreamingInternal(keepStateRunning = true)

        acquireWakeLock()
        val addrs = NetworkUtils.getLocalAddresses()

        val engine = CameraEngine(this) { fps, w, h, flashAvail, err ->
            CctvServiceBus.update {
                it.copy(
                    fps = fps,
                    width = w,
                    height = h,
                    flashAvailable = flashAvail,
                    torchOn = cameraEngine?.torchEnabled ?: false,
                    useBackCamera = cameraEngine?.useBackCamera ?: backCam,
                    error = err
                )
            }
        }
        cameraEngine = engine
        pendingSurface?.let { if (it.isValid) engine.attachPreviewSurface(it) }
        engine.start(backCam, quality)

        val server = CctvHttpServer(
            port = port,
            cameraEngine = engine,
            getRoomLabel = { currentRoom },
            onStateChanged = { clients, ptt, mic ->
                CctvServiceBus.update {
                    it.copy(clients = clients, pttActive = ptt, micActive = mic)
                }
                val ip = NetworkUtils.getPrimaryIp()
                updateNotification("$currentRoom • $ip:$port ($clients pemantau)")
            },
            onRoomUpdated = { newRoom ->
                currentRoom = newRoom
                val cfg = appConfig.load()
                appConfig.save(cfg.copy(roomLabel = newRoom))
                CctvServiceBus.update { it.copy(roomLabel = newRoom) }
            },
            onQualityUpdated = { preset ->
                val cfg = appConfig.load()
                appConfig.save(cfg.copy(quality = preset))
                CctvServiceBus.update { it.copy(quality = preset) }
            }
        )
        httpServer = server
        server.start()

        val ip = addrs.firstOrNull()?.second ?: "127.0.0.1"
        updateNotification("$currentRoom • $ip:$port")

        CctvServiceBus.update {
            TxRuntimeState(
                running = true,
                useBackCamera = backCam,
                quality = quality,
                roomLabel = currentRoom,
                port = port,
                addresses = addrs,
                error = null
            )
        }
    }

    private fun stopStreaming() {
        stopStreamingInternal(keepStateRunning = false)
    }

    private fun stopStreamingInternal(keepStateRunning: Boolean) {
        httpServer?.stop()
        httpServer = null
        cameraEngine?.release()
        cameraEngine = null
        releaseWakeLock()
        if (!keepStateRunning) {
            CctvServiceBus.update {
                it.copy(
                    running = false,
                    fps = 0,
                    clients = 0,
                    torchOn = false,
                    pttActive = false,
                    micActive = false,
                    error = null
                )
            }
        }
    }

    fun attachPreview(surface: Surface?) {
        pendingSurface = surface
        cameraEngine?.attachPreviewSurface(surface)
    }

    fun toggleTorch(): Boolean {
        val ok = cameraEngine?.toggleTorch() ?: false
        CctvServiceBus.update { it.copy(torchOn = cameraEngine?.torchEnabled ?: false) }
        return ok
    }

    fun switchCamera() {
        cameraEngine?.switchCamera()
        val back = cameraEngine?.useBackCamera ?: true
        val cfg = appConfig.load()
        appConfig.save(cfg.copy(useBackCamera = back))
        CctvServiceBus.update { it.copy(useBackCamera = back, torchOn = false) }
    }

    fun setQuality(preset: QualityPreset) {
        cameraEngine?.setQuality(preset)
        val cfg = appConfig.load()
        appConfig.save(cfg.copy(quality = preset))
        CctvServiceBus.update { it.copy(quality = preset) }
    }

    fun updateRoom(room: String) {
        val clean = room.trim().ifEmpty { "CAM 01" }.take(40)
        currentRoom = clean
        val cfg = appConfig.load()
        appConfig.save(cfg.copy(roomLabel = clean))
        CctvServiceBus.update { it.copy(roomLabel = clean) }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AndroCCTV:TxLock").apply {
                setReferenceCounted(false)
                acquire(24 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "AndroCCTV Kamera",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Status server streaming kamera CCTV lokal"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val openPi = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val stopIntent = Intent(this, CctvForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags)

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("AndroCCTV Kamera Aktif")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(
                Notification.Action.Builder(null, "Hentikan", stopPi).build()
            )
            .build()
    }

    private fun promoteForeground(text: String) {
        val notif = buildNotification(text)
        val hasCam = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var fgsType = 0
        if (hasCam) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (hasMic) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && fgsType != 0) {
            runCatching { startForeground(NOTIF_ID, notif, fgsType) }
                .onFailure { startForeground(NOTIF_ID, notif) }
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(text: String) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(text))
        }
    }

    override fun onDestroy() {
        stopStreaming()
        if (CctvServiceBus.serviceRef === this) {
            CctvServiceBus.serviceRef = null
        }
        super.onDestroy()
    }
}
