package com.cctv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctv.app.ui.theme.CctvTheme
import com.cctv.app.ui.theme.Graphite
import com.cctv.app.ui.theme.HairlineActive
import com.cctv.app.ui.theme.HairlineBorder
import com.cctv.app.ui.theme.Obsidian
import com.cctv.app.ui.theme.SignalAmber
import com.cctv.app.ui.theme.SignalAmberDim
import com.cctv.app.ui.theme.SignalGreen
import com.cctv.app.ui.theme.SignalGreenDim
import com.cctv.app.ui.theme.SignalRed
import com.cctv.app.ui.theme.SignalRedDim
import com.cctv.app.ui.theme.SlatePanel
import com.cctv.app.ui.theme.TextMuted
import com.cctv.app.ui.theme.TextPrimary
import com.cctv.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CctvTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Obsidian) {
                    CctvApp()
                }
            }
        }
    }
}

private enum class AppRole { SELECT, CAMERA_TX, MONITOR_RX }

private data class CameraFeed(
    val id: String,
    val label: String,
    val online: Boolean,
    val fps: String,
    val bitrate: String
)

private val DefaultFeeds = listOf(
    CameraFeed("CAM-01", "DEPAN", true, "24 FPS", "1.4 Mbps"),
    CameraFeed("CAM-02", "RUANG TAMU", true, "20 FPS", "980 Kbps"),
    CameraFeed("CAM-03", "GARASI", false, "-- FPS", "OFFLINE"),
    CameraFeed("CAM-04", "BELAKANG", true, "15 FPS", "720 Kbps")
)

@Composable
private fun CctvApp() {
    var role by remember { mutableStateOf(AppRole.SELECT) }
    var channelCode by remember { mutableStateOf("UNIT-01") }

    when (role) {
        AppRole.SELECT -> RoleSelectScreen(
            channelCode = channelCode,
            onChannelCodeChange = { next ->
                channelCode = next.uppercase(Locale.US).filter { it.isLetterOrDigit() || it == '-' }.take(12)
            },
            onSelectCamera = { role = AppRole.CAMERA_TX },
            onSelectMonitor = { role = AppRole.MONITOR_RX }
        )
        AppRole.CAMERA_TX -> CameraNodeScreen(channelCode.ifBlank { "UNIT-01" }) { role = AppRole.SELECT }
        AppRole.MONITOR_RX -> MonitorScreen(channelCode.ifBlank { "UNIT-01" }) { role = AppRole.SELECT }
    }
}

@Composable
private fun RoleSelectScreen(
    channelCode: String,
    onChannelCodeChange: (String) -> Unit,
    onSelectCamera: () -> Unit,
    onSelectMonitor: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(SignalGreen))
                    Spacer(Modifier.width(8.dp))
                    Text("NODE CCTV", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, letterSpacing = 1.6.sp)
                }
                Text("LOKAL / READY", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp)
            }

            Spacer(Modifier.height(28.dp))
            Text("Pilih peran perangkat", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            Spacer(Modifier.height(6.dp))
            Text("Satu HP jadi pemancar kamera (TX), HP lain jadi layar pemantau (RX).", color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Graphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text("KODE KANAL", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace, letterSpacing = 1.2.sp)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    BasicTextField(
                        value = channelCode,
                        onValueChange = onChannelCodeChange,
                        singleLine = true,
                        cursorBrush = SolidColor(SignalGreen),
                        textStyle = TextStyle(color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
                        modifier = Modifier.weight(1f)
                    )
                    Text("SINKRON", color = SignalGreen, fontSize = 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp)
                }
            }

            Spacer(Modifier.height(20.dp))
            RoleOptionCard("TX", SignalRed, SignalRedDim, "Kamera (Pengirim)", "Tampilan lensa, lampu kilat, kunci layar gelap hemat daya.", { CameraLensIcon(TextPrimary, Modifier.size(22.dp)) }, onSelectCamera)
            Spacer(Modifier.height(12.dp))
            RoleOptionCard("RX", SignalGreen, SignalGreenDim, "Pemantau (Penerima)", "Pantau 1 kanal penuh atau kisi 2x2 dengan kontrol rekam cepat.", { MonitorGridIcon(TextPrimary, Modifier.size(22.dp)) }, onSelectMonitor)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                .background(Graphite, RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("MODE UI PROTOTYPE", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 0.8.sp)
            Text("SIAP HUBUNGKAN CAMERAX", color = TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 0.6.sp)
        }
    }
}

