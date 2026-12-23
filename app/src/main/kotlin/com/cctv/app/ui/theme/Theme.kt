package com.cctv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val CctvLightScheme = lightColorScheme(
    primary = InkPrimary,
    onPrimary = FloatingSolid,
    secondary = ReadyGreen,
    onSecondary = FloatingSolid,
    background = CanvasLight,
    onBackground = InkPrimary,
    surface = FloatingSolid,
    onSurface = InkPrimary,
    surfaceVariant = ViewportLight,
    onSurfaceVariant = InkSecondary,
    outline = HairlineLight,
    error = LiveRed,
    onError = FloatingSolid
)

@Composable
fun CctvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CctvLightScheme,
        content = content
    )
}
