package com.narostudios.launcher.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NARO Material Design 3 palette inspired by Zalith Launcher 2:
 * deep slate canvas, tonal elevated cards, smooth rounded geometry, and NARO Ember accent.
 */
object Naro {
    val Ink = Color(0xFF101318)
    val Panel = Color(0xFF181D24)
    val PanelHigh = Color(0xFF212832)
    val PanelHighest = Color(0xFF2A323E)
    val Line = Color(0xFF2E3744)
    val Paper = Color(0xFFF2F4F8)
    val PaperDim = Color(0xFF9EA7B3)
    val Ember = Color(0xFFFF7A3D)
    val EmberContainer = Color(0xFF3E2216)
    val EmberDeep = Color(0xFFB8470F)
    val Lichen = Color(0xFF6DD49A)
    val Amber = Color(0xFFF0BE4D)
    val Rust = Color(0xFFF06A5A)

    val Cut = RoundedCornerShape(18.dp)
    val CutSmall = RoundedCornerShape(12.dp)
    val Pill = RoundedCornerShape(999.dp)
    val Mono = FontFamily.Monospace
}

private val scheme = darkColorScheme(
    primary = Naro.Ember,
    onPrimary = Naro.Ink,
    primaryContainer = Naro.EmberContainer,
    onPrimaryContainer = Color(0xFFFFDBCC),
    secondary = Naro.Lichen,
    onSecondary = Naro.Ink,
    secondaryContainer = Color(0xFF1C382B),
    onSecondaryContainer = Color(0xFFB9F6D0),
    background = Naro.Ink,
    onBackground = Naro.Paper,
    surface = Naro.Panel,
    onSurface = Naro.Paper,
    surfaceVariant = Naro.PanelHigh,
    onSurfaceVariant = Naro.PaperDim,
    surfaceContainerLow = Color(0xFF141920),
    surfaceContainer = Naro.Panel,
    surfaceContainerHigh = Naro.PanelHigh,
    surfaceContainerHighest = Naro.PanelHighest,
    outline = Naro.Line,
    outlineVariant = Color(0xFF232B36),
    error = Naro.Rust,
    onError = Naro.Ink,
)

private val type = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.3).sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.2).sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.3.sp),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun NaroTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes, content = content)
}
