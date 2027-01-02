package app.cctv.hd

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Mengelola UDP discovery, kanal perintah TCP (FLASH, CODEC, FOCUS),
 * serta streaming paket video TCP beserta pengukuran latensi pengiriman.
 */
class NetworkManager(
    private val ioExecutor: ExecutorService,
    private val isDestroyedFlag: AtomicBoolean,
    private val getEncoderConfigPacket: () -> Pair<Int, ByteArray>?,
    private val onControlCommand: (String) -> Unit,
    private val onVideoPacketReceived: (type: Int, data: ByteArray) -> Unit,
    private val onVideoPacketSent: (elapsedMs: Long) -> Unit
) {
    @Volatile var senderAddress: InetAddress? = null
        private set
    @Volatile var viewerAddress: InetAddress? = null
        private set

    private val videoLock = Any()
    private val isDiscoveryRunning = AtomicBoolean(false)

    @Volatile private var controlWriter: BufferedWriter? = null
    @Volatile private var viewerControlSocket: Socket? = null
    @Volatile private var viewerVideoSocket: Socket? = null
    @Volatile private var discoverySocket: DatagramSocket? = null
    @Volatile private var controlServerSocket: ServerSocket? = null
    @Volatile private var videoServerSocket: ServerSocket? = null
    @Volatile private var videoOutputStream: DataOutputStream? = null

    fun startSenderServers() {
        // Broadcast keberadaan Sender di jaringan lokal (LAN/Wi-Fi)
        ioExecutor.execute {
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    val data = CctvConfig.DISCOVERY_MSG.toByteArray()
                    val broadcastAddr = InetAddress.getByName("255.255.255.255")
                    while (!isDestroyedFlag.get()) {
                        try {
                            socket.send(
                                DatagramPacket(data, data.size, broadcastAddr, CctvConfig.DISCOVERY_PORT)
                            )
                        } catch (_: Exception) {
                        }
                        Thread.sleep(1500)
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Server perintah kontrol (FLASH, CODEC, FOCUS)
        ioExecutor.execute {
            try {
                val server = ServerSocket(CctvConfig.CONTROL_PORT)
                controlServerSocket = server
                while (!isDestroyedFlag.get()) {
                    val client = server.accept()
                    viewerAddress = client.inetAddress
                    ioExecutor.execute { handleControlClient(client) }
                }
            } catch (_: Exception) {
            }
        }

        // Server stream video TCP
        ioExecutor.execute {
            try {
                val server = ServerSocket(CctvConfig.VIDEO_PORT)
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
                        // Kirim konfigurasi codec (SPS/PPS/VPS) segera jika sudah tersedia
                        getEncoderConfigPacket()?.let { (cfgType, cfgBytes) ->
                            try {
                                videoOutputStream?.writeByte(cfgType)
                                videoOutputStream?.writeInt(cfgBytes.size)
                                videoOutputStream?.write(cfgBytes)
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

    fun startViewerDiscoveryAndConnect() {
        if (!isDiscoveryRunning.compareAndSet(false, true)) return

        ioExecutor.execute {
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(java.net.InetSocketAddress(CctvConfig.DISCOVERY_PORT))
                }
                discoverySocket = socket
                val buf = ByteArray(256)
                while (!isDestroyedFlag.get()) {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length)
                    if (msg == CctvConfig.DISCOVERY_MSG) {
                        val addr = packet.address
                        if (senderAddress != addr) {
                            closeViewerClientSockets()
                            senderAddress = addr
                            connectViewerControl(addr)
                            connectViewerVideo(addr)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    discoverySocket?.close()
                } catch (_: Exception) {
                }
                discoverySocket = null
                isDiscoveryRunning.set(false)
            }
        }
    }

    fun connectToManualIp(ip: String) {
        // Hentikan discovery lokal agar broadcast tidak menimpa IP Tailscale manual
        stopDiscoverySocket()
        closeViewerClientSockets()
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

    fun resetToLocalDiscovery() {
        senderAddress = null
        closeViewerClientSockets()
        startViewerDiscoveryAndConnect()
    }

    fun sendControlCommand(cmd: String) {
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

    fun sendVideoPacket(type: Int, data: ByteArray) {
        synchronized(videoLock) {
            val out = videoOutputStream ?: return
            val startNs = System.nanoTime()
            try {
                out.writeByte(type)
                out.writeInt(data.size)
                out.write(data)
                out.flush()
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                onVideoPacketSent(elapsedMs)
            } catch (_: Exception) {
                try {
                    out.close()
                } catch (_: Exception) {
                }
                videoOutputStream = null
            }
        }
    }

    fun closeSocketsSafely() {
        stopDiscoverySocket()
        closeViewerClientSockets()
        try {
            controlServerSocket?.close()
        } catch (_: Exception) {
        }
        try {
            videoServerSocket?.close()
        } catch (_: Exception) {
        }
        synchronized(videoLock) {
            try {
                videoOutputStream?.close()
            } catch (_: Exception) {
            }
            videoOutputStream = null
        }
    }

    private fun handleControlClient(client: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            while (!isDestroyedFlag.get() && !client.isClosed) {
                val line = reader.readLine() ?: break
                onControlCommand(line)
            }
        } catch (_: Exception) {
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun connectViewerControl(address: InetAddress) {
        ioExecutor.execute {
            try {
                val socket = Socket(address, CctvConfig.CONTROL_PORT)
                viewerControlSocket = socket
                controlWriter = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
            } catch (_: Exception) {
                controlWriter = null
            }
        }
    }

    private fun connectViewerVideo(address: InetAddress) {
        ioExecutor.execute {
            while (!isDestroyedFlag.get() && senderAddress == address) {
                var activeSocket: Socket? = null
                try {
                    activeSocket = Socket(address, CctvConfig.VIDEO_PORT).apply {
                        tcpNoDelay = true
                    }
                    viewerVideoSocket = activeSocket
                    val input = DataInputStream(activeSocket.getInputStream())
                    while (!isDestroyedFlag.get() && senderAddress == address) {
                        val type = input.readByte().toInt()
                        val size = input.readInt()
                        if (size <= 0 || size > CctvConfig.MAX_VIDEO_PACKET_BYTES) continue
                        val data = ByteArray(size)
                        input.readFully(data)
                        onVideoPacketReceived(type, data)
                    }
                } catch (_: Exception) {
                    if (!isDestroyedFlag.get() && senderAddress == address) {
                        try {
                            Thread.sleep(1000)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                } finally {
                    try {
                        activeSocket?.close()
                    } catch (_: Exception) {
                    }
                    if (viewerVideoSocket === activeSocket) {
                        viewerVideoSocket = null
                    }
                }
            }
        }
    }

    private fun stopDiscoverySocket() {
        try {
            discoverySocket?.close()
        } catch (_: Exception) {
        }
        discoverySocket = null
    }

    private fun closeViewerClientSockets() {
        try {
            controlWriter?.close()
        } catch (_: Exception) {
        }
        controlWriter = null
        try {
            viewerControlSocket?.close()
        } catch (_: Exception) {
        }
        viewerControlSocket = null
        try {
            viewerVideoSocket?.close()
        } catch (_: Exception) {
        }
        viewerVideoSocket = null
    }
}