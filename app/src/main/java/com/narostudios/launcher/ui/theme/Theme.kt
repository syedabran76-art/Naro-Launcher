package com.narostudios.launcher.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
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

/** NARO palette: green-black ink, warm paper text, one ember accent. Status colours are deliberately muted. */
object Naro {
    val Ink = Color(0xFF0E1311)
    val Panel = Color(0xFF151C19)
    val PanelHigh = Color(0xFF1D2622)
    val Line = Color(0xFF2B3731)
    val Paper = Color(0xFFF2EDE3)
    val PaperDim = Color(0xFFA7B0A8)
    val Ember = Color(0xFFFF7A3D)
    val EmberDeep = Color(0xFFB8470F)
    val Lichen = Color(0xFF8FC9A3)
    val Amber = Color(0xFFE5B84A)
    val Rust = Color(0xFFE2604D)

    val Cut = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp)
    val CutSmall = CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp)
    val Mono = FontFamily.Monospace
}

private val scheme = darkColorScheme(
    primary = Naro.Ember, onPrimary = Naro.Ink,
    secondary = Naro.Lichen, onSecondary = Naro.Ink,
    background = Naro.Ink, onBackground = Naro.Paper,
    surface = Naro.Panel, onSurface = Naro.Paper,
    surfaceVariant = Naro.PanelHigh, onSurfaceVariant = Naro.PaperDim,
    outline = Naro.Line, error = Naro.Rust,
)

private val type = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Black, fontSize = 30.sp, letterSpacing = (-0.5).sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 0.6.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 1.2.sp),
)

@Composable
fun NaroTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, shapes = Shapes(), content = content)
}
