package com.cctv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val TacticalDarkColors = darkColorScheme(
    primary = TextPrimary,
    onPrimary = BgObsidian,
    secondary = TextMuted,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = SurfacePanel,
    onSurface = TextPrimary,
    outline = BorderHairline,
    error = SignalLive
)

@Composable
fun CctvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TacticalDarkColors,
        content = content
    )
}
