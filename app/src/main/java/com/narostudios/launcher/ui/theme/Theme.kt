package com.narostudios.launcher.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NARO Material Design 3 White & Blue visual identity.
 * High-contrast slate typography on crisp white/ice-blue layered surfaces with cobalt-blue primary accents.
 */
object Naro {
    val Ink = Color(0xFFF4F7FB)
    val Panel = Color(0xFFFFFFFF)
    val PanelHigh = Color(0xFFEBF1FA)
    val PanelHighest = Color(0xFFDCE6F4)
    val Line = Color(0xFFD4E0EF)
    val Paper = Color(0xFF0F172A)
    val PaperDim = Color(0xFF475569)
    val Ember = Color(0xFF1D5FD6)
    val EmberContainer = Color(0xFFDCE8FD)
    val EmberDeep = Color(0xFF1853C0)
    val Lichen = Color(0xFF0F8A56)
    val Amber = Color(0xFFB45309)
    val Rust = Color(0xFFC81E1E)

    val Cut = RoundedCornerShape(20.dp)
    val CutSmall = RoundedCornerShape(12.dp)
    val Pill = RoundedCornerShape(999.dp)
    val Mono = FontFamily.Monospace
}

private val scheme = lightColorScheme(
    primary = Naro.Ember,
    onPrimary = Color.White,
    primaryContainer = Naro.EmberContainer,
    onPrimaryContainer = Color(0xFF0A2A66),
    secondary = Color(0xFF3B66B0),
    onSecondary = Color.White,
    secondaryContainer = Naro.PanelHigh,
    onSecondaryContainer = Naro.Paper,
    tertiary = Naro.Lichen,
    onTertiary = Color.White,
    background = Naro.Ink,
    onBackground = Naro.Paper,
    surface = Naro.Panel,
    onSurface = Naro.Paper,
    surfaceVariant = Naro.PanelHigh,
    onSurfaceVariant = Naro.PaperDim,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFE),
    surfaceContainer = Naro.Panel,
    surfaceContainerHigh = Naro.PanelHigh,
    surfaceContainerHighest = Naro.PanelHighest,
    outline = Naro.Line,
    outlineVariant = Color(0xFFE2EBF6),
    error = Naro.Rust,
    onError = Color.White,
)

private val type = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.3).sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 19.sp, letterSpacing = (-0.2).sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 0.15.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.25.sp),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NaroTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes, content = content)
}