@Composable
private fun RoleOptionCard(
    tag: String,
    tagColor: Color,
    tagBg: Color,
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Graphite)
            .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SlatePanel)
                .border(1.dp, HairlineActive, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) { icon() }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(tagBg).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(tag, color = tagColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(8.dp))
        ChevronRightIcon(TextMuted, Modifier.size(16.dp))
    }
}

@Composable
private fun CameraNodeScreen(channelCode: String, onBack: () -> Unit) {
    var isLive by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var useFrontLens by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var micMuted by remember { mutableStateOf(false) }
    var stealthBlackout by remember { mutableStateOf(false) }
    val clockText = rememberClockText()

    LaunchedEffect(isLive) {
        if (!isLive) elapsedSec = 0 else while (true) { delay(1000L); elapsedSec += 1 }
    }

    Box(modifier = Modifier.fillMaxSize().background(Obsidian)) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HardwareIconButton(onClick = onBack, active = false) { BackArrowIcon(TextPrimary, Modifier.size(16.dp)) }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("TX / $channelCode", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                        Text(if (useFrontLens) "LENSA DEPAN" else "LENSA BELAKANG", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
                StatusPill(
                    text = if (isLive) "LIVE  ${formatTimer(elapsedSec)}" else "STANDBY",
                    dotColor = if (isLive) SignalRed else SignalAmber,
                    bgColor = if (isLive) SignalRedDim else SignalAmberDim,
                    textColor = if (isLive) SignalRed else SignalAmber
                )
            }

            Spacer(Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF060708))
                    .border(1.dp, if (isLive) SignalRed.copy(alpha = 0.5f) else HairlineBorder, RoundedCornerShape(8.dp))
            ) {
                ViewfinderReticle(Modifier.fillMaxSize(), if (isLive) SignalRed.copy(alpha = 0.7f) else TextMuted.copy(alpha = 0.6f))
                Column(modifier = Modifier.align(Alignment.TopStart).padding(14.dp)) {
                    Text("CAM-01", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text(if (isLive) "1080P  24 FPS  1.4 Mbps" else "PRATINJAU SIAGA", color = TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
                Text(clockText, color = TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.TopEnd).padding(14.dp))
                Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (isLive) "MENGIRIM SIARAN" else "VIEWFINDER KAMERA", color = TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.4.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(if (torchOn) "LAMPU KILAT AKTIF" else "SLOT CAMERAX PREVIEW", color = if (torchOn) SignalAmber else TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
                Text(if (micMuted) "MIC: BISU" else "MIC: AKTIF", color = if (micMuted) SignalAmber else TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.BottomStart).padding(14.dp))
                Text("LAYAR GELAP ->", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp))
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Graphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ControlButton("LENSA", useFrontLens, onClick = { useFrontLens = !useFrontLens }) { FlipLensIcon(if (useFrontLens) SignalGreen else TextPrimary, Modifier.size(18.dp)) }
                ControlButton("LAMPU", torchOn, SignalAmber, onClick = { torchOn = !torchOn }) { TorchIcon(if (torchOn) SignalAmber else TextPrimary, Modifier.size(18.dp)) }
                Box(
                    modifier = Modifier.size(58.dp).clip(CircleShape).border(2.dp, if (isLive) SignalRed else HairlineActive, CircleShape).clickable { isLive = !isLive },
                    contentAlignment = Alignment.Center
                ) {
                    Box(modifier = Modifier.size(if (isLive) 22.dp else 44.dp).clip(if (isLive) RoundedCornerShape(5.dp) else CircleShape).background(if (isLive) SignalRed else TextPrimary))
                }
                ControlButton("MIC", micMuted, SignalAmber, onClick = { micMuted = !micMuted }) { MicIcon(if (micMuted) SignalAmber else TextPrimary, micMuted, Modifier.size(18.dp)) }
                ControlButton("GELAP", stealthBlackout, onClick = { stealthBlackout = true }) { StealthEyeIcon(TextPrimary, Modifier.size(18.dp)) }
            }
        }

        if (stealthBlackout) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures(onDoubleTap = { stealthBlackout = false }) },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (isLive) SignalRed.copy(alpha = 0.7f) else TextMuted.copy(alpha = 0.4f)))
                    Spacer(Modifier.height(10.dp))
                    Text(if (isLive) "TX AKTIF  ${formatTimer(elapsedSec)}" else "MODE HEMAT LAYAR", color = TextMuted.copy(alpha = 0.55f), fontSize = 11.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Ketuk 2x untuk buka layar", color = TextMuted.copy(alpha = 0.4f), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun MonitorScreen(channelCode: String, onBack: () -> Unit) {
    var gridMode by remember { mutableStateOf(false) }
    var selectedFeedIndex by remember { mutableIntStateOf(0) }
    var audioMuted by remember { mutableStateOf(true) }
    var isRecording by remember { mutableStateOf(false) }
    var recordSec by remember { mutableIntStateOf(0) }
    var snapshotFlash by remember { mutableStateOf(false) }
    val clockText = rememberClockText()

    val flashAlpha by animateFloatAsState(if (snapshotFlash) 0.55f else 0f, tween(120), label = "snapshotFlash")
    LaunchedEffect(snapshotFlash) { if (snapshotFlash) { delay(140L); snapshotFlash = false } }
    LaunchedEffect(isRecording) { if (!isRecording) recordSec = 0 else while (true) { delay(1000L); recordSec += 1 } }

    val feeds = DefaultFeeds
    val selectedFeed = feeds[selectedFeedIndex]
    val onlineCount = feeds.count { it.online }

    Box(modifier = Modifier.fillMaxSize().background(Obsidian)) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HardwareIconButton(onClick = onBack, active = false) { BackArrowIcon(TextPrimary, Modifier.size(16.dp)) }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("RX / $channelCode", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                        Text("$onlineCount/${feeds.size} KAMERA AKTIF", color = SignalGreen, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isRecording) {
                        StatusPill("REC ${formatTimer(recordSec)}", SignalRed, SignalRedDim, SignalRed)
                        Spacer(Modifier.width(8.dp))
                    }
                    HardwareIconButton(onClick = { gridMode = !gridMode }, active = gridMode) {
                        if (gridMode) SingleFrameIcon(SignalGreen, Modifier.size(16.dp)) else MonitorGridIcon(TextPrimary, Modifier.size(16.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                feeds.forEachIndexed { idx, feed ->
                    val isSelected = idx == selectedFeedIndex && !gridMode
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) SlatePanel else Graphite)
                            .border(1.dp, if (isSelected) HairlineActive else HairlineBorder, RoundedCornerShape(6.dp))
                            .clickable { selectedFeedIndex = idx; gridMode = false }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (feed.online) SignalGreen else TextMuted))
                        Spacer(Modifier.width(5.dp))
                        Text(feed.id.removePrefix("CAM-"), color = if (feed.online) TextPrimary else TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                if (gridMode) {
                    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MonitorViewport(feeds[0], clockText, true, Modifier.weight(1f).fillMaxSize().clickable { selectedFeedIndex = 0; gridMode = false })
                            MonitorViewport(feeds[1], clockText, true, Modifier.weight(1f).fillMaxSize().clickable { selectedFeedIndex = 1; gridMode = false })
                        }
                        Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MonitorViewport(feeds[2], clockText, true, Modifier.weight(1f).fillMaxSize().clickable { selectedFeedIndex = 2; gridMode = false })
                            MonitorViewport(feeds[3], clockText, true, Modifier.weight(1f).fillMaxSize().clickable { selectedFeedIndex = 3; gridMode = false })
                        }
                    }
                } else {
                    MonitorViewport(selectedFeed, clockText, false, Modifier.fillMaxSize())
                }
                if (flashAlpha > 0f) {
                    Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).alpha(flashAlpha).background(Color.White))
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Graphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ControlButton(if (audioMuted) "BISU" else "SUARA", !audioMuted, onClick = { audioMuted = !audioMuted }) { SpeakerIcon(if (audioMuted) TextSecondary else SignalGreen, audioMuted, Modifier.size(18.dp)) }
                ControlButton("FOTO", false, onClick = { snapshotFlash = true }) { SnapshotIcon(TextPrimary, Modifier.size(18.dp)) }
                ControlButton(if (isRecording) "STOP" else "REKAM", isRecording, SignalRed, onClick = { isRecording = !isRecording }) {
                    Box(modifier = Modifier.size(18.dp).clip(CircleShape).border(1.6.dp, if (isRecording) SignalRed else TextPrimary, CircleShape), contentAlignment = Alignment.Center) {
                        Box(modifier = Modifier.size(if (isRecording) 8.dp else 10.dp).clip(if (isRecording) RoundedCornerShape(2.dp) else CircleShape).background(SignalRed))
                    }
                }
                ControlButton(if (gridMode) "1 LAYAR" else "KISI 2x2", gridMode, onClick = { gridMode = !gridMode }) {
                    if (gridMode) SingleFrameIcon(SignalGreen, Modifier.size(18.dp)) else MonitorGridIcon(TextPrimary, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun MonitorViewport(feed: CameraFeed, clockText: String, compact: Boolean, modifier: Modifier = Modifier) {
    val borderColor = if (feed.online) HairlineBorder else SignalRed.copy(alpha = 0.25f)
    Box(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF060708)).border(1.dp, borderColor, RoundedCornerShape(8.dp))) {
        if (feed.online) ViewfinderReticle(Modifier.fillMaxSize(), TextMuted.copy(alpha = 0.4f), if (compact) 12.dp else 20.dp)
        Row(modifier = Modifier.align(Alignment.TopStart).padding(if (compact) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(if (compact) 5.dp else 6.dp).clip(CircleShape).background(if (feed.online) SignalGreen else SignalRed))
            Spacer(Modifier.width(5.dp))
            Text(if (compact) feed.id else "${feed.id}  ${feed.label}", color = if (feed.online) TextPrimary else TextMuted, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
        }
        if (!compact) Text(clockText, color = TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp))
        Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (feed.online) "SINYAL TERHUBUNG" else "TIDAK ADA SINYAL", color = if (feed.online) TextSecondary else SignalRed.copy(alpha = 0.75f), fontSize = if (compact) 9.sp else 11.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp)
            if (!compact) {
                Spacer(Modifier.height(4.dp))
                Text(if (feed.online) "Ketuk kisi 2x2 untuk lihat semua kamera" else "Periksa daya & kode kanal perangkat TX", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }
        }
        Row(modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(if (compact) 8.dp else 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(feed.fps, color = TextMuted, fontSize = if (compact) 9.sp else 10.sp, fontFamily = FontFamily.Monospace)
            Text(feed.bitrate, color = if (feed.online) TextSecondary else TextMuted, fontSize = if (compact) 9.sp else 10.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun StatusPill(text: String, dotColor: Color, bgColor: Color, textColor: Color) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(bgColor).border(1.dp, dotColor.copy(alpha = 0.35f), RoundedCornerShape(6.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(6.dp))
        Text(text, color = textColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun HardwareIconButton(onClick: () -> Unit, active: Boolean, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(if (active) SlatePanel else Graphite).border(1.dp, if (active) SignalGreen.copy(alpha = 0.5f) else HairlineBorder, RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun ControlButton(label: String, active: Boolean, activeColor: Color = SignalGreen, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        Spacer(Modifier.height(5.dp))
        Text(label, color = if (active) activeColor else TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, letterSpacing = 0.7.sp)
    }
}

@Composable
private fun ViewfinderReticle(modifier: Modifier = Modifier, accent: Color, bracketLength: Dp = 20.dp) {
    Canvas(modifier = modifier) {
        val stroke = 1.6.dp.toPx()
        val pad = 16.dp.toPx()
        val len = bracketLength.toPx()
        val w = size.width
        val h = size.height
        drawLine(accent, Offset(pad, pad), Offset(pad + len, pad), stroke)
        drawLine(accent, Offset(pad, pad), Offset(pad, pad + len), stroke)
        drawLine(accent, Offset(w - pad, pad), Offset(w - pad - len, pad), stroke)
        drawLine(accent, Offset(w - pad, pad), Offset(w - pad, pad + len), stroke)
        drawLine(accent, Offset(pad, h - pad), Offset(pad + len, h - pad), stroke)
        drawLine(accent, Offset(pad, h - pad), Offset(pad, h - pad - len), stroke)
        drawLine(accent, Offset(w - pad, h - pad), Offset(w - pad - len, h - pad), stroke)
        drawLine(accent, Offset(w - pad, h - pad), Offset(w - pad, h - pad - len), stroke)
        val cx = w / 2f
        val cy = h / 2f
        val ch = 6.dp.toPx()
        val chColor = accent.copy(alpha = accent.alpha * 0.45f)
        drawLine(chColor, Offset(cx - ch, cy), Offset(cx + ch, cy), 1.dp.toPx())
        drawLine(chColor, Offset(cx, cy - ch), Offset(cx, cy + ch), 1.dp.toPx())
    }
}

@Composable
private fun CameraLensIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.8.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.1f, size.height * 0.24f), Size(size.width * 0.8f, size.height * 0.56f), CornerRadius(3.dp.toPx()), style = Stroke(s))
        drawCircle(color, size.minDimension * 0.17f, Offset(size.width * 0.5f, size.height * 0.52f), style = Stroke(s))
        drawLine(color, Offset(size.width * 0.34f, size.height * 0.24f), Offset(size.width * 0.42f, size.height * 0.15f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.42f, size.height * 0.15f), Offset(size.width * 0.58f, size.height * 0.15f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.58f, size.height * 0.15f), Offset(size.width * 0.66f, size.height * 0.24f), s, StrokeCap.Round)
    }
}

@Composable
private fun MonitorGridIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.6.dp.toPx()
        val gap = size.width * 0.12f
        val cell = (size.width - gap) / 2f
        val r = CornerRadius(2.dp.toPx())
        drawRoundRect(color, Offset(0f, 0f), Size(cell, cell), r, style = Stroke(s))
        drawRoundRect(color, Offset(cell + gap, 0f), Size(cell, cell), r, style = Stroke(s))
        drawRoundRect(color, Offset(0f, cell + gap), Size(cell, cell), r, style = Stroke(s))
        drawRoundRect(color, Offset(cell + gap, cell + gap), Size(cell, cell), r, style = Stroke(s))
    }
}

@Composable
private fun SingleFrameIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.6.dp.toPx()
        drawRoundRect(color, Offset(1.dp.toPx(), 2.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 4.dp.toPx()), CornerRadius(2.5.dp.toPx()), style = Stroke(s))
    }
}

