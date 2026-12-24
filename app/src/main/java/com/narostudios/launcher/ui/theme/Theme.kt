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
 * NARO Material Design 3 palette aligned with Zalith Launcher 2's warm dark surface system
 * and NARO Ember orange accent.
 */
object Naro {
    val Ink = Color(0xFF141110)
    val Panel = Color(0xFF1F1A18)
    val PanelHigh = Color(0xFF29221F)
    val PanelHighest = Color(0xFF352C28)
    val Line = Color(0xFF3F3430)
    val Paper = Color(0xFFF6EFEA)
    val PaperDim = Color(0xFFB5A69E)
    val Ember = Color(0xFFFF8A5B)
    val EmberContainer = Color(0xFF5D2D1B)
    val EmberDeep = Color(0xFFC4502B)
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
    onPrimary = Color(0xFF3B1204),
    primaryContainer = Naro.EmberDeep,
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Naro.Ember,
    onSecondary = Color(0xFF3B1204),
    secondaryContainer = Naro.EmberContainer,
    onSecondaryContainer = Color(0xFFFFD8C9),
    tertiary = Naro.Lichen,
    onTertiary = Color(0xFF062917),
    background = Naro.Ink,
    onBackground = Naro.Paper,
    surface = Naro.Panel,
    onSurface = Naro.Paper,
    surfaceVariant = Naro.PanelHigh,
    onSurfaceVariant = Naro.PaperDim,
    surfaceContainerLow = Color(0xFF191513),
    surfaceContainer = Naro.Panel,
    surfaceContainerHigh = Naro.PanelHigh,
    surfaceContainerHighest = Naro.PanelHighest,
    outline = Naro.Line,
    outlineVariant = Color(0xFF2E2623),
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
