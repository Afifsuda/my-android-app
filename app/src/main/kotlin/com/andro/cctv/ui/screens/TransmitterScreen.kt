package com.andro.cctv.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.andro.cctv.core.CctvSettings
import com.andro.cctv.core.NetworkUtils
import com.andro.cctv.server.CctvServiceBus
import com.andro.cctv.ui.components.CapsuleButton
import com.andro.cctv.ui.components.CctvIconType
import com.andro.cctv.ui.components.MatteTextField
import com.andro.cctv.ui.components.OsdOverlay
import com.andro.cctv.ui.components.TactilePanelCard
import com.andro.cctv.ui.theme.LocalCctvPalette
import com.andro.cctv.ui.theme.StatusAlert
import com.andro.cctv.ui.theme.StatusLive
import com.andro.cctv.ui.theme.StatusTorch

@Composable
fun TransmitterScreen(
    settings: CctvSettings,
    onUpdateSettings: (CctvSettings) -> Unit,
    onStartServer: (port: Int, room: String) -> Unit,
    onStopServer: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalCctvPalette.current
    val txState by CctvServiceBus.state

    var roomInput by remember(settings.roomLabel) { mutableStateOf(settings.roomLabel) }
    var portInput by remember(settings.serverPort) { mutableStateOf(settings.serverPort.toString()) }
    var previewSurface by remember { mutableStateOf<Surface?>(null) }

    val localAddresses = remember(txState.running, txState.addresses) {
        if (txState.addresses.isNotEmpty()) txState.addresses else NetworkUtils.getLocalAddresses()
    }

    LaunchedEffect(txState.running, previewSurface) {
        val surface = previewSurface
        if (txState.running && surface != null && surface.isValid) {
            CctvServiceBus.serviceRef?.attachPreview(surface)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CctvServiceBus.serviceRef?.attachPreview(null)
            previewSurface?.release()
            previewSurface = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Camera preview frame with DVR OSD overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF0A0A0A))
                .border(1.2.dp, palette.bevelBottom, RoundedCornerShape(22.dp))
        ) {
            if (txState.running) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    st: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) {
                                    previewSurface?.release()
                                    val surf = Surface(st)
                                    previewSurface = surf
                                    CctvServiceBus.serviceRef?.attachPreview(surf)
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    st: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) {}

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    CctvServiceBus.serviceRef?.attachPreview(null)
                                    previewSurface?.release()
                                    previewSurface = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                            }
                        }
                    },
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
                            .background(palette.textSecondary.copy(alpha = 0.4f))
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "KAMERA SIAGA",
                        color = Color(0xFFB5B5B5),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Tekan Mulai Server untuk menyiarkan",
                        color = Color(0xFF7D7D7D),
                        fontSize = 11.sp
                    )
                }
            }

            OsdOverlay(
                statusLabel = if (txState.running) "TX LIVE" else "STANDBY",
                isLive = txState.running,
                isAlert = txState.error != null,
                roomLabel = if (txState.running) txState.roomLabel else roomInput,
                fps = if (txState.running) txState.fps else 0,
                viewerCount = if (txState.running) txState.clients else null,
                torchOn = txState.torchOn,
                pttActive = txState.pttActive
            )
        }

        if (txState.error != null) {
            Text(
                text = txState.error.orEmpty(),
                color = StatusAlert,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        // Primary Start / Stop server button
        CapsuleButton(
            label = if (txState.running) "Hentikan Server Kamera" else "Mulai Server Kamera",
            icon = CctvIconType.POWER,
            danger = txState.running,
            active = false,
            height = 48.dp,
            onClick = {
                if (txState.running) {
                    onStopServer()
                } else {
                    val p = portInput.toIntOrNull()?.coerceIn(1024, 65535) ?: settings.serverPort
                    val cleanRoom = roomInput.trim().ifEmpty { "CAM 01" }
                    onUpdateSettings(settings.copy(serverPort = p, roomLabel = cleanRoom))
                    onStartServer(p, cleanRoom)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        // Hardware control strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CapsuleButton(
                label = if (txState.torchOn) "Flash ON" else "Flash",
                icon = CctvIconType.FLASH,
                active = txState.torchOn,
                enabled = txState.running && txState.flashAvailable,
                accentColor = StatusTorch,
                onClick = { CctvServiceBus.serviceRef?.toggleTorch() },
                modifier = Modifier.weight(1f)
            )
            CapsuleButton(
                label = if (txState.useBackCamera) "Belakang" else "Depan",
                icon = CctvIconType.FLIP,
                enabled = txState.running,
                onClick = { CctvServiceBus.serviceRef?.switchCamera() },
                modifier = Modifier.weight(1f)
            )
            CapsuleButton(
                label = txState.quality.label.substringAfter(' '),
                icon = CctvIconType.QUALITY,
                onClick = {
                    val next = (if (txState.running) txState.quality else settings.quality).next()
                    if (txState.running) {
                        CctvServiceBus.serviceRef?.setQuality(next)
                    }
                    onUpdateSettings(settings.copy(quality = next))
                },
                modifier = Modifier.weight(0.9f)
            )
        }

        // Network endpoints card (LAN & Tailscale)
        TactilePanelCard {
            Text(
                text = "Alamat Akses Pemantau",
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Ketuk alamat untuk menyalin ke clipboard (bisa dibuka lewat aplikasi Pemantau atau browser).",
                color = palette.textSecondary,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(10.dp))

            val port = if (txState.running) txState.port else (portInput.toIntOrNull() ?: settings.serverPort)
            if (localAddresses.isEmpty()) {
                Text(
                    text = "Belum terhubung ke Wi-Fi, hotspot, atau Tailscale.",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    localAddresses.forEach { (label, ip) ->
                        val url = "http://$ip:$port"
                        val isTail = label.contains("Tailscale", ignoreCase = true)
                        val rowShape = RoundedCornerShape(14.dp)
                        val interaction = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(palette.recessedBg, rowShape)
                                .border(1.dp, palette.bevelBottom, rowShape)
                                .clickable(interactionSource = interaction, indication = null) {
                                    copyToClipboard(context, "AndroCCTV URL", url)
                                    onShowMessage("Disalin: $url")
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = url,
                                    color = palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = label,
                                    color = if (isTail) StatusLive else palette.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "SALIN",
                                color = palette.textSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (txState.running && (txState.micActive || txState.pttActive)) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (txState.micActive) {
                        StatusChip(label = "AUDIO DIDENGAR", color = StatusLive)
                    }
                    if (txState.pttActive) {
                        StatusChip(label = "SPEAKER PTT AKTIF", color = StatusAlert)
                    }
                }
            }
        }

        // Camera identity & port settings card
        TactilePanelCard {
            Text(
                text = "Pengaturan Kamera",
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            MatteTextField(
                value = roomInput,
                onValueChange = { roomInput = it.take(40) },
                label = "Label Ruangan (OSD)",
                placeholder = "CAM 01 - RUANG DEPAN"
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                MatteTextField(
                    value = portInput,
                    onValueChange = { txt -> portInput = txt.filter { it.isDigit() }.take(5) },
                    label = "Port Server HTTP",
                    placeholder = "8080",
                    keyboardType = KeyboardType.Number,
                    monospace = true,
                    modifier = Modifier.weight(1f)
                )
                CapsuleButton(
                    label = "Simpan",
                    icon = CctvIconType.CHECK,
                    height = 46.dp,
                    onClick = {
                        val p = portInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                        portInput = p.toString()
                        val cleanRoom = roomInput.trim().ifEmpty { "CAM 01" }
                        roomInput = cleanRoom
                        onUpdateSettings(settings.copy(roomLabel = cleanRoom, serverPort = p))
                        if (txState.running) {
                            CctvServiceBus.serviceRef?.updateRoom(cleanRoom)
                        }
                        onShowMessage("Pengaturan kamera disimpan")
                    }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun StatusChip(label: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(50))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
