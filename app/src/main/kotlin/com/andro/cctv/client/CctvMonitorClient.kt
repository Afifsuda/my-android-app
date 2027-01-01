package com.andro.cctv.client

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.provider.MediaStore
import com.andro.cctv.core.AudioEngine
import com.andro.cctv.core.QualityPreset
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class RemoteCameraStatus(
    val online: Boolean = false,
    val room: String = "",
    val torchOn: Boolean = false,
    val flashAvailable: Boolean = false,
    val lens: String = "BACK",
    val quality: QualityPreset = QualityPreset.BALANCED,
    val remoteFps: Int = 0,
    val clients: Int = 0
)

class CctvMonitorClient(
    private val onFrame: (Bitmap, rxFps: Int, kbps: Int) -> Unit,
    private val onStatus: (RemoteCameraStatus) -> Unit,
    private val onConnectionState: (connected: Boolean, statusMessage: String) -> Unit
) {
    private val streaming = AtomicBoolean(false)
    private val listeningAudio = AtomicBoolean(false)
    private val pttActive = AtomicBoolean(false)

    private val cmdPool = Executors.newSingleThreadExecutor()
    private var streamThread: Thread? = null
    private var statusThread: Thread? = null
    private var audioThread: Thread? = null
    private var pttThread: Thread? = null

    @Volatile private var activeHost: String = ""
    @Volatile private var activePort: Int = 8080
    @Volatile private var activeConn: HttpURLConnection? = null
    @Volatile private var audioConn: HttpURLConnection? = null
    @Volatile private var pttSocket: Socket? = null
    @Volatile private var lastBitmap: Bitmap? = null

    fun connect(host: String, port: Int) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            onConnectionState(false, "Masukkan IP kamera")
            return
        }
        disconnect()
        activeHost = cleanHost
        activePort = port.coerceIn(1, 65535)
        streaming.set(true)
        onConnectionState(false, "Menghubungkan...")

        streamThread = Thread({ runMjpegLoop(cleanHost, activePort) }, "CctvRxStream").apply {
            isDaemon = true
            start()
        }
        statusThread = Thread({ runStatusLoop(cleanHost, activePort) }, "CctvRxStatus").apply {
            isDaemon = true
            start()
        }
    }

    fun disconnect() {
        streaming.set(false)
        stopAudioListen()
        stopPtt()
        runCatching { activeConn?.disconnect() }
        activeConn = null
        streamThread?.interrupt()
        statusThread?.interrupt()
        streamThread = null
        statusThread = null
        onConnectionState(false, "Terputus")
    }

    fun release() {
        disconnect()
        runCatching { cmdPool.shutdownNow() }
    }

    fun sendCommand(params: Map<String, String>) {
        val host = activeHost
        val port = activePort
        if (host.isEmpty()) return
        cmdPool.execute {
            runCatching {
                val query = params.entries.joinToString("&") { (k, v) ->
                    "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                }
                val url = URL("http://$host:$port/cmd?$query")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 3500
                    requestMethod = "GET"
                }
                try {
                    if (conn.responseCode in 200..299) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        parseAndEmitStatus(body)
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    fun startAudioListen() {
        val host = activeHost
        val port = activePort
        if (host.isEmpty() || !streaming.get()) return
        if (!listeningAudio.compareAndSet(false, true)) return

        audioThread = Thread({
            var conn: HttpURLConnection? = null
            try {
                val url = URL("http://$host:$port/audio")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 0
                    requestMethod = "GET"
                }
                audioConn = conn
                if (conn.responseCode == 200) {
                    val input = BufferedInputStream(conn.inputStream, 4096)
                    AudioEngine.playStream(input, listeningAudio)
                }
            } catch (_: Exception) {
            } finally {
                listeningAudio.set(false)
                runCatching { conn?.disconnect() }
                audioConn = null
            }
        }, "CctvRxAudio").apply {
            isDaemon = true
            start()
        }
    }

    fun stopAudioListen() {
        listeningAudio.set(false)
        runCatching { audioConn?.disconnect() }
        audioConn = null
        audioThread?.interrupt()
        audioThread = null
    }

    fun startPtt() {
        val host = activeHost
        val port = activePort
        if (host.isEmpty() || !streaming.get()) return
        if (!pttActive.compareAndSet(false, true)) return

        pttThread = Thread({
            var sock: Socket? = null
            try {
                sock = Socket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress(host, port), 3500)
                }
                pttSocket = sock
                val out = sock.getOutputStream()
                val reqHeader = "POST /ptt HTTP/1.1\r\n" +
                    "Host: $host:$port\r\n" +
                    "Content-Type: application/octet-stream\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(reqHeader.toByteArray(Charsets.UTF_8))
                out.flush()
                AudioEngine.streamMicTo(out, pttActive)
            } catch (_: Exception) {
            } finally {
                pttActive.set(false)
                runCatching { sock?.close() }
                pttSocket = null
            }
        }, "CctvRxPtt").apply {
            isDaemon = true
            start()
        }
    }

    fun stopPtt() {
        pttActive.set(false)
        runCatching { pttSocket?.close() }
        pttSocket = null
        pttThread?.interrupt()
        pttThread = null
    }

    fun saveSnapshot(context: Context, roomLabel: String, onResult: (Boolean, String) -> Unit) {
        val bmp = lastBitmap
        val host = activeHost
        val port = activePort
        cmdPool.execute {
            val jpegBytes: ByteArray? = runCatching {
                val url = URL("http://$host:$port/snapshot")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 3500
                }
                try {
                    if (conn.responseCode == 200) conn.inputStream.readBytes() else null
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: bmp?.let {
                ByteArrayOutputStream().use { bos ->
                    it.compress(Bitmap.CompressFormat.JPEG, 92, bos)
                    bos.toByteArray()
                }
            }

            if (jpegBytes == null || jpegBytes.isEmpty()) {
                onResult(false, "Belum ada gambar")
                return@execute
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safeRoom = roomLabel.replace(Regex("[^a-zA-Z0-9_-]+"), "_").take(20)
            val fileName = "CCTV_${safeRoom}_$stamp.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AndroCCTV")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri == null) {
                onResult(false, "Gagal membuat file")
                return@execute
            }
            val saved = runCatching {
                resolver.openOutputStream(uri)?.use { it.write(jpegBytes) } ?: error("stream null")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            }.getOrDefault(false)
            if (saved) {
                onResult(true, "Tersimpan: Pictures/AndroCCTV/$fileName")
            } else {
                runCatching { resolver.delete(uri, null, null) }
                onResult(false, "Gagal menyimpan foto")
            }
        }
    }

    private fun runMjpegLoop(host: String, port: Int) {
        while (streaming.get()) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("http://$host:$port/stream")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 8000
                    requestMethod = "GET"
                    useCaches = false
                }
                activeConn = conn
                if (conn.responseCode != 200) {
                    onConnectionState(false, "HTTP ${conn.responseCode}")
                    sleepQuietly(1800)
                    continue
                }
                onConnectionState(true, "LIVE")
                val input = BufferedInputStream(conn.inputStream, 32 * 1024)
                var windowStart = System.currentTimeMillis()
                var framesInWindow = 0
                var bytesInWindow = 0L
                var rxFps = 0
                var kbps = 0

                while (streaming.get()) {
                    val jpeg = readNextJpegFrame(input) ?: break
                    bytesInWindow += jpeg.size
                    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: continue
                    lastBitmap = bmp
                    framesInWindow++
                    val now = System.currentTimeMillis()
                    val elapsed = now - windowStart
                    if (elapsed >= 1000L) {
                        rxFps = ((framesInWindow * 1000L) / elapsed).toInt()
                        kbps = (((bytesInWindow * 8L) / 1000L) * 1000L / elapsed).toInt()
                        framesInWindow = 0
                        bytesInWindow = 0L
                        windowStart = now
                    }
                    onFrame(bmp, rxFps, kbps)
                }
            } catch (_: Exception) {
                if (streaming.get()) {
                    onConnectionState(false, "Menyambung ulang...")
                }
            } finally {
                runCatching { conn?.disconnect() }
                if (activeConn === conn) activeConn = null
            }
            if (streaming.get()) {
                sleepQuietly(1500)
            }
        }
    }

    private fun readNextJpegFrame(input: InputStream): ByteArray? {
        val headerBuf = ByteArrayOutputStream(256)
        var contentLength = -1
        while (streaming.get()) {
            val line = readAsciiLine(input, headerBuf) ?: return null
            if (line.isEmpty()) {
                if (contentLength > 0) {
                    val data = ByteArray(contentLength)
                    var readTotal = 0
                    while (readTotal < contentLength) {
                        val r = input.read(data, readTotal, contentLength - readTotal)
                        if (r <= 0) return null
                        readTotal += r
                    }
                    return data
                }
            } else if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(':').trim().toIntOrNull() ?: -1
            } else if (line.startsWith("--") && contentLength > 0) {
                contentLength = -1
            }
        }
        return null
    }

    private fun readAsciiLine(input: InputStream, scratch: ByteArrayOutputStream): String? {
        scratch.reset()
        while (scratch.size() < 4096) {
            val b = input.read()
            if (b == -1) return null
            if (b == '\n'.code) break
            if (b != '\r'.code) scratch.write(b)
        }
        return scratch.toString("UTF-8")
    }

    private fun runStatusLoop(host: String, port: Int) {
        while (streaming.get()) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("http://$host:$port/status")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                    requestMethod = "GET"
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    parseAndEmitStatus(body)
                }
            } catch (_: Exception) {
                onStatus(RemoteCameraStatus(online = false))
            } finally {
                runCatching { conn?.disconnect() }
            }
            sleepQuietly(2500)
        }
    }

    private fun parseAndEmitStatus(jsonStr: String) {
        runCatching {
            val j = JSONObject(jsonStr)
            onStatus(
                RemoteCameraStatus(
                    online = j.optBoolean("online", true),
                    room = j.optString("room", ""),
                    torchOn = j.optBoolean("torch", false),
                    flashAvailable = j.optBoolean("flashAvailable", false),
                    lens = j.optString("lens", "BACK"),
                    quality = QualityPreset.fromKey(j.optString("quality", "balanced")),
                    remoteFps = j.optInt("fps", 0),
                    clients = j.optInt("clients", 0)
                )
            )
        }
    }

    private fun sleepQuietly(ms: Long) {
        runCatching { Thread.sleep(ms) }
    }
}
