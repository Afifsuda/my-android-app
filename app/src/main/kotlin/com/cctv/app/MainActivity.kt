package com.cctv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.cctv.app.ui.theme.BgObsidian
import com.cctv.app.ui.theme.BorderHairline
import com.cctv.app.ui.theme.CctvTheme
import com.cctv.app.ui.theme.SignalAmber
import com.cctv.app.ui.theme.SignalLive
import com.cctv.app.ui.theme.SignalOnline
import com.cctv.app.ui.theme.SurfaceElevated
import com.cctv.app.ui.theme.SurfacePanel
import com.cctv.app.ui.theme.TextMuted
import com.cctv.app.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AppRole {
    SELECT,
    CAMERA,
    MONITOR
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.statusBarColor = BgObsidian.toArgb()
        @Suppress("DEPRECATION")
        window.navigationBarColor = BgObsidian.toArgb()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        setContent {
            CctvTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgObsidian
                ) {
                    CctvRootApp()
                }
            }
        }
    }
}

@Composable
private fun rememberClockText(): String {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    var now by remember { mutableStateOf(formatter.format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            now = formatter.format(Date())
            delay(1000L)
        }
    }
    return now
}

@Composable
private fun formatElapsed(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format(Locale.US, "%02d:%02d", m, s)
}

@Composable
private fun CctvRootApp() {
    var role by remember { mutableStateOf(AppRole.SELECT) }
    var channelCode by remember { mutableStateOf("CAM-01") }

    AnimatedContent(
        targetState = role,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "role_transition"
    ) { target ->
        when (target) {
            AppRole.SELECT -> RoleSelectScreen(
                channelCode = channelCode,
                onChannelChange = { next -> channelCode = next.uppercase().take(12) },
                onPickCamera = { role = AppRole.CAMERA },
                onPickMonitor = { role = AppRole.MONITOR }
            )

            AppRole.CAMERA -> CameraNodeScreen(
                channelCode = channelCode.ifBlank { "CAM-01" },
                onBack = { role = AppRole.SELECT }
            )

            AppRole.MONITOR -> MonitorScreen(
                initialChannel = channelCode.ifBlank { "CAM-01" },
                onBack = { role = AppRole.SELECT }
            )
        }
    }
}

// ==================== 1. ROLE SELECTOR ====================

@Composable
private fun RoleSelectScreen(
    channelCode: String,
    onChannelChange: (String) -> Unit,
    onPickCamera: () -> Unit,
    onPickMonitor: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Header
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(SignalLive)
                )
                Text(
                    text = "CCTV",
                    color = TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.5.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Pilih peran perangkat ini untuk mulai.",
                color = TextMuted,
                fontSize = 13.5.sp
            )
        }

        // Main role choices + channel input
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RoleRowCard(
                title = "Kamera",
                subtitle = "Gunakan lensa HP sebagai pengirim siaran",
                tag = "TX",
                accent = SignalLive,
                icon = { CameraLensIcon(color = TextPrimary, size = 24.dp) },
                onClick = onPickCamera
            )

            RoleRowCard(
                title = "Pemantau",
                subtitle = "Lihat siaran langsung dari perangkat lain",
                tag = "RX",
                accent = SignalOnline,
                icon = { MonitorIcon(color = TextPrimary, size = 24.dp) },
                onClick = onPickMonitor
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Channel / Room code input
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfacePanel)
                    .border(1.dp, BorderHairline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "KODE KANAL",
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.2.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(6.dp))
                BasicTextField(
                    value = channelCode,
                    onValueChange = onChannelChange,
                    singleLine = true,
                    cursorBrush = SolidColor(TextPrimary),
                    textStyle = TextStyle(
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.sp
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LOKAL / WEBRTC READY",
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.8.sp
            )
            Text(
                text = "v1.0",
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun RoleRowCard(
    title: String,
    subtitle: String,
    tag: String,
    accent: Color,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfacePanel)
            .border(1.dp, BorderHairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(SurfaceElevated)
                .border(1.dp, BorderHairline, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = tag,
                        color = accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = subtitle,
                color = TextMuted,
                fontSize = 12.5.sp
            )
        }
        ChevronRightIcon(color = TextMuted, size = 16.dp)
    }
}

