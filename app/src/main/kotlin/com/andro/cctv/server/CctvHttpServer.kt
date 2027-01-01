package com.andro.cctv.server

import com.andro.cctv.core.AudioEngine
import com.andro.cctv.core.CameraEngine
import com.andro.cctv.core.NetworkUtils
import com.andro.cctv.core.QualityPreset
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class CctvHttpServer(
    private val port: Int,
    private val cameraEngine: CameraEngine,
    private val getRoomLabel: () -> String,
    private val onStateChanged: (clients: Int, pttActive: Boolean, micActive: Boolean) -> Unit,
    private val onRoomUpdated: (String) -> Unit,
    private val onQualityUpdated: (QualityPreset) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var discoverySocket: DatagramSocket? = null
    private val pool = Executors.newCachedThreadPool()

    val connectedClients = AtomicInteger(0)
    val pttActive = AtomicBoolean(false)
    val micClients = AtomicInteger(0)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        pool.execute { acceptLoop() }
        pool.execute { discoveryLoop() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { discoverySocket?.close() }
        discoverySocket = null
        connectedClients.set(0)
        pttActive.set(false)
        micClients.set(0)
        onStateChanged(0, false, false)
        runCatching { pool.shutdownNow() }
    }

    private fun acceptLoop() {
        try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(port))
            serverSocket = ss
            while (running.get()) {
                val client = ss.accept()
                client.tcpNoDelay = true
                pool.execute { handleClient(client) }
            }
        } catch (_: Exception) {
        }
    }

    private fun discoveryLoop() {
        try {
            val ds = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(NetworkUtils.DISCOVERY_PORT))
            }
            discoverySocket = ds
            val buf = ByteArray(512)
            while (running.get()) {
                val pkt = DatagramPacket(buf, buf.size)
                ds.receive(pkt)
                val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                if (msg == NetworkUtils.DISCOVERY_QUERY) {
                    val replyJson = JSONObject()
                        .put("port", port)
                        .put("room", getRoomLabel())
                        .put("lens", if (cameraEngine.useBackCamera) "BACK" else "FRONT")
                        .toString()
                    val replyBytes = (NetworkUtils.DISCOVERY_REPLY_PREFIX + replyJson)
                        .toByteArray(Charsets.UTF_8)
                    val resp = DatagramPacket(replyBytes, replyBytes.size, pkt.address, pkt.port)
                    runCatching { ds.send(resp) }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun readHttpHeaders(input: InputStream): Pair<String, Map<String, String>>? {
        val headerBytes = ByteArrayOutputStream(512)
        var state = 0
        while (headerBytes.size() < 8192) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> break
                b == '\r'.code -> 1
                else -> 0
            }
        }
        val lines = headerBytes.toString("UTF-8").split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val requestLine = lines[0]
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                val key = lines[i].substring(0, idx).trim().lowercase()
                val value = lines[i].substring(idx + 1).trim()
                headers[key] = value
            }
        }
        return requestLine to headers
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = HashMap<String, String>()
        for (pair in query.split("&")) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[k] = v
            }
        }
        return map
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 15000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val req = readHttpHeaders(input) ?: return
            val parts = req.first.split(" ")
            if (parts.size < 2) return
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore("?")
            val query = if (fullTarget.contains("?")) fullTarget.substringAfter("?") else ""
            val params = parseQuery(query)

            when (path) {
                "/" -> serveViewerHtml(output)
                "/status" -> serveStatus(output)
                "/snapshot" -> serveSnapshot(output)
                "/stream" -> serveMjpegStream(socket, output)
                "/cmd" -> serveCommand(output, params)
                "/audio" -> serveMicAudio(socket, output)
                "/ptt" -> handlePttUpload(socket, input, output)
                else -> sendText(output, "404 Not Found", "text/plain", "Not Found")
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun sendText(out: OutputStream, status: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status\r\n" +
            "Content-Type: $contentType; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun serveStatus(out: OutputStream) {
        val json = JSONObject()
            .put("online", true)
            .put("room", getRoomLabel())
            .put("torch", cameraEngine.torchEnabled)
            .put("flashAvailable", cameraEngine.flashAvailable)
            .put("lens", if (cameraEngine.useBackCamera) "BACK" else "FRONT")
            .put("quality", cameraEngine.qualityPreset.key)
            .put("fps", cameraEngine.currentFps.get())
            .put("clients", connectedClients.get())
            .put("pttActive", pttActive.get())
            .put("micActive", micClients.get() > 0)
            .toString()
        sendText(out, "200 OK", "application/json", json)
    }

    private fun serveSnapshot(out: OutputStream) {
        val jpeg = cameraEngine.latestJpeg.get()
        if (jpeg == null) {
            sendText(out, "503 Service Unavailable", "text/plain", "Camera frame not ready")
            return
        }
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: image/jpeg\r\n" +
            "Content-Length: ${jpeg.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(jpeg)
        out.flush()
    }

    private fun serveCommand(out: OutputStream, params: Map<String, String>) {
        params["torch"]?.let { mode ->
            when (mode.lowercase()) {
                "on", "1", "true" -> cameraEngine.setTorch(true)
                "off", "0", "false" -> cameraEngine.setTorch(false)
                "toggle" -> cameraEngine.toggleTorch()
            }
        }
        if (params["cam"]?.equals("switch", ignoreCase = true) == true) {
            cameraEngine.switchCamera()
        }
        params["quality"]?.let { key ->
            val preset = QualityPreset.fromKey(key)
            cameraEngine.setQuality(preset)
            onQualityUpdated(preset)
        }
        params["room"]?.takeIf { it.isNotBlank() }?.let { newRoom ->
            onRoomUpdated(newRoom.take(40))
        }
        serveStatus(out)
    }

    private fun serveMjpegStream(socket: Socket, out: OutputStream) {
        socket.soTimeout = 0
        val boundary = "frame"
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: multipart/x-mixed-replace; boundary=$boundary\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Cache-Control: no-store, no-cache, must-revalidate\r\n" +
            "Pragma: no-cache\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.flush()

        val count = connectedClients.incrementAndGet()
        onStateChanged(count, pttActive.get(), micClients.get() > 0)
        var lastSeq = -1L
        try {
            while (running.get() && !socket.isClosed) {
                var jpeg: ByteArray?
                synchronized(cameraEngine.frameLock) {
                    if (cameraEngine.frameSeq.get() == lastSeq) {
                        cameraEngine.frameLock.wait(1000L)
                    }
                    lastSeq = cameraEngine.frameSeq.get()
                    jpeg = cameraEngine.latestJpeg.get()
                }
                if (jpeg == null) continue
                val partHeader = "--$boundary\r\n" +
                    "Content-Type: image/jpeg\r\n" +
                    "Content-Length: ${jpeg!!.size}\r\n\r\n"
                out.write(partHeader.toByteArray(Charsets.UTF_8))
                out.write(jpeg)
                out.write("\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
            }
        } catch (_: Exception) {
        } finally {
            val left = (connectedClients.decrementAndGet()).coerceAtLeast(0)
            onStateChanged(left, pttActive.get(), micClients.get() > 0)
        }
    }

    private fun serveMicAudio(socket: Socket, out: OutputStream) {
        socket.soTimeout = 0
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/octet-stream\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.flush()

        val count = micClients.incrementAndGet()
        onStateChanged(connectedClients.get(), pttActive.get(), count > 0)
        val streamFlag = AtomicBoolean(true)
        try {
            AudioEngine.streamMicTo(out, object : AtomicBoolean(true) {
                override fun get(): Boolean = running.get() && !socket.isClosed && streamFlag.get()
            })
        } catch (_: Exception) {
        } finally {
            streamFlag.set(false)
            val left = (micClients.decrementAndGet()).coerceAtLeast(0)
            onStateChanged(connectedClients.get(), pttActive.get(), left > 0)
        }
    }

    private fun handlePttUpload(socket: Socket, input: InputStream, out: OutputStream) {
        socket.soTimeout = 5000
        pttActive.set(true)
        onStateChanged(connectedClients.get(), true, micClients.get() > 0)
        val playFlag = object : AtomicBoolean(true) {
            override fun get(): Boolean = running.get() && !socket.isClosed
        }
        try {
            AudioEngine.playStream(input, playFlag)
            sendText(out, "200 OK", "application/json", "{\"ok\":true}")
        } catch (_: Exception) {
        } finally {
            pttActive.set(false)
            onStateChanged(connectedClients.get(), false, micClients.get() > 0)
        }
    }

    private fun serveViewerHtml(out: OutputStream) {
        val html = """
            <!DOCTYPE html>
            <html lang="id">
            <head>
              <meta charset="utf-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              <title>AndroCCTV Viewer</title>
              <style>
                body{margin:0;background:#0e0e0e;color:#ededed;font-family:system-ui,sans-serif;display:flex;flex-direction:column;height:100vh;align-items:center;justify-content:center}
                img{max-width:100%;max-height:82vh;object-fit:contain;background:#000}
                .bar{display:flex;gap:10px;margin-top:12px}
                button{background:#2b2b2b;color:#ededed;border:1px solid #424242;border-radius:999px;padding:10px 18px;font-weight:600;cursor:pointer}
              </style>
            </head>
            <body>
              <img src="/stream" alt="CCTV Live"/>
              <div class="bar">
                <button onclick="fetch('/cmd?torch=toggle')">Flash</button>
                <button onclick="fetch('/cmd?cam=switch')">Putar Kamera</button>
                <a href="/snapshot" download="cctv.jpg"><button type="button">Snapshot</button></a>
              </div>
            </body>
            </html>
        """.trimIndent()
        sendText(out, "200 OK", "text/html", html)
    }
}
