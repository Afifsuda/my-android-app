package com.andro.cctv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class CctvPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val panel: Color,
    val control: Color,
    val controlPressed: Color,
    val bevelTop: Color,
    val bevelBottom: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val recessedBg: Color,
    val scrim: Color
)

private val DarkPalette = CctvPalette(
    isDark = true,
    background = DarkBg,
    surface = DarkSurface,
    panel = DarkPanel,
    control = DarkControl,
    controlPressed = DarkControlPressed,
    bevelTop = DarkBevelTop,
    bevelBottom = DarkBevelBottom,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    recessedBg = Color(0xFF141414),
    scrim = Color(0xCC0C0C0C)
)

private val LightPalette = CctvPalette(
    isDark = false,
    background = LightBg,
    surface = LightSurface,
    panel = LightPanel,
    control = LightControl,
    controlPressed = LightControlPressed,
    bevelTop = LightBevelTop,
    bevelBottom = LightBevelBottom,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    recessedBg = Color(0xFFDADADA),
    scrim = Color(0xCCE8E8E8)
)

val LocalCctvPalette = staticCompositionLocalOf { DarkPalette }

private val DarkColors = darkColorScheme(
    primary = NeutralAccent,
    onPrimary = Color(0xFF121212),
    secondary = Color(0xFF9A9A9A),
    background = DarkBg,
    surface = DarkSurface,
    onBackground = DarkTextPrimary,
    onSurface = DarkTextPrimary
)

private val LightColors = lightColorScheme(
    primary = DarkAccent,
    onPrimary = Color(0xFFF5F5F5),
    secondary = Color(0xFF666666),
    background = LightBg,
    surface = LightSurface,
    onBackground = LightTextPrimary,
    onSurface = LightTextPrimary
)

@Composable
fun androcctvTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    CompositionLocalProvider(LocalCctvPalette provides palette) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            content = content
        )
    }
}