// ==================== 2. SUDUT PANDANG KAMERA ====================

@Composable
private fun CameraNodeScreen(
    channelCode: String,
    onBack: () -> Unit
) {
    val clock = rememberClockText()
    var isLive by remember { mutableStateOf(false) }
    var useFrontLens by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var micMuted by remember { mutableStateOf(false) }
    var blackout by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }

    LaunchedEffect(isLive) {
        if (!isLive) {
            elapsedSec = 0
        } else {
            while (true) {
                delay(1000L)
                elapsedSec++
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060708))
    ) {
        // Viewfinder frame placeholder (siap ditempel CameraX PreviewView)
        ViewfinderFrame(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 86.dp),
            isActive = isLive,
            centerLabel = if (useFrontLens) "LENSA DEPAN · PREVIEW" else "LENSA BELAKANG · PREVIEW",
            centerSub = if (isLive) "MENGIRIM SINYAL KE $channelCode" else "SIAP SIARAN"
        )

        // Top HUD
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconPillButton(onClick = onBack) {
                    BackIcon(color = TextPrimary, size = 16.dp)
                }
                StatusBadge(
                    label = if (isLive) "LIVE ${formatElapsed(elapsedSec)}" else "STANDBY",
                    dotColor = if (isLive) SignalLive else SignalAmber
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = channelCode,
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = clock,
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Bottom control dock
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "1080P · 30 FPS · ${if (micMuted) "MIC OFF" else "MIC ON"}${if (torchOn) " · LAMPU" else ""}",
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.6.sp
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfacePanel)
                    .border(1.dp, BorderHairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockAction(
                    label = if (useFrontLens) "Depan" else "Belakang",
                    active = useFrontLens,
                    onClick = { useFrontLens = !useFrontLens }
                ) {
                    FlipIcon(color = if (useFrontLens) BgObsidian else TextPrimary, size = 18.dp)
                }

                DockAction(
                    label = "Lampu",
                    active = torchOn,
                    onClick = { torchOn = !torchOn }
                ) {
                    FlashIcon(color = if (torchOn) BgObsidian else TextPrimary, size = 18.dp)
                }

                // Primary Broadcast Shutter
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .border(2.dp, if (isLive) SignalLive else TextPrimary, CircleShape)
                        .clickable { isLive = !isLive }
                        .padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLive) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(SignalLive)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(SignalLive)
                        )
                    }
                }

                DockAction(
                    label = if (micMuted) "Bisu" else "Mic",
                    active = micMuted,
                    onClick = { micMuted = !micMuted }
                ) {
                    MicIcon(
                        color = if (micMuted) BgObsidian else TextPrimary,
                        muted = micMuted,
                        size = 18.dp
                    )
                }

                DockAction(
                    label = "Gelap",
                    active = blackout,
                    onClick = { blackout = true }
                ) {
                    MoonIcon(color = TextPrimary, size = 18.dp)
                }
            }
        }

        // Blackout stealth overlay
        if (blackout) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { blackout = false },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isLive) "● $channelCode · KETUK UNTUK BUKA" else "KETUK UNTUK BUKA",
                    color = Color(0xFF2B2F36),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

// ==================== 3. SUDUT PANDANG PEMANTAU ====================

