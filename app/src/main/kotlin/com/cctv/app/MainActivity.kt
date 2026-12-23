package com.cctv.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cctv.app.ui.theme.CctvTheme
import com.cctv.app.ui.theme.DimBlack
import com.cctv.app.ui.theme.FloatingSolid
import com.cctv.app.ui.theme.FloatingWhite
import com.cctv.app.ui.theme.HairlineLight
import com.cctv.app.ui.theme.InkMuted
import com.cctv.app.ui.theme.InkPrimary
import com.cctv.app.ui.theme.InkSecondary
import com.cctv.app.ui.theme.LiveRed
import com.cctv.app.ui.theme.ReadyGreen
import com.cctv.app.ui.theme.ViewportLight
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            CctvTheme {
                CctvScreen()
            }
        }
    }
}

private enum class ViewMode { CAMERA, MONITOR }

@Composable
private fun CctvScreen() {
    var mode by remember { mutableStateOf(ViewMode.CAMERA) }
    var channelCode by remember { mutableStateOf("KMR-01") }

    // Camera state (single phone, single camera)
    var isLive by remember { mutableStateOf(false) }
    var liveSeconds by remember { mutableIntStateOf(0) }
    var frontLens by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var micMuted by remember { mutableStateOf(false) }
    var screenDim by remember { mutableStateOf(false) }

    // Monitor state (single feed)
    var soundMuted by remember { mutableStateOf(true) }
    var isRecording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf(false) }

    val flashAlpha by animateFloatAsState(
        targetValue = if (flash) 0.7f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "flash"
    )

    LaunchedEffect(flash) {
        if (flash) {
            delay(130L)
            flash = false
        }
    }

    LaunchedEffect(isLive) {
        if (!isLive) liveSeconds = 0 else while (true) { delay(1000L); liveSeconds += 1 }
    }

    LaunchedEffect(isRecording) {
        if (!isRecording) recSeconds = 0 else while (true) { delay(1000L); recSeconds += 1 }
    }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val clock = rememberClock()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ViewportLight)
    ) {
        // Full-screen quiet viewport canvas (drop CameraX PreviewView or stream SurfaceView here)
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (mode == ViewMode.CAMERA) {
                CameraMinimalIcon(color = InkMuted.copy(alpha = 0.5f), modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (isLive) "Menyiarkan" else if (frontLens) "Kamera depan" else "Kamera belakang",
                    color = InkSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            } else {
                MonitorMinimalIcon(color = InkMuted.copy(alpha = 0.5f), modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (isLive) "Menampilkan kamera" else "Menunggu siaran",
                    color = InkSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Top floating chrome
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = topInset + 14.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FloatingModeSwitch(
                mode = mode,
                onSelect = { next -> mode = next }
            )

            Spacer(Modifier.height(10.dp))

            // Secondary quiet pill: editable channel + live/clock status
            Row(
                modifier = Modifier
                    .shadow(elevation = 8.dp, shape = CircleShape, ambientColor = Color(0x1A000000), spotColor = Color(0x1A000000))
                    .clip(CircleShape)
                    .background(FloatingWhite)
                    .border(0.5.dp, HairlineLight, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val dotColor = when {
                    mode == ViewMode.CAMERA && isLive -> LiveRed
                    mode == ViewMode.MONITOR && isRecording -> LiveRed
                    isLive -> ReadyGreen
                    else -> InkMuted
                }
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = channelCode,
                    onValueChange = { next ->
                        channelCode = next.uppercase(Locale.US).filter { it.isLetterOrDigit() || it == '-' }.take(10)
                    },
                    singleLine = true,
                    cursorBrush = SolidColor(InkPrimary),
                    textStyle = TextStyle(
                        color = InkPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        letterSpacing = 0.6.sp
                    ),
                    modifier = Modifier.width(62.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(12.dp)
                        .background(HairlineLight)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        mode == ViewMode.CAMERA && isLive -> formatDuration(liveSeconds)
                        mode == ViewMode.MONITOR && isRecording -> "REC ${formatDuration(recSeconds)}"
                        else -> clock
                    },
                    color = if ((mode == ViewMode.CAMERA && isLive) || (mode == ViewMode.MONITOR && isRecording)) LiveRed else InkSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Bottom floating control dock
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 24.dp, start = 20.dp, end = 20.dp)
                .shadow(elevation = 14.dp, shape = CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
                .clip(CircleShape)
                .background(FloatingWhite)
                .border(0.5.dp, HairlineLight, CircleShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (mode == ViewMode.CAMERA) {
                FloatingIconCircle(active = torchOn, onClick = { torchOn = !torchOn }) {
                    FlashIcon(color = if (torchOn) FloatingSolid else InkPrimary, modifier = Modifier.size(19.dp))
                }
                FloatingIconCircle(active = micMuted, onClick = { micMuted = !micMuted }) {
                    MicIcon(
                        color = if (micMuted) FloatingSolid else InkPrimary,
                        muted = micMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }

                // Primary circular shutter / broadcast toggle
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(FloatingSolid)
                        .border(2.dp, if (isLive) LiveRed else InkPrimary, CircleShape)
                        .clickable { isLive = !isLive },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isLive) 20.dp else 44.dp)
                            .clip(if (isLive) RoundedCornerShape(5.dp) else CircleShape)
                            .background(if (isLive) LiveRed else InkPrimary)
                    )
                }

                FloatingIconCircle(active = frontLens, onClick = { frontLens = !frontLens }) {
                    FlipIcon(color = if (frontLens) FloatingSolid else InkPrimary, modifier = Modifier.size(19.dp))
                }
                FloatingIconCircle(active = false, onClick = { screenDim = true }) {
                    MoonIcon(color = InkPrimary, modifier = Modifier.size(19.dp))
                }
            } else {
                FloatingIconCircle(active = !soundMuted, onClick = { soundMuted = !soundMuted }) {
                    SpeakerIcon(
                        color = if (!soundMuted) FloatingSolid else InkPrimary,
                        muted = soundMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }

                // Snapshot trigger
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(InkPrimary)
                        .clickable { flash = true },
                    contentAlignment = Alignment.Center
                ) {
                    SnapshotIcon(color = FloatingSolid, modifier = Modifier.size(21.dp))
                }

                // Record toggle
                FloatingIconCircle(
                    active = isRecording,
                    activeBg = LiveRed,
                    onClick = { isRecording = !isRecording }
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isRecording) 14.dp else 14.dp)
                            .clip(if (isRecording) RoundedCornerShape(3.dp) else CircleShape)
                            .background(if (isRecording) FloatingSolid else LiveRed)
                    )
                }
            }
        }

        // Snapshot flash overlay
        if (flashAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(flashAlpha)
                    .background(FloatingSolid)
            )
        }

        // Screen dim / stealth overlay (double-tap anywhere to restore)
        if (screenDim) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DimBlack)
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { screenDim = false })
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Ketuk 2x",
                    color = Color(0x55FFFFFF),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun FloatingModeSwitch(
    mode: ViewMode,
    onSelect: (ViewMode) -> Unit
) {
    Row(
        modifier = Modifier
            .shadow(elevation = 10.dp, shape = CircleShape, ambientColor = Color(0x1E000000), spotColor = Color(0x1E000000))
            .clip(CircleShape)
            .background(FloatingWhite)
            .border(0.5.dp, HairlineLight, CircleShape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ModeSegment(
            label = "Kamera",
            selected = mode == ViewMode.CAMERA,
            onClick = { onSelect(ViewMode.CAMERA) }
        )
        ModeSegment(
            label = "Pantau",
            selected = mode == ViewMode.MONITOR,
            onClick = { onSelect(ViewMode.MONITOR) }
        )
    }
}

@Composable
private fun ModeSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) InkPrimary else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) FloatingSolid else InkSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun FloatingIconCircle(
    active: Boolean,
    activeBg: Color = InkPrimary,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (active) activeBg else Color(0x0D000000))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

// -----------------------------------------------------------------------------
// CLEAN THIN-STROKE CANVAS ICONS
// -----------------------------------------------------------------------------

@Composable
private fun CameraMinimalIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.8.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.1f, size.height * 0.25f),
            size = Size(size.width * 0.8f, size.height * 0.56f),
            cornerRadius = CornerRadius(4.dp.toPx()),
            style = Stroke(s)
        )
        drawCircle(
            color = color,
            radius = size.minDimension * 0.17f,
            center = Offset(size.width * 0.5f, size.height * 0.53f),
            style = Stroke(s)
        )
    }
}

@Composable
private fun MonitorMinimalIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.8.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.1f, size.height * 0.2f),
            size = Size(size.width * 0.8f, size.height * 0.54f),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(s)
        )
        drawLine(color, Offset(size.width * 0.35f, size.height * 0.86f), Offset(size.width * 0.65f, size.height * 0.86f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.5f, size.height * 0.74f), Offset(size.width * 0.5f, size.height * 0.86f), s, StrokeCap.Round)
    }
}

@Composable
private fun FlashIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawLine(color, Offset(size.width * 0.58f, size.height * 0.12f), Offset(size.width * 0.26f, size.height * 0.54f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.26f, size.height * 0.54f), Offset(size.width * 0.52f, size.height * 0.54f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.52f, size.height * 0.54f), Offset(size.width * 0.42f, size.height * 0.88f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.42f, size.height * 0.88f), Offset(size.width * 0.74f, size.height * 0.46f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.74f, size.height * 0.46f), Offset(size.width * 0.48f, size.height * 0.46f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.48f, size.height * 0.46f), Offset(size.width * 0.58f, size.height * 0.12f), s, StrokeCap.Round)
    }
}

