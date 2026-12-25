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
 * NARO Material Design 3 neutral black & white palette aligned with Zalith Launcher.
 */
object Naro {
    val Ink = Color(0xFF121212)
    val Panel = Color(0xFF1E1E1E)
    val PanelHigh = Color(0xFF282828)
    val PanelHighest = Color(0xFF333333)
    val Line = Color(0xFF383838)
    val Paper = Color(0xFFF5F5F5)
    val PaperDim = Color(0xFFA8A8A8)
    val Ember = Color(0xFFFFFFFF)
    val EmberContainer = Color(0xFF2E2E2E)
    val EmberDeep = Color(0xFF3A3A3A)
    val Lichen = Color(0xFF6DD49A)
    val Amber = Color(0xFFF0BE4D)
    val Rust = Color(0xFFFF7262)

    val Cut = RoundedCornerShape(20.dp)
    val CutSmall = RoundedCornerShape(14.dp)
    val Pill = RoundedCornerShape(999.dp)
    val Mono = FontFamily.Monospace
}

private val scheme = darkColorScheme(
    primary = Naro.Ember,
    onPrimary = Color(0xFF121212),
    primaryContainer = Naro.EmberDeep,
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFE0E0E0),
    onSecondary = Color(0xFF121212),
    secondaryContainer = Naro.EmberContainer,
    onSecondaryContainer = Color(0xFFF5F5F5),
    tertiary = Naro.Lichen,
    onTertiary = Color(0xFF062917),
    background = Naro.Ink,
    onBackground = Naro.Paper,
    surface = Naro.Panel,
    onSurface = Naro.Paper,
    surfaceVariant = Naro.PanelHigh,
    onSurfaceVariant = Naro.PaperDim,
    surfaceContainerLow = Color(0xFF171717),
    surfaceContainer = Naro.Panel,
    surfaceContainerHigh = Naro.PanelHigh,
    surfaceContainerHighest = Naro.PanelHighest,
    outline = Naro.Line,
    outlineVariant = Color(0xFF2A2A2A),
    error = Naro.Rust,
    onError = Color(0xFF3C0804),
)

private val type = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.3).sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 19.sp, letterSpacing = (-0.2).sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.3.sp),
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