@Composable
private fun MonitorScreen(
    initialChannel: String,
    onBack: () -> Unit
) {
    val clock = rememberClockText()
    val channels = remember(initialChannel) {
        val defaults = listOf("CAM-01", "CAM-02", "CAM-03", "CAM-04")
        if (defaults.contains(initialChannel)) defaults else listOf(initialChannel, "CAM-02", "CAM-03", "CAM-04")
    }
    var selectedChannel by remember { mutableStateOf(channels.first()) }
    var isGridMode by remember { mutableStateOf(false) }
    var audioMuted by remember { mutableStateOf(true) }
    var isRecording by remember { mutableStateOf(false) }
    var snapshotFlash by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(isRecording) {
        if (!isRecording) {
            recSeconds = 0
        } else {
            while (true) {
                delay(1000L)
                recSeconds++
            }
        }
    }

    LaunchedEffect(snapshotFlash) {
        if (snapshotFlash) {
            delay(350L)
            snapshotFlash = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconPillButton(onClick = onBack) {
                        BackIcon(color = TextPrimary, size = 16.dp)
                    }
                    StatusBadge(
                        label = if (isRecording) "REC ${formatElapsed(recSeconds)}" else "ONLINE",
                        dotColor = if (isRecording) SignalLive else SignalOnline
                    )
                }

                Text(
                    text = clock,
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            // Channel selector strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                channels.forEach { cam ->
                    val selected = cam == selectedChannel && !isGridMode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) TextPrimary else SurfacePanel)
                            .border(
                                1.dp,
                                if (selected) TextPrimary else BorderHairline,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                isGridMode = false
                                selectedChannel = cam
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cam,
                            color = if (selected) BgObsidian else TextMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            // Feed area (Single or 2x2 Grid)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (isGridMode) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MonitorTile(
                                label = channels[0],
                                online = true,
                                modifier = Modifier.weight(1f).fillMaxSize(),
                                onClick = {
                                    selectedChannel = channels[0]
                                    isGridMode = false
                                }
                            )
                            MonitorTile(
                                label = channels[1],
                                online = false,
                                modifier = Modifier.weight(1f).fillMaxSize(),
                                onClick = {
                                    selectedChannel = channels[1]
                                    isGridMode = false
                                }
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MonitorTile(
                                label = channels[2],
                                online = false,
                                modifier = Modifier.weight(1f).fillMaxSize(),
                                onClick = {
                                    selectedChannel = channels[2]
                                    isGridMode = false
                                }
                            )
                            MonitorTile(
                                label = channels[3],
                                online = false,
                                modifier = Modifier.weight(1f).fillMaxSize(),
                                onClick = {
                                    selectedChannel = channels[3]
                                    isGridMode = false
                                }
                            )
                        }
                    }
                } else {
                    ViewfinderFrame(
                        modifier = Modifier.fillMaxSize(),
                        isActive = true,
                        centerLabel = selectedChannel,
                        centerSub = "MENUNGGU STREAM DARI KAMERA",
                        topLeftTag = "$selectedChannel · HD",
                        topRightTag = if (audioMuted) "MUTE" else "AUDIO"
                    )
                }

                if (snapshotFlash) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.22f))
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Bottom control bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfacePanel)
                    .border(1.dp, BorderHairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockAction(
                    label = if (audioMuted) "Bisu" else "Suara",
                    active = !audioMuted,
                    onClick = { audioMuted = !audioMuted }
                ) {
                    SpeakerIcon(
                        color = if (!audioMuted) BgObsidian else TextPrimary,
                        muted = audioMuted,
                        size = 18.dp
                    )
                }

                DockAction(
                    label = "Simpan",
                    active = snapshotFlash,
                    onClick = { snapshotFlash = true }
                ) {
                    SnapshotIcon(
                        color = if (snapshotFlash) BgObsidian else TextPrimary,
                        size = 18.dp
                    )
                }

                DockAction(
                    label = if (isRecording) "Stop" else "Rekam",
                    active = isRecording,
                    activeBg = SignalLive,
                    onClick = { isRecording = !isRecording }
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(if (isRecording) RoundedCornerShape(2.dp) else CircleShape)
                            .background(if (isRecording) Color.White else SignalLive)
                    )
                }

                DockAction(
                    label = if (isGridMode) "Fokus" else "Grid",
                    active = isGridMode,
                    onClick = { isGridMode = !isGridMode }
                ) {
                    GridIcon(color = if (isGridMode) BgObsidian else TextPrimary, size = 18.dp)
                }
            }
        }
    }
}

@Composable
private fun MonitorTile(
    label: String,
    online: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(SurfacePanel)
            .border(1.dp, BorderHairline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (online) SignalOnline else TextMuted)
            )
            Text(
                text = label,
                color = if (online) TextPrimary else TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            )
        }
        Text(
            text = if (online) "SIAGA" else "OFFLINE",
            color = TextMuted,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.Center)
        )
    }
}

// ==================== SHARED COMPONENTS ====================

