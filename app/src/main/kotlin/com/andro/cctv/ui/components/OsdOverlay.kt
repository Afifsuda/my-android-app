package com.andro.cctv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andro.cctv.ui.theme.StatusAlert
import com.andro.cctv.ui.theme.StatusLive
import com.andro.cctv.ui.theme.StatusTorch
import com.andro.cctv.ui.theme.StatusWarn
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val OsdBg = Color(0xA60E0E0E)
private val OsdBorder = Color(0x38FFFFFF)
private val OsdText = Color(0xFFEDEDED)

@Composable
fun OsdOverlay(
    statusLabel: String,
    isLive: Boolean,
    isAlert: Boolean = false,
    roomLabel: String,
    fps: Int = 0,
    kbps: Int = 0,
    viewerCount: Int? = null,
    torchOn: Boolean = false,
    pttActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    var clockText by remember { mutableStateOf(formatOsdTime()) }

    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatOsdTime()
            delay(1000L)
        }
    }

    val dotColor = when {
        isAlert -> StatusAlert
        isLive -> StatusLive
        else -> StatusWarn
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(10.dp)
    ) {
        // Top row: DVR timestamp (left) and connection/metrics badge (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OsdPill {
                Text(
                    text = clockText,
                    color = OsdText,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }

            OsdPill {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(5.dp))
                val metricSuffix = buildString {
                    if (fps > 0) append(" • ${fps} FPS")
                    if (kbps > 0) append(" • ${kbps} kbps")
                    if (viewerCount != null) append(" • ${viewerCount} VIEW")
                }
                Text(
                    text = statusLabel + metricSuffix,
                    color = OsdText,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }

        // Bottom-left active hardware tags
        Row(
            modifier = Modifier.align(Alignment.BottomStart),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (torchOn) {
                OsdPill {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(StatusTorch)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "FLASH ON",
                        color = StatusTorch,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (pttActive) {
                OsdPill {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(StatusAlert)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "PTT MIC",
                        color = StatusAlert,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Bottom-right room label (classic DVR/NVR OSD corner)
        OsdPill(modifier = Modifier.align(Alignment.BottomEnd)) {
            Text(
                text = roomLabel.uppercase(Locale.getDefault()).ifBlank { "CAM 01" },
                color = OsdText,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun OsdPill(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(OsdBg, RoundedCornerShape(6.dp))
            .border(0.8.dp, OsdBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        content()
    }
}

private fun formatOsdTime(): String {
    val sdf = SimpleDateFormat("MM-dd-yyyy EEE HH:mm:ss", Locale.US)
    return sdf.format(Date()).uppercase(Locale.US)
}