@Composable
private fun BackArrowIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.8.dp.toPx()
        drawLine(color, Offset(size.width * 0.65f, size.height * 0.2f), Offset(size.width * 0.3f, size.height * 0.5f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.3f, size.height * 0.5f), Offset(size.width * 0.65f, size.height * 0.8f), s, StrokeCap.Round)
    }
}

@Composable
private fun ChevronRightIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.8.dp.toPx()
        drawLine(color, Offset(size.width * 0.35f, size.height * 0.2f), Offset(size.width * 0.7f, size.height * 0.5f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.7f, size.height * 0.5f), Offset(size.width * 0.35f, size.height * 0.8f), s, StrokeCap.Round)
    }
}

@Composable
private fun FlipLensIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawArc(color, 200f, 140f, false, style = Stroke(s, cap = StrokeCap.Round))
        drawArc(color, 20f, 140f, false, style = Stroke(s, cap = StrokeCap.Round))
        drawCircle(color, 2.dp.toPx(), Offset(size.width / 2f, size.height / 2f))
    }
}

@Composable
private fun TorchIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.34f, size.height * 0.42f), Size(size.width * 0.32f, size.height * 0.46f), CornerRadius(2.dp.toPx()), style = Stroke(s))
        drawLine(color, Offset(size.width * 0.24f, size.height * 0.26f), Offset(size.width * 0.76f, size.height * 0.26f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.5f, size.height * 0.08f), Offset(size.width * 0.5f, size.height * 0.16f), s, StrokeCap.Round)
    }
}