@Composable
private fun MicIcon(color: Color, muted: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.35f, size.height * 0.12f),
            size = Size(size.width * 0.3f, size.height * 0.46f),
            cornerRadius = CornerRadius(size.width * 0.15f),
            style = Stroke(s)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(size.width * 0.23f, size.height * 0.34f),
            size = Size(size.width * 0.54f, size.height * 0.38f),
            style = Stroke(s, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(size.width * 0.5f, size.height * 0.72f), Offset(size.width * 0.5f, size.height * 0.88f), s, StrokeCap.Round)
        if (muted) {
            drawLine(color, Offset(size.width * 0.18f, size.height * 0.82f), Offset(size.width * 0.82f, size.height * 0.18f), s, StrokeCap.Round)
        }
    }
}

@Composable
private fun FlipIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawArc(
            color = color,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(size.width * 0.16f, size.height * 0.16f),
            size = Size(size.width * 0.68f, size.height * 0.68f),
            style = Stroke(s, cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(size.width * 0.16f, size.height * 0.16f),
            size = Size(size.width * 0.68f, size.height * 0.68f),
            style = Stroke(s, cap = StrokeCap.Round)
        )
        drawCircle(color, 2.dp.toPx(), Offset(size.width / 2f, size.height / 2f))
    }
}

@Composable
private fun MoonIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawArc(
            color = color,
            startAngle = 60f,
            sweepAngle = 240f,
            useCenter = false,
            topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
            size = Size(size.width * 0.64f, size.height * 0.64f),
            style = Stroke(s, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun SpeakerIcon(color: Color, muted: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawRect(
            color = color,
            topLeft = Offset(size.width * 0.16f, size.height * 0.36f),
            size = Size(size.width * 0.22f, size.height * 0.28f),
            style = Stroke(s)
        )
        drawLine(color, Offset(size.width * 0.38f, size.height * 0.36f), Offset(size.width * 0.6f, size.height * 0.2f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.6f, size.height * 0.2f), Offset(size.width * 0.6f, size.height * 0.8f), s, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.6f, size.height * 0.8f), Offset(size.width * 0.38f, size.height * 0.64f), s, StrokeCap.Round)
        if (muted) {
            drawLine(color, Offset(size.width * 0.72f, size.height * 0.38f), Offset(size.width * 0.9f, size.height * 0.62f), s, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.9f, size.height * 0.38f), Offset(size.width * 0.72f, size.height * 0.62f), s, StrokeCap.Round)
        } else {
            drawArc(
                color = color,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(size.width * 0.58f, size.height * 0.3f),
                size = Size(size.width * 0.28f, size.height * 0.4f),
                style = Stroke(s, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun SnapshotIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = 1.7.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.1f, size.height * 0.24f),
            size = Size(size.width * 0.8f, size.height * 0.54f),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(s)
        )
        drawCircle(
            color = color,
            radius = size.minDimension * 0.15f,
            center = Offset(size.width * 0.5f, size.height * 0.51f),
            style = Stroke(s)
        )
    }
}

@Composable
private fun rememberClock(): String {
    var now by remember { mutableStateOf(currentTime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = currentTime()
            delay(1000L)
        }
    }
    return now
}

private fun currentTime(): String = SimpleDateFormat("HH:mm", Locale.US).format(Date())

private fun formatDuration(sec: Int): String {
    val m = sec / 60
    val s = sec % 60
    return String.format(Locale.US, "%02d:%02d", m, s)
}