@Composable
private fun ViewfinderFrame(
    modifier: Modifier = Modifier,
    isActive: Boolean,
    centerLabel: String,
    centerSub: String,
    topLeftTag: String? = null,
    topRightTag: String? = null
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0E1014))
            .border(1.dp, BorderHairline, RoundedCornerShape(14.dp))
    ) {
        // Minimal corner L-brackets
        Canvas(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            val len = 18.dp.toPx()
            val stroke = 1.5.dp.toPx()
            val c = if (isActive) Color(0xFF3E4552) else Color(0xFF262A31)

            // Top-left
            drawLine(c, Offset(0f, 0f), Offset(len, 0f), stroke)
            drawLine(c, Offset(0f, 0f), Offset(0f, len), stroke)
            // Top-right
            drawLine(c, Offset(size.width, 0f), Offset(size.width - len, 0f), stroke)
            drawLine(c, Offset(size.width, 0f), Offset(size.width, len), stroke)
            // Bottom-left
            drawLine(c, Offset(0f, size.height), Offset(len, size.height), stroke)
            drawLine(c, Offset(0f, size.height), Offset(0f, size.height - len), stroke)
            // Bottom-right
            drawLine(c, Offset(size.width, size.height), Offset(size.width - len, size.height), stroke)
            drawLine(c, Offset(size.width, size.height), Offset(size.width, size.height - len), stroke)

            // Subtle center crosshair
            val cx = size.width / 2f
            val cy = size.height / 2f
            val cross = 8.dp.toPx()
            drawLine(c.copy(alpha = 0.45f), Offset(cx - cross, cy), Offset(cx + cross, cy), 1.dp.toPx())
            drawLine(c.copy(alpha = 0.45f), Offset(cx, cy - cross), Offset(cx, cy + cross), 1.dp.toPx())
        }

        if (topLeftTag != null) {
            Text(
                text = topLeftTag,
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            )
        }
        if (topRightTag != null) {
            Text(
                text = topRightTag,
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center).padding(top = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = centerLabel,
                color = TextPrimary.copy(alpha = 0.72f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = centerSub,
                color = TextMuted,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.6.sp
            )
        }
    }
}

@Composable
private fun StatusBadge(label: String, dotColor: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(SurfacePanel)
            .border(1.dp, BorderHairline, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.6.sp
        )
    }
}

@Composable
private fun IconPillButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(SurfacePanel)
            .border(1.dp, BorderHairline, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun DockAction(
    label: String,
    active: Boolean = false,
    activeBg: Color = TextPrimary,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (active) activeBg else SurfaceElevated)
                .border(1.dp, if (active) activeBg else BorderHairline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = if (active) TextPrimary else TextMuted,
            fontSize = 10.sp
        )
    }
}

// ==================== CRISP GEOMETRIC VECTOR ICONS ====================

@Composable
private fun CameraLensIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.toPx() * 0.08f, size.toPx() * 0.24f),
            size = Size(size.toPx() * 0.62f, size.toPx() * 0.52f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val p = Path().apply {
            moveTo(size.toPx() * 0.70f, size.toPx() * 0.42f)
            lineTo(size.toPx() * 0.92f, size.toPx() * 0.30f)
            lineTo(size.toPx() * 0.92f, size.toPx() * 0.70f)
            lineTo(size.toPx() * 0.70f, size.toPx() * 0.58f)
        }
        drawPath(p, color = color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun MonitorIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        val s = size.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(s * 0.10f, s * 0.18f),
            size = Size(s * 0.80f, s * 0.54f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(sw)
        )
        drawLine(color, Offset(s * 0.50f, s * 0.72f), Offset(s * 0.50f, s * 0.84f), sw, StrokeCap.Round)
        drawLine(color, Offset(s * 0.32f, s * 0.84f), Offset(s * 0.68f, s * 0.84f), sw, StrokeCap.Round)
    }
}

@Composable
private fun BackIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.8.dp.toPx()
        val s = size.toPx()
        val p = Path().apply {
            moveTo(s * 0.65f, s * 0.20f)
            lineTo(s * 0.35f, s * 0.50f)
            lineTo(s * 0.65f, s * 0.80f)
        }
        drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun ChevronRightIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        val s = size.toPx()
        val p = Path().apply {
            moveTo(s * 0.35f, s * 0.20f)
            lineTo(s * 0.65f, s * 0.50f)
            lineTo(s * 0.35f, s * 0.80f)
        }
        drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun FlipIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        val s = size.toPx()
        drawCircle(color, radius = s * 0.34f, style = Stroke(sw))
        drawLine(color, Offset(s * 0.50f, s * 0.16f), Offset(s * 0.50f, s * 0.34f), sw, StrokeCap.Round)
        drawLine(color, Offset(s * 0.50f, s * 0.66f), Offset(s * 0.50f, s * 0.84f), sw, StrokeCap.Round)
    }
}

@Composable
private fun FlashIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val s = size.toPx()
        val p = Path().apply {
            moveTo(s * 0.58f, s * 0.10f)
            lineTo(s * 0.26f, s * 0.54f)
            lineTo(s * 0.50f, s * 0.54f)
            lineTo(s * 0.42f, s * 0.90f)
            lineTo(s * 0.74f, s * 0.46f)
            lineTo(s * 0.50f, s * 0.46f)
            close()
        }
        drawPath(p, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun MicIcon(color: Color, muted: Boolean, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        val s = size.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(s * 0.36f, s * 0.14f),
            size = Size(s * 0.28f, s * 0.42f),
            cornerRadius = CornerRadius(s * 0.14f, s * 0.14f),
            style = Stroke(sw)
        )
        drawLine(color, Offset(s * 0.50f, s * 0.68f), Offset(s * 0.50f, s * 0.86f), sw, StrokeCap.Round)
        drawLine(color, Offset(s * 0.34f, s * 0.86f), Offset(s * 0.66f, s * 0.86f), sw, StrokeCap.Round)
        if (muted) {
            drawLine(color, Offset(s * 0.20f, s * 0.20f), Offset(s * 0.80f, s * 0.80f), sw, StrokeCap.Round)
        }
    }
}

@Composable
private fun MoonIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        val s = size.toPx()
        drawCircle(color, radius = s * 0.30f, style = Stroke(sw))
        drawLine(color, Offset(s * 0.22f, s * 0.78f), Offset(s * 0.78f, s * 0.22f), sw, StrokeCap.Round)
    }
}

@Composable
private fun SpeakerIcon(color: Color, muted: Boolean, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        val s = size.toPx()
        val p = Path().apply {
            moveTo(s * 0.18f, s * 0.38f)
            lineTo(s * 0.38f, s * 0.38f)
            lineTo(s * 0.60f, s * 0.20f)
            lineTo(s * 0.60f, s * 0.80f)
            lineTo(s * 0.38f, s * 0.62f)
            lineTo(s * 0.18f, s * 0.62f)
            close()
        }
        drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (muted) {
            drawLine(color, Offset(s * 0.70f, s * 0.38f), Offset(s * 0.90f, s * 0.62f), sw, StrokeCap.Round)
            drawLine(color, Offset(s * 0.90f, s * 0.38f), Offset(s * 0.70f, s * 0.62f), sw, StrokeCap.Round)
        } else {
            drawLine(color, Offset(s * 0.74f, s * 0.34f), Offset(s * 0.74f, s * 0.66f), sw, StrokeCap.Round)
            drawLine(color, Offset(s * 0.86f, s * 0.24f), Offset(s * 0.86f, s * 0.76f), sw, StrokeCap.Round)
        }
    }
}

@Composable
private fun SnapshotIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.6.dp.toPx()
        val s = size.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(s * 0.12f, s * 0.24f),
            size = Size(s * 0.76f, s * 0.54f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(sw)
        )
        drawCircle(color, radius = s * 0.14f, style = Stroke(sw))
    }
}

@Composable
private fun GridIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val sw = 1.5.dp.toPx()
        val s = size.toPx()
        val box = s * 0.32f
        val gap = s * 0.12f
        val pad = (s - box * 2f - gap) / 2f
        drawRect(color, Offset(pad, pad), Size(box, box), style = Stroke(sw))
        drawRect(color, Offset(pad + box + gap, pad), Size(box, box), style = Stroke(sw))
        drawRect(color, Offset(pad, pad + box + gap), Size(box, box), style = Stroke(sw))
        drawRect(color, Offset(pad + box + gap, pad + box + gap), Size(box, box), style = Stroke(sw))
    }
}