@Composable
private fun MicIcon(color: Color, muted: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.34f, size.height * 0.12f), Size(size.width * 0.32f, size.height * 0.48f), CornerRadius(size.width * 0.16f), style = Stroke(s))
        drawArc(color, 0f, 180f, false, Offset(size.width * 0.22f, size.height * 0.36f), Size(size.width * 0.56f, size.height * 0.38f), style = Stroke(s, cap = StrokeCap.Round))
        drawLine(color, Offset(size.width * 0.5f, size.height * 0.74f), Offset(size.width * 0.5f, size.height * 0.9f), s, StrokeCap.Round)
        if (muted) drawLine(color, Offset(size.width * 0.15f, size.height * 0.85f), Offset(size.width * 0.85f, size.height * 0.15f), s, StrokeCap.Round)
    }
}

@Composable
private fun StealthEyeIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawArc(color, 200f, 140f, false, Offset(size.width * 0.08f, size.height * 0.28f), Size(size.width * 0.84f, size.height * 0.54f), style = Stroke(s, cap = StrokeCap.Round))
        drawArc(color, 20f, 140f, false, Offset(size.width * 0.08f, size.height * 0.18f), Size(size.width * 0.84f, size.height * 0.54f), style = Stroke(s, cap = StrokeCap.Round))
        drawLine(color, Offset(size.width * 0.16f, size.height * 0.84f), Offset(size.width * 0.84f, size.height * 0.16f), s, StrokeCap.Round)
    }
}

