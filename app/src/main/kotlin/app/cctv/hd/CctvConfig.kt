package app.cctv.hd

import android.media.MediaFormat

/**
 * Menyimpan seluruh konstanta jaringan, audio, bitrate dinamis, codec, serta enum aplikasi.
 */
object CctvConfig {
    const val REQUEST_PERMISSIONS = 1001
    const val PREFS_NAME = "cctv_prefs"
    const val KEY_MANUAL_IP = "manual_sender_ip"

    // Port jaringan lokal / Tailscale
    const val DISCOVERY_PORT = 45454
    const val CONTROL_PORT = 45455
    const val VIEWER_AUDIO_PORT = 45456
    const val VIDEO_PORT = 45457
    const val SENDER_AUDIO_PORT = 45458
    const val DISCOVERY_MSG = "CCTV_SENDER_HERE"

    // Audio 16kHz PCM 16-bit mono (20ms frame = 640 byte)
    const val SAMPLE_RATE = 16000
    const val AUDIO_CHUNK_BYTES = 640

    // MIME codec video
    const val VIDEO_MIME_AVC = MediaFormat.MIMETYPE_VIDEO_AVC
    const val VIDEO_MIME_HEVC = MediaFormat.MIMETYPE_VIDEO_HEVC

    // Tipe paket framing video TCP
    const val PACKET_CONFIG_AVC = 0
    const val PACKET_VIDEO_FRAME = 1
    const val PACKET_CONFIG_HEVC = 2
    const val PACKET_JPEG_FRAME = 3

    // Rentang bitrate dinamis (adaptif terhadap latensi kirim TCP)
    const val MIN_BITRATE = 400_000        // 400 kbps (jaringan lambat)
    const val INITIAL_BITRATE = 1_500_000  // 1.5 Mbps (awal)
    const val MAX_BITRATE = 8_000_000      // 8.0 Mbps (maksimal, jaringan lancar)
    const val BITRATE_STEP_UP = 500_000
    const val BITRATE_STEP_DOWN = 600_000
    const val BITRATE_ADJUST_INTERVAL_MS = 1500L

    // Parameter encoding video & gambar
    const val TARGET_FPS = 30
    const val I_FRAME_INTERVAL = 1
    const val JPEG_QUALITY = 80
    const val MAX_VIDEO_PACKET_BYTES = 6_000_000
}

enum class ScreenMode {
    SCREEN_VIEWER,
    SCREEN_SENDER
}

enum class VideoCodecMode {
    AVC,
    HEVC,
    JPEG
}