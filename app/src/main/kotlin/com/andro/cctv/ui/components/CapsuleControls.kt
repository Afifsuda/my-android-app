package com.andro.cctv.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andro.cctv.core.CctvRole
import com.andro.cctv.ui.theme.LocalCctvPalette
import com.andro.cctv.ui.theme.StatusAlert
import com.andro.cctv.ui.theme.StatusLive

enum class CctvIconType {
    CAMERA, MONITOR, FLASH, FLIP, MIC, SPEAKER, SPEAKER_OFF,
    SNAPSHOT, SCAN, SETTINGS, THEME, POWER, QUALITY,
    CLOSE, CHECK, FULLSCREEN, CONNECT
}

@Composable
fun CctvVectorIcon(
    type: CctvIconType,
    tint: Color,
    modifier: Modifier = Modifier.size(18.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)
        val stroke = Stroke(width = s * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (type) {
            CctvIconType.CAMERA -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.08f, h * 0.25f),
                    size = Size(w * 0.58f, h * 0.5f),
                    cornerRadius = CornerRadius(s * 0.12f, s * 0.12f),
                    style = stroke
                )
                val lens = Path().apply {
                    moveTo(w * 0.66f, h * 0.42f)
                    lineTo(w * 0.92f, h * 0.28f)
                    lineTo(w * 0.92f, h * 0.72f)
                    lineTo(w * 0.66f, h * 0.58f)
                    close()
                }
                drawPath(lens, tint, style = stroke)
            }
            CctvIconType.MONITOR -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.1f, h * 0.16f),
                    size = Size(w * 0.8f, h * 0.54f),
                    cornerRadius = CornerRadius(s * 0.1f, s * 0.1f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.5f, h * 0.7f), Offset(w * 0.5f, h * 0.86f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.3f, h * 0.86f), Offset(w * 0.7f, h * 0.86f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.FLASH -> {
                val p = Path().apply {
                    moveTo(w * 0.56f, h * 0.08f)
                    lineTo(w * 0.22f, h * 0.54f)
                    lineTo(w * 0.48f, h * 0.54f)
                    lineTo(w * 0.44f, h * 0.92f)
                    lineTo(w * 0.78f, h * 0.44f)
                    lineTo(w * 0.52f, h * 0.44f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            CctvIconType.FLIP -> {
                drawArc(
                    color = tint,
                    startAngle = 200f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.18f),
                    size = Size(w * 0.72f, h * 0.64f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 20f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.18f),
                    size = Size(w * 0.72f, h * 0.64f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.72f, h * 0.16f), Offset(w * 0.84f, h * 0.34f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.28f, h * 0.84f), Offset(w * 0.16f, h * 0.66f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.MIC -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.34f, h * 0.1f),
                    size = Size(w * 0.32f, h * 0.46f),
                    cornerRadius = CornerRadius(s * 0.16f, s * 0.16f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.22f, h * 0.28f),
                    size = Size(w * 0.56f, h * 0.42f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.5f, h * 0.7f), Offset(w * 0.5f, h * 0.88f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.34f, h * 0.88f), Offset(w * 0.66f, h * 0.88f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.SPEAKER -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.38f)
                    lineTo(w * 0.32f, h * 0.38f)
                    lineTo(w * 0.52f, h * 0.2f)
                    lineTo(w * 0.52f, h * 0.8f)
                    lineTo(w * 0.32f, h * 0.62f)
                    lineTo(w * 0.14f, h * 0.62f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawArc(
                    color = tint,
                    startAngle = -45f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.5f, h * 0.32f),
                    size = Size(w * 0.24f, h * 0.36f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = -50f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(w * 0.56f, h * 0.2f),
                    size = Size(w * 0.34f, h * 0.6f),
                    style = stroke
                )
            }
            CctvIconType.SPEAKER_OFF -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.38f)
                    lineTo(w * 0.32f, h * 0.38f)
                    lineTo(w * 0.52f, h * 0.2f)
                    lineTo(w * 0.52f, h * 0.8f)
                    lineTo(w * 0.32f, h * 0.62f)
                    lineTo(w * 0.14f, h * 0.62f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(w * 0.66f, h * 0.36f), Offset(w * 0.88f, h * 0.64f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.88f, h * 0.36f), Offset(w * 0.66f, h * 0.64f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.SNAPSHOT -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.1f, h * 0.26f),
                    size = Size(w * 0.8f, h * 0.56f),
                    cornerRadius = CornerRadius(s * 0.1f, s * 0.1f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.34f, h * 0.26f), Offset(w * 0.42f, h * 0.14f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.42f, h * 0.14f), Offset(w * 0.58f, h * 0.14f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.58f, h * 0.14f), Offset(w * 0.66f, h * 0.26f), stroke.width, StrokeCap.Round)
                drawCircle(tint, radius = s * 0.16f, center = Offset(w * 0.5f, h * 0.54f), style = stroke)
            }
            CctvIconType.SCAN -> {
                drawCircle(tint, radius = s * 0.26f, center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                drawLine(tint, Offset(w * 0.63f, h * 0.63f), Offset(w * 0.86f, h * 0.86f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.SETTINGS -> {
                drawCircle(tint, radius = s * 0.18f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
                drawCircle(tint, radius = s * 0.36f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(width = s * 0.08f))
                for (i in 0 until 4) {
                    val angle = i * 90f
                    if (angle == 0f) {
                        drawLine(tint, Offset(w * 0.5f, h * 0.06f), Offset(w * 0.5f, h * 0.18f), stroke.width, StrokeCap.Round)
                        drawLine(tint, Offset(w * 0.5f, h * 0.82f), Offset(w * 0.5f, h * 0.94f), stroke.width, StrokeCap.Round)
                    } else if (angle == 90f) {
                        drawLine(tint, Offset(w * 0.06f, h * 0.5f), Offset(w * 0.18f, h * 0.5f), stroke.width, StrokeCap.Round)
                        drawLine(tint, Offset(w * 0.82f, h * 0.5f), Offset(w * 0.94f, h * 0.5f), stroke.width, StrokeCap.Round)
                    }
                }
            }
            CctvIconType.THEME -> {
                drawArc(
                    color = tint,
                    startAngle = 40f,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.16f),
                    size = Size(w * 0.66f, h * 0.68f),
                    style = stroke
                )
                drawCircle(tint, radius = s * 0.12f, center = Offset(w * 0.52f, h * 0.5f))
            }
            CctvIconType.POWER -> {
                drawArc(
                    color = tint,
                    startAngle = -55f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.18f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.5f, h * 0.1f), Offset(w * 0.5f, h * 0.48f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.QUALITY -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.12f, h * 0.22f),
                    size = Size(w * 0.76f, h * 0.56f),
                    cornerRadius = CornerRadius(s * 0.12f, s * 0.12f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.28f, h * 0.58f), Offset(w * 0.44f, h * 0.42f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.44f, h * 0.42f), Offset(w * 0.58f, h * 0.56f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.58f, h * 0.56f), Offset(w * 0.72f, h * 0.36f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.CLOSE -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.78f, h * 0.22f), Offset(w * 0.22f, h * 0.78f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.CHECK -> {
                val p = Path().apply {
                    moveTo(w * 0.18f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.76f)
                    lineTo(w * 0.84f, h * 0.26f)
                }
                drawPath(p, tint, style = stroke)
            }
            CctvIconType.FULLSCREEN -> {
                drawLine(tint, Offset(w * 0.16f, h * 0.36f), Offset(w * 0.16f, h * 0.16f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.16f, h * 0.16f), Offset(w * 0.36f, h * 0.16f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.16f), Offset(w * 0.84f, h * 0.16f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.16f), Offset(w * 0.84f, h * 0.36f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.64f), Offset(w * 0.84f, h * 0.84f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.84f), Offset(w * 0.64f, h * 0.84f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.84f), Offset(w * 0.16f, h * 0.84f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.16f, h * 0.84f), Offset(w * 0.16f, h * 0.64f), stroke.width, StrokeCap.Round)
            }
            CctvIconType.CONNECT -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.5f), Offset(w * 0.78f, h * 0.5f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.56f, h * 0.24f), Offset(w * 0.82f, h * 0.5f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.56f, h * 0.76f), Offset(w * 0.82f, h * 0.5f), stroke.width, StrokeCap.Round)
            }
        }
    }
}

@Composable
fun CapsuleButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: CctvIconType? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    accentColor: Color = StatusLive,
    danger: Boolean = false,
    height: Dp = 44.dp
) {
    val palette = LocalCctvPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val recessed = pressed || active
    val shape = RoundedCornerShape(50)

    val topColor = when {
        danger && !recessed -> Color(0xFF8B2323)
        danger && recessed -> Color(0xFF5D1616)
        recessed -> palette.controlPressed
        palette.isDark -> Color(0xFF333333)
        else -> Color(0xFFFCFCFC)
    }
    val bottomColor = when {
        danger && !recessed -> Color(0xFF631818)
        danger && recessed -> Color(0xFF792020)
        recessed -> palette.recessedBg
        palette.isDark -> Color(0xFF232323)
        else -> Color(0xFFE5E5E5)
    }
    val borderBrush = Brush.verticalGradient(
        if (recessed) {
            listOf(palette.bevelBottom, palette.bevelTop)
        } else {
            listOf(
                if (danger) Color(0xFFB34646) else palette.bevelTop,
                palette.bevelBottom
            )
        }
    )
    val contentColor = when {
        !enabled -> palette.textSecondary.copy(alpha = 0.5f)
        danger -> Color(0xFFF5F5F5)
        active -> accentColor
        else -> palette.textPrimary
    }

    Box(
        modifier = modifier
            .height(height)
            .defaultMinSize(minWidth = 64.dp)
            .drawBehind {
                if (!recessed && enabled) {
                    // Crisp tactile bottom ledge without blur
                    drawRoundRect(
                        color = if (palette.isDark) Color(0x66000000) else Color(0x2A000000),
                        topLeft = Offset(0f, 3.dp.toPx()),
                        size = size,
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    )
                }
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(topColor, bottomColor)), shape)
            .border(1.2.dp, borderBrush, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                CctvVectorIcon(type = icon, tint = contentColor, modifier = Modifier.size(16.dp))
                if (label.isNotEmpty()) Spacer(Modifier.width(7.dp))
            }
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    color = contentColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CircleCapsuleIconButton(
    icon: CctvIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    accentColor: Color = StatusLive,
    size: Dp = 44.dp
) {
    val palette = LocalCctvPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val recessed = pressed || active

    val bgBrush = Brush.verticalGradient(
        if (recessed) {
            listOf(palette.recessedBg, palette.controlPressed)
        } else {
            listOf(
                if (palette.isDark) Color(0xFF343434) else Color(0xFFFCFCFC),
                if (palette.isDark) Color(0xFF222222) else Color(0xFFE3E3E3)
            )
        }
    )
    val borderBrush = Brush.verticalGradient(
        if (recessed) listOf(palette.bevelBottom, palette.bevelTop)
        else listOf(palette.bevelTop, palette.bevelBottom)
    )
    val iconColor = if (active) accentColor else palette.textPrimary

    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                if (!recessed) {
                    drawCircle(
                        color = if (palette.isDark) Color(0x66000000) else Color(0x28000000),
                        radius = this.size.minDimension / 2f,
                        center = Offset(this.size.width / 2f, this.size.height / 2f + 2.5.dp.toPx())
                    )
                }
            }
            .clip(CircleShape)
            .background(bgBrush, CircleShape)
            .border(1.2.dp, borderBrush, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        CctvVectorIcon(type = icon, tint = iconColor, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun HoldCapsuleButton(
    label: String,
    activeLabel: String,
    enabled: Boolean,
    isHolding: Boolean,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp
) {
    val palette = LocalCctvPalette.current
    val shape = RoundedCornerShape(50)

    val bgBrush = Brush.verticalGradient(
        when {
            isHolding -> listOf(Color(0xFF6B1818), Color(0xFF992424))
            palette.isDark -> listOf(Color(0xFF363636), Color(0xFF222222))
            else -> listOf(Color(0xFFFAFAFA), Color(0xFFE0E0E0))
        }
    )
    val borderBrush = Brush.verticalGradient(
        if (isHolding) listOf(Color(0xFF3E0F0F), Color(0xFFCF5858))
        else listOf(palette.bevelTop, palette.bevelBottom)
    )
    val fg = when {
        !enabled -> palette.textSecondary.copy(alpha = 0.45f)
        isHolding -> Color(0xFFFFFFFF)
        else -> palette.textPrimary
    }

    Box(
        modifier = modifier
            .height(height)
            .drawBehind {
                if (!isHolding && enabled) {
                    drawRoundRect(
                        color = if (palette.isDark) Color(0x77000000) else Color(0x2B000000),
                        topLeft = Offset(0f, 3.dp.toPx()),
                        size = size,
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    )
                }
            }
            .clip(shape)
            .background(bgBrush, shape)
            .border(1.3.dp, borderBrush, shape)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        onHoldStart()
                        try {
                            tryAwaitRelease()
                        } finally {
                            onHoldEnd()
                        }
                    }
                )
            }
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isHolding) StatusAlert else palette.textSecondary.copy(alpha = 0.5f))
            )
            Spacer(Modifier.width(8.dp))
            CctvVectorIcon(type = CctvIconType.MIC, tint = fg, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isHolding) activeLabel else label,
                color = fg,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun RoleCapsuleToggle(
    selectedRole: CctvRole,
    onSelect: (CctvRole) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCctvPalette.current
    val trackShape = RoundedCornerShape(50)

    Row(
        modifier = modifier
            .height(44.dp)
            .clip(trackShape)
            .background(palette.recessedBg, trackShape)
            .border(
                1.dp,
                Brush.verticalGradient(listOf(palette.bevelBottom, palette.bevelTop)),
                trackShape
            )
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CctvRole.entries.forEach { role ->
            val selected = role == selectedRole
            val interaction = remember { MutableInteractionSource() }
            val pillShape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(pillShape)
                    .background(
                        if (selected) {
                            Brush.verticalGradient(
                                if (palette.isDark) listOf(Color(0xFF3A3A3A), Color(0xFF282828))
                                else listOf(Color(0xFFFFFFFF), Color(0xFFE7E7E7))
                            )
                        } else {
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                        },
                        pillShape
                    )
                    .then(
                        if (selected) {
                            Modifier.border(
                                1.dp,
                                Brush.verticalGradient(listOf(palette.bevelTop, palette.bevelBottom)),
                                pillShape
                            )
                        } else Modifier
                    )
                    .clickable(interactionSource = interaction, indication = null) {
                        onSelect(role)
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CctvVectorIcon(
                        type = if (role == CctvRole.MONITOR) CctvIconType.MONITOR else CctvIconType.CAMERA,
                        tint = if (selected) palette.textPrimary else palette.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = role.label,
                        color = if (selected) palette.textPrimary else palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun MatteTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    monospace: Boolean = false
) {
    val palette = LocalCctvPalette.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    Column(modifier = modifier) {
        if (label.isNotEmpty()) {
            Text(
                text = label,
                color = palette.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 6.dp, bottom = 5.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(shape)
                .background(palette.recessedBg, shape)
                .border(
                    width = if (focused) 1.4.dp else 1.dp,
                    color = if (focused) palette.textSecondary else palette.bevelBottom,
                    shape = shape
                )
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = palette.textSecondary.copy(alpha = 0.55f),
                    fontSize = 13.sp,
                    fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                    maxLines = 1
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                cursorBrush = SolidColor(palette.textPrimary),
                textStyle = TextStyle(
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                    fontWeight = FontWeight.Medium
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
    }
}

@Composable
fun TactilePanelCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalCctvPalette.current
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (palette.isDark) listOf(Color(0xFF232323), Color(0xFF1A1A1A))
                    else listOf(Color(0xFFF3F3F3), Color(0xFFEAEAEA))
                ),
                shape
            )
            .border(
                1.dp,
                Brush.verticalGradient(listOf(palette.bevelTop, palette.bevelBottom)),
                shape
            )
            .padding(14.dp),
        content = content
    )
}