@Composable
private fun SpeakerIcon(color: Color, muted: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawRect(color, Offset(size.width * 0.16f, size.height * 0.36f), Size(size.width * 0.22f, size.height * 0.28f), style = Stroke(s))
        drawLine(color, Offset(size.width * 0.38f, size.height * 0.36f), Offset(size.width * 0.62f, size.height * 0.18f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.62f, size.height * 0.18f), Offset(size.width * 0.62f, size.height * 0.82f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.62f, size.height * 0.82f), Offset(size.width * 0.38f, size.height * 0.64f), s, StrokeCap.Round)
        if (muted) {
            drawLine(color, Offset(size.width * 0.72f, size.height * 0.36f), Offset(size.width * 0.92f, size.height * 0.64f), s, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.92f, size.height * 0.36f), Offset(size.width * 0.72f, size.height * 0.64f), s, StrokeCap.Round)
        } else {
            drawArc(color, -45f, 90f, false, Offset(size.width * 0.6f, size.height * 0.3f), Size(size.width * 0.28f, size.height * 0.4f), style = Stroke(s, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun SnapshotIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawRoundRect(color, Offset(size.width * 0.1f, size.height * 0.22f), Size(size.width * 0.8f, size.height * 0.56f), CornerRadius(2.5.dp.toPx()), style = Stroke(s))
        drawCircle(color, size.minDimension * 0.15f, Offset(size.width * 0.5f, size.height * 0.5f), style = Stroke(s))
    }
}

@Composable
private fun rememberClockText(): String {
    var now by remember { mutableStateOf(currentClock()) }
    LaunchedEffect(Unit) { while (true) { now = currentClock(); delay(1000L) } }
    return now
}

private fun currentClock(): String = SimpleDateFormat("dd/MM  HH:mm:ss", Locale.US).format(Date())

private fun formatTimer(totalSec: Int): String =
    String.format(Locale.US, "%02d:%02d:%02d", totalSec / 3600, (totalSec % 3600) / 60, totalSec % 60)
