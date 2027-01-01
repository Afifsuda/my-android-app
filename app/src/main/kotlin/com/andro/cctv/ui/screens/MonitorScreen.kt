package com.andro.cctv.ui.screens

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andro.cctv.client.CctvMonitorClient
import com.andro.cctv.client.RemoteCameraStatus
import com.andro.cctv.core.CctvSettings
import com.andro.cctv.core.DiscoveredCamera
import com.andro.cctv.core.NetworkUtils
import com.andro.cctv.ui.components.CapsuleButton
import com.andro.cctv.ui.components.CctvIconType
import com.andro.cctv.ui.components.CircleCapsuleIconButton
import com.andro.cctv.ui.components.HoldCapsuleButton
import com.andro.cctv.ui.components.MatteTextField
import com.andro.cctv.ui.components.OsdOverlay
import com.andro.cctv.ui.components.TactilePanelCard
import com.andro.cctv.ui.theme.LocalCctvPalette
import com.andro.cctv.ui.theme.StatusLive
import com.andro.cctv.ui.theme.StatusTorch

@Composable
fun MonitorScreen(
    settings: CctvSettings,
    onUpdateSettings: (CctvSettings) -> Unit,
    onRequestMicPermission: (onGranted: () -> Unit) -> Unit,
    onShowMessage: (String) -> Unit,
    fullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalCctvPalette.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val initialTarget = remember(settings.targetHost, settings.targetPort) {
        if (settings.targetHost.isBlank()) "" else "${settings.targetHost}:${settings.targetPort}"
    }
    var targetInput by remember { mutableStateOf(initialTarget) }
    var currentFrame by remember { mutableStateOf<Bitmap?>(null) }
    var rxFps by remember { mutableIntStateOf(0) }
    var rxKbps by remember { mutableIntStateOf(0) }
    var isConnected by remember { mutableStateOf(false) }
    var isSessionActive by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("SIAGA") }
    var remoteStatus by remember { mutableStateOf(RemoteCameraStatus()) }
    var isListening by remember { mutableStateOf(false) }
    var isHoldingPtt by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var discoveredList by remember { mutableStateOf<List<DiscoveredCamera>>(emptyList()) }

    val client = remember {
        CctvMonitorClient(
            onFrame = { bmp, fps, kbps ->
                mainHandler.post {
                    currentFrame = bmp
                    rxFps = fps
                    rxKbps = kbps
                }
            },
            onStatus = { st ->
                mainHandler.post {
                    remoteStatus = st
                }
            },
            onConnectionState = { connected, msg ->
                mainHandler.post {
                    isConnected = connected
                    statusText = msg
                    if (!connected) {
                        rxFps = 0
                        rxKbps = 0
                    }
                }
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            client.release()
        }
    }

    fun connectTo(raw: String) {
        val (host, port) = NetworkUtils.parseTargetInput(raw, settings.targetPort)
        if (host.isEmpty()) {
            onShowMessage("Isi alamat IP kamera (contoh 100.x.y.z:8080)")
            return
        }
        targetInput = "$host:$port"
        onUpdateSettings(settings.copy(targetHost = host, targetPort = port))
        isSessionActive = true
        isListening = false
        isHoldingPtt = false
        client.connect(host, port)
    }

    fun disconnectNow() {
        isSessionActive = false
        isListening = false
        isHoldingPtt = false
        client.disconnect()
        currentFrame = null
        statusText = "SIAGA"
    }

    fun runLanDiscovery() {
        if (isScanning) return
        isScanning = true
        Thread({
            val found = NetworkUtils.discoverCameras(1600)
            mainHandler.post {
                discoveredList = found
                isScanning = false
                if (found.isEmpty()) {
                    onShowMessage("Tidak ada kamera ditemukan di LAN")
                } else {
                    onShowMessage("Ditemukan ${found.size} kamera")
                }
            }
        }, "CctvLanScan").apply {
            isDaemon = true
            start()
        }
    }

    val roomLabel = remoteStatus.room.ifBlank {
        if (targetInput.isNotBlank()) "CAM • ${targetInput.substringBefore(':')}" else "MONITOR"
    }

    if (fullscreen) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF050505))
        ) {
            VideoViewport(
                frame = currentFrame,
                isConnected = isConnected,
                statusText = statusText,
                roomLabel = roomLabel,
                fps = rxFps,
                kbps = rxKbps,
                torchOn = remoteStatus.torchOn,
                pttActive = isHoldingPtt,
                modifier = Modifier.fillMaxSize()
            )
            // Floating capsule bottom control dock
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircleCapsuleIconButton(
                    icon = if (isListening) CctvIconType.SPEAKER else CctvIconType.SPEAKER_OFF,
                    active = isListening,
                    accentColor = StatusLive,
                    onClick = {
                        if (!isSessionActive) return@CircleCapsuleIconButton
                        isListening = !isListening
                        if (isListening) client.startAudioListen() else client.stopAudioListen()
                    }
                )
                HoldCapsuleButton(
                    label = "PTT",
                    activeLabel = "BICARA...",
                    enabled = isConnected,
                    isHolding = isHoldingPtt,
                    onHoldStart = {
                        onRequestMicPermission {
                            isHoldingPtt = true
                            client.startPtt()
                        }
                    },
                    onHoldEnd = {
                        isHoldingPtt = false
                        client.stopPtt()
                    },
                    modifier = Modifier.width(156.dp),
                    height = 46.dp
                )
                CircleCapsuleIconButton(
                    icon = CctvIconType.FLASH,
                    active = remoteStatus.torchOn,
                    accentColor = StatusTorch,
                    onClick = { client.sendCommand(mapOf("torch" to "toggle")) }
                )
                CircleCapsuleIconButton(
                    icon = CctvIconType.CLOSE,
                    onClick = { onToggleFullscreen(false) }
                )
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Video monitor stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF0A0A0A))
                .border(1.2.dp, palette.bevelBottom, RoundedCornerShape(22.dp))
        ) {
            VideoViewport(
                frame = currentFrame,
                isConnected = isConnected,
                statusText = statusText,
                roomLabel = roomLabel,
                fps = rxFps,
                kbps = rxKbps,
                torchOn = remoteStatus.torchOn,
                pttActive = isHoldingPtt,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Primary audio + fullscreen row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HoldCapsuleButton(
                label = "Tahan Bicara (PTT)",
                activeLabel = "MENGIRIM SUARA...",
                enabled = isConnected,
                isHolding = isHoldingPtt,
                onHoldStart = {
                    onRequestMicPermission {
                        isHoldingPtt = true
                        client.startPtt()
                    }
                },
                onHoldEnd = {
                    isHoldingPtt = false
                    client.stopPtt()
                },
                modifier = Modifier.weight(1f)
            )
            CircleCapsuleIconButton(
                icon = if (isListening) CctvIconType.SPEAKER else CctvIconType.SPEAKER_OFF,
                active = isListening,
                accentColor = StatusLive,
                size = 50.dp,
                onClick = {
                    if (!isConnected) {
                        onShowMessage("Hubungkan ke kamera dulu")
                        return@CircleCapsuleIconButton
                    }
                    isListening = !isListening
                    if (isListening) client.startAudioListen() else client.stopAudioListen()
                }
            )
            CircleCapsuleIconButton(
                icon = CctvIconType.FULLSCREEN,
                size = 50.dp,
                onClick = { onToggleFullscreen(true) }
            )
        }

        // Remote camera hardware controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CapsuleButton(
                label = if (remoteStatus.torchOn) "Flash ON" else "Flash",
                icon = CctvIconType.FLASH,
                active = remoteStatus.torchOn,
                enabled = isConnected,
                accentColor = StatusTorch,
                onClick = { client.sendCommand(mapOf("torch" to "toggle")) },
                modifier = Modifier.weight(1f)
            )
            CapsuleButton(
                label = if (remoteStatus.lens == "FRONT") "Depan" else "Belakang",
                icon = CctvIconType.FLIP,
                enabled = isConnected,
                onClick = { client.sendCommand(mapOf("cam" to "switch")) },
                modifier = Modifier.weight(1f)
            )
            CapsuleButton(
                label = remoteStatus.quality.label.substringAfter(' '),
                icon = CctvIconType.QUALITY,
                enabled = isConnected,
                onClick = {
                    val next = remoteStatus.quality.next()
                    client.sendCommand(mapOf("quality" to next.key))
                },
                modifier = Modifier.weight(0.9f)
            )
            CircleCapsuleIconButton(
                icon = CctvIconType.SNAPSHOT,
                size = 44.dp,
                onClick = {
                    if (!isConnected && currentFrame == null) {
                        onShowMessage("Belum ada tangkapan kamera")
                        return@CircleCapsuleIconButton
                    }
                    client.saveSnapshot(context, roomLabel) { _, msg ->
                        mainHandler.post { onShowMessage(msg) }
                    }
                }
            )
        }

        // Target connection & discovery panel
        TactilePanelCard {
            Text(
                text = "Koneksi Kamera Target",
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Masukkan IP LAN (192.168.x.x:8080) atau IP Tailscale (100.x.x.x:8080) dari HP kamera.",
                color = palette.textSecondary,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(10.dp))
            MatteTextField(
                value = targetInput,
                onValueChange = { targetInput = it.trim() },
                label = "IP / Host:Port",
                placeholder = "100.x.y.z:8080",
                monospace = true
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CapsuleButton(
                    label = if (isSessionActive) "Putuskan" else "Hubungkan",
                    icon = if (isSessionActive) CctvIconType.CLOSE else CctvIconType.CONNECT,
                    danger = isSessionActive,
                    onClick = {
                        if (isSessionActive) disconnectNow() else connectTo(targetInput)
                    },
                    modifier = Modifier.weight(1.2f)
                )
                CapsuleButton(
                    label = if (isScanning) "Memindai..." else "Pindai LAN",
                    icon = CctvIconType.SCAN,
                    enabled = !isScanning,
                    onClick = { runLanDiscovery() },
                    modifier = Modifier.weight(1f)
                )
            }

            if (discoveredList.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Kamera Ditemukan",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    discoveredList.forEach { cam ->
                        val shape = RoundedCornerShape(14.dp)
                        val interaction = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(palette.recessedBg, shape)
                                .border(1.dp, palette.bevelBottom, shape)
                                .clickable(interactionSource = interaction, indication = null) {
                                    connectTo("${cam.host}:${cam.port}")
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cam.room,
                                    color = palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${cam.host}:${cam.port} • ${cam.lens}",
                                    color = palette.textSecondary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (cam.isTailscale) "TAILSCALE" else "LAN",
                                color = if (cam.isTailscale) StatusLive else palette.textSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun VideoViewport(
    frame: Bitmap?,
    isConnected: Boolean,
    statusText: String,
    roomLabel: String,
    fps: Int,
    kbps: Int,
    torchOn: Boolean,
    pttActive: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(Color(0xFF0A0A0A))
    ) {
        if (frame != null) {
            Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = "Siaran CCTV langsung",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (isConnected) StatusLive else Color(0xFF5A5A5A))
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = statusText.uppercase(),
                    color = Color(0xFFB5B5B5),
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Pilih kamera atau isi IP target di bawah",
                    color = Color(0xFF7D7D7D),
                    fontSize = 11.sp
                )
            }
        }

        OsdOverlay(
            statusLabel = if (isConnected) "LIVE" else statusText.uppercase(),
            isLive = isConnected,
            isAlert = false,
            roomLabel = roomLabel,
            fps = fps,
            kbps = kbps,
            torchOn = torchOn,
            pttActive = pttActive
        )
    }
}
