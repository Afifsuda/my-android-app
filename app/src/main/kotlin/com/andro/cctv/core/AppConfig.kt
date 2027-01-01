package com.andro.cctv.core

import android.content.Context

enum class CctvRole(val label: String) {
    MONITOR("Pemantau"),
    CAMERA("Kamera")
}

enum class QualityPreset(
    val key: String,
    val label: String,
    val width: Int,
    val height: Int,
    val jpegQuality: Int,
    val targetFps: Int
) {
    LOW("low", "Hemat 480p", 480, 360, 58, 12),
    BALANCED("balanced", "Seimbang 640p", 640, 480, 72, 18),
    HD("hd", "Jernih 720p", 1280, 720, 80, 20);

    fun next(): QualityPreset = when (this) {
        LOW -> BALANCED
        BALANCED -> HD
        HD -> LOW
    }

    companion object {
        fun fromKey(key: String?): QualityPreset =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BALANCED
    }
}

data class CctvSettings(
    val role: CctvRole = CctvRole.MONITOR,
    val roomLabel: String = "CAM 01 - RUANG DEPAN",
    val serverPort: Int = 8080,
    val targetHost: String = "",
    val targetPort: Int = 8080,
    val quality: QualityPreset = QualityPreset.BALANCED,
    val useBackCamera: Boolean = true,
    val darkMode: Boolean = true,
    val keepScreenOn: Boolean = true,
    val autoStartTx: Boolean = false
)

class AppConfig(context: Context) {
    private val prefs = context.getSharedPreferences("androcctv_prefs", Context.MODE_PRIVATE)

    fun load(): CctvSettings {
        val roleRaw = prefs.getString("role", CctvRole.MONITOR.name)
        val role = runCatching { CctvRole.valueOf(roleRaw ?: CctvRole.MONITOR.name) }
            .getOrDefault(CctvRole.MONITOR)
        return CctvSettings(
            role = role,
            roomLabel = prefs.getString("room_label", "CAM 01 - RUANG DEPAN") ?: "CAM 01 - RUANG DEPAN",
            serverPort = prefs.getInt("server_port", 8080).coerceIn(1024, 65535),
            targetHost = prefs.getString("target_host", "") ?: "",
            targetPort = prefs.getInt("target_port", 8080).coerceIn(1024, 65535),
            quality = QualityPreset.fromKey(prefs.getString("quality", QualityPreset.BALANCED.key)),
            useBackCamera = prefs.getBoolean("use_back_cam", true),
            darkMode = prefs.getBoolean("dark_mode", true),
            keepScreenOn = prefs.getBoolean("keep_screen_on", true),
            autoStartTx = prefs.getBoolean("auto_start_tx", false)
        )
    }

    fun save(settings: CctvSettings) {
        prefs.edit()
            .putString("role", settings.role.name)
            .putString("room_label", settings.roomLabel.trim().ifEmpty { "CAM 01" })
            .putInt("server_port", settings.serverPort.coerceIn(1024, 65535))
            .putString("target_host", settings.targetHost.trim())
            .putInt("target_port", settings.targetPort.coerceIn(1024, 65535))
            .putString("quality", settings.quality.key)
            .putBoolean("use_back_cam", settings.useBackCamera)
            .putBoolean("dark_mode", settings.darkMode)
            .putBoolean("keep_screen_on", settings.keepScreenOn)
            .putBoolean("auto_start_tx", settings.autoStartTx)
            .apply()
    }
}
