package app.cctv.hd

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Mengelola perekaman & pemutaran audio PCM 16kHz dua arah lewat UDP,
 * termasuk AcousticEchoCanceler dan NoiseSuppressor pada mikrofon Viewer.
 */
class CctvAudioManager(
    private val mainHandler: Handler,
    private val ioExecutor: ExecutorService,
    private val isDestroyedFlag: AtomicBoolean,
    private val getSenderAddress: () -> InetAddress?,
    private val getViewerAddress: () -> InetAddress?,
    private val hasRecordAudioPermission: () -> Boolean,
    private val onRequestPermission: () -> Unit,
    private val onViewerMicStateChanged: (Boolean) -> Unit
) {
    private val isViewerMicActive = AtomicBoolean(false)
    private val isSenderAudioStreaming = AtomicBoolean(false)

    @Volatile private var senderAudioReceiveSocket: DatagramSocket? = null
    @Volatile private var viewerAudioReceiveSocket: DatagramSocket? = null
    @Volatile private var senderAudioTrack: AudioTrack? = null
    @Volatile private var viewerAudioTrack: AudioTrack? = null
    @Volatile private var viewerAudioRecord: AudioRecord? = null
    @Volatile private var senderAudioRecord: AudioRecord? = null
    @Volatile private var viewerEchoCanceler: AcousticEchoCanceler? = null
    @Volatile private var viewerNoiseSuppressor: NoiseSuppressor? = null

    fun startSenderAudioReceiver() {
        ioExecutor.execute {
            try {
                val track = createPcmAudioTrack()
                senderAudioTrack = track
                track.play()
                val socket = DatagramSocket(CctvConfig.VIEWER_AUDIO_PORT).apply {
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

    fun startViewerAudioReceiver() {
        ioExecutor.execute {
            try {
                val track = createPcmAudioTrack()
                viewerAudioTrack = track
                track.play()
                val socket = DatagramSocket(CctvConfig.SENDER_AUDIO_PORT).apply {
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
    fun startSenderAudioStream() {
        if (!hasRecordAudioPermission()) return
        if (isSenderAudioStreaming.getAndSet(true)) return

        ioExecutor.execute {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    CctvConfig.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val record = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    CctvConfig.SAMPLE_RATE,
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
                    val buf = ByteArray(CctvConfig.AUDIO_CHUNK_BYTES)
                    while (!isDestroyedFlag.get() && isSenderAudioStreaming.get()) {
                        val read = record.read(buf, 0, buf.size)
                        val addr = getViewerAddress()
                        if (read > 0 && addr != null) {
                            try {
                                socket.send(
                                    DatagramPacket(buf, read, addr, CctvConfig.SENDER_AUDIO_PORT)
                                )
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

    fun stopSenderAudioStream() {
        isSenderAudioStreaming.set(false)
        try {
            senderAudioRecord?.stop()
            senderAudioRecord?.release()
        } catch (_: Exception) {
        }
        senderAudioRecord = null
    }

    fun toggleViewerMic() {
        if (isViewerMicActive.get()) {
            stopViewerMic()
        } else {
            startViewerMic()
        }
    }

    @SuppressLint("MissingPermission")
    fun startViewerMic() {
        if (!hasRecordAudioPermission()) {
            onRequestPermission()
            return
        }
        if (isViewerMicActive.getAndSet(true)) return

        onViewerMicStateChanged(true)
        ioExecutor.execute {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    CctvConfig.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val record = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    CctvConfig.SAMPLE_RATE,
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
                    val buf = ByteArray(CctvConfig.AUDIO_CHUNK_BYTES)
                    while (!isDestroyedFlag.get() && isViewerMicActive.get()) {
                        val read = record.read(buf, 0, buf.size)
                        val addr = getSenderAddress()
                        if (read > 0 && addr != null) {
                            try {
                                socket.send(
                                    DatagramPacket(buf, read, addr, CctvConfig.VIEWER_AUDIO_PORT)
                                )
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

    fun stopViewerMic() {
        isViewerMicActive.set(false)
        if (!isDestroyedFlag.get()) {
            mainHandler.post { onViewerMicStateChanged(false) }
        }
        try {
            viewerAudioRecord?.stop()
            viewerAudioRecord?.release()
        } catch (_: Exception) {
        }
        viewerAudioRecord = null
        releaseViewerAudioFx()
    }

    fun release() {
        stopSenderAudioStream()
        stopViewerMic()
        releaseAudioTrack(senderAudioTrack)
        senderAudioTrack = null
        releaseAudioTrack(viewerAudioTrack)
        viewerAudioTrack = null
        try {
            senderAudioReceiveSocket?.close()
        } catch (_: Exception) {
        }
        senderAudioReceiveSocket = null
        try {
            viewerAudioReceiveSocket?.close()
        } catch (_: Exception) {
        }
        viewerAudioReceiveSocket = null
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

    private fun createPcmAudioTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            CctvConfig.SAMPLE_RATE,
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
                .setSampleRate(CctvConfig.SAMPLE_RATE)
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
}