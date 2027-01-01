package com.andro.cctv.core

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

data class DiscoveredCamera(
    val host: String,
    val port: Int,
    val room: String,
    val lens: String,
    val isTailscale: Boolean
)

object NetworkUtils {
    const val DISCOVERY_PORT = 8088
    const val DISCOVERY_QUERY = "ANDROCCTV_DISCOVER_V1"
    const val DISCOVERY_REPLY_PREFIX = "ANDROCCTV_HERE:"

    fun getLocalAddresses(): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val label = when {
                            name.contains("tun") || ip.startsWith("100.") -> "Tailscale"
                            name.contains("wlan") || name.contains("swlan") -> "Wi-Fi"
                            name.contains("ap") || name.contains("rndis") -> "Hotspot"
                            name.contains("eth") -> "LAN"
                            else -> iface.name
                        }
                        results.add(label to ip)
                    }
                }
            }
        }
        return results.sortedBy { (label, _) ->
            when (label) {
                "Wi-Fi" -> 0
                "Hotspot" -> 1
                "LAN" -> 2
                "Tailscale" -> 3
                else -> 4
            }
        }
    }

    fun getPrimaryIp(): String =
        getLocalAddresses().firstOrNull()?.second ?: "127.0.0.1"

    fun parseTargetInput(raw: String, defaultPort: Int = 8080): Pair<String, Int> {
        var cleaned = raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
        if (cleaned.isEmpty()) return "" to defaultPort
        return if (cleaned.contains(":")) {
            val host = cleaned.substringBeforeLast(":").trim()
            val port = cleaned.substringAfterLast(":").trim().toIntOrNull()?.coerceIn(1, 65535) ?: defaultPort
            host to port
        } else {
            cleaned to defaultPort
        }
    }

    fun discoverCameras(timeoutMs: Int = 1800): List<DiscoveredCamera> {
        val found = LinkedHashMap<String, DiscoveredCamera>()
        val targets = mutableSetOf<InetAddress>()
        runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    val bcast = ia.broadcast
                    if (bcast is Inet4Address) targets.add(bcast)
                }
            }
        }

        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 400
            }
            val queryBytes = DISCOVERY_QUERY.toByteArray(Charsets.UTF_8)
            for (target in targets) {
                runCatching {
                    socket.send(DatagramPacket(queryBytes, queryBytes.size, target, DISCOVERY_PORT))
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(1024)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    if (msg.startsWith(DISCOVERY_REPLY_PREFIX)) {
                        val jsonStr = msg.removePrefix(DISCOVERY_REPLY_PREFIX)
                        val json = JSONObject(jsonStr)
                        val host = packet.address.hostAddress ?: continue
                        val port = json.optInt("port", 8080)
                        val room = json.optString("room", "CAM")
                        val lens = json.optString("lens", "BACK")
                        val key = "$host:$port"
                        found[key] = DiscoveredCamera(
                            host = host,
                            port = port,
                            room = room,
                            lens = lens,
                            isTailscale = host.startsWith("100.")
                        )
                    }
                } catch (_: Exception) {
                    // Timeout tick while waiting until deadline
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket?.close() }
        }
        return found.values.toList()
    }
}
