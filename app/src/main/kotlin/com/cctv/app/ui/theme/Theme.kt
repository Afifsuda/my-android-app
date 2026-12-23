package com.cctv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val CctvDarkScheme = darkColorScheme(
    primary = TextPrimary,
    onPrimary = Obsidian,
    secondary = SignalGreen,
    onSecondary = Obsidian,
    tertiary = SignalAmber,
    background = Obsidian,
    onBackground = TextPrimary,
    surface = Graphite,
    onSurface = TextPrimary,
    surfaceVariant = SlatePanel,
    onSurfaceVariant = TextSecondary,
    outline = HairlineBorder,
    outlineVariant = HairlineActive,
    error = SignalRed,
    onError = TextPrimary
)

@Composable
fun CctvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CctvDarkScheme,
        content = content
    )
}
