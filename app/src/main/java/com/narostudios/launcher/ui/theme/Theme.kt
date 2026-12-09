package com.narostudios.launcher.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.narostudios.launcher.data.settings.ThemeMode
import com.narostudios.launcher.data.settings.UiDensity

/**
 * NARO design system 2.0
 * Dark: green-black ink, warm paper text, single ember accent.
 * Light: warm paper surfaces, deep ink text, same ember accent.
 * Cut-corner panels remain the signature shape. No decorative gradients.
 */
object Naro {
    // Dark palette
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

    // Light palette companions
    val LightBg = Color(0xFFF6F3EC)
    val LightPanel = Color(0xFFFFFFFF)
    val LightPanelHigh = Color(0xFFEEEAE1)
    val LightLine = Color(0xFFD4CFC4)
    val LightInk = Color(0xFF121815)
    val LightInkDim = Color(0xFF5A635C)

    val Cut = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp)
    val CutSmall = CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp)
    val Mono = FontFamily.Monospace

    // Spacing scale
    val SpaceXs: Dp = 4.dp
    val SpaceSm: Dp = 8.dp
    val SpaceMd: Dp = 12.dp
    val SpaceLg: Dp = 20.dp
    val SpaceXl: Dp = 28.dp
    val RailWidth: Dp = 100.dp
    val ContentMaxWidth: Dp = 1100.dp
}

data class NaroColors(
    val bg: Color,
    val panel: Color,
    val panelHigh: Color,
    val line: Color,
    val text: Color,
    val textDim: Color,
    val accent: Color,
    val accentDeep: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val isDark: Boolean,
)

val LocalNaroColors = staticCompositionLocalOf {
    NaroColors(
        bg = Naro.Ink, panel = Naro.Panel, panelHigh = Naro.PanelHigh, line = Naro.Line,
        text = Naro.Paper, textDim = Naro.PaperDim, accent = Naro.Ember, accentDeep = Naro.EmberDeep,
        success = Naro.Lichen, warning = Naro.Amber, danger = Naro.Rust, isDark = true,
    )
}

val LocalUiDensity = staticCompositionLocalOf { UiDensity.DEFAULT }

private val darkScheme = darkColorScheme(
    primary = Naro.Ember, onPrimary = Naro.Ink,
    secondary = Naro.Lichen, onSecondary = Naro.Ink,
    background = Naro.Ink, onBackground = Naro.Paper,
    surface = Naro.Panel, onSurface = Naro.Paper,
    surfaceVariant = Naro.PanelHigh, onSurfaceVariant = Naro.PaperDim,
    outline = Naro.Line, error = Naro.Rust,
)

private val lightScheme = lightColorScheme(
    primary = Naro.Ember, onPrimary = Naro.Ink,
    secondary = Naro.Lichen, onSecondary = Naro.Ink,
    background = Naro.LightBg, onBackground = Naro.LightInk,
    surface = Naro.LightPanel, onSurface = Naro.LightInk,
    surfaceVariant = Naro.LightPanelHigh, onSurfaceVariant = Naro.LightInkDim,
    outline = Naro.LightLine, error = Naro.Rust,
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
fun NaroTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    density: UiDensity = UiDensity.DEFAULT,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (dark) {
        NaroColors(
            bg = Naro.Ink, panel = Naro.Panel, panelHigh = Naro.PanelHigh, line = Naro.Line,
            text = Naro.Paper, textDim = Naro.PaperDim, accent = Naro.Ember, accentDeep = Naro.EmberDeep,
            success = Naro.Lichen, warning = Naro.Amber, danger = Naro.Rust, isDark = true,
        )
    } else {
        NaroColors(
            bg = Naro.LightBg, panel = Naro.LightPanel, panelHigh = Naro.LightPanelHigh, line = Naro.LightLine,
            text = Naro.LightInk, textDim = Naro.LightInkDim, accent = Naro.Ember, accentDeep = Naro.EmberDeep,
            success = Naro.Lichen, warning = Naro.Amber, danger = Naro.Rust, isDark = false,
        )
    }
    CompositionLocalProvider(LocalNaroColors provides colors, LocalUiDensity provides density) {
        MaterialTheme(
            colorScheme = if (dark) darkScheme else lightScheme,
            typography = type,
            shapes = Shapes(),
            content = content,
        )
    }
}
