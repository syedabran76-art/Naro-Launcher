package com.narostudios.launcher.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.ui.theme.Naro

/** Bordered, cut-corner surface. The launcher's signature container. */
@Composable
fun Panel(modifier: Modifier = Modifier, accent: Color? = null, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val base = modifier
        .clip(Naro.Cut)
        .background(Naro.Panel)
        .border(BorderStroke(1.dp, accent ?: Naro.Line), Naro.Cut)
    Box(if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base) { content() }
}

enum class ButtonKind { Primary, Quiet, Danger }

@Composable
fun NaroButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary, enabled: Boolean = true, icon: ImageVector? = null,
) {
    val (bg, fg) = when (kind) {
        ButtonKind.Primary -> Naro.Ember to Naro.Ink
        ButtonKind.Quiet -> Naro.PanelHigh to Naro.Paper
        ButtonKind.Danger -> Naro.PanelHigh to Naro.Rust
    }
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier.heightIn(min = 48.dp).clip(Naro.CutSmall).background(bg.copy(alpha = alpha))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = fg.copy(alpha = alpha), modifier = Modifier.size(20.dp)); Spacer(Modifier.size(8.dp)) }
        Text(text.uppercase(), color = fg.copy(alpha = alpha), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun Tag(text: String, color: Color = Naro.PaperDim, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), color = color, style = MaterialTheme.typography.labelSmall,
        modifier = modifier.border(1.dp, color.copy(alpha = 0.5f), Naro.CutSmall).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun Kicker(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), color = Naro.Ember, style = MaterialTheme.typography.labelSmall, modifier = modifier)

@Composable
fun ScreenHeader(kicker: String, title: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp)) {
        Kicker(kicker)
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = Naro.Paper)
    }
}

/** Segmented progress strip: honest indeterminate state when total is unknown (progress = null). */
@Composable
fun ProgressStrip(progress: Float?, modifier: Modifier = Modifier) {
    val segments = 24
    val filled = ((progress ?: 0f).coerceIn(0f, 1f) * segments).toInt()
    Row(modifier.fillMaxWidth().height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(segments) { i ->
            val on = progress != null && i < filled
            Box(Modifier.weight(1f).height(6.dp).background(if (on) Naro.Ember else if (progress == null) Naro.Line.copy(alpha = 0.6f) else Naro.Line))
        }
    }
}

enum class BannerTone { Info, Warning, Error }

@Composable
fun Banner(title: String, body: String, tone: BannerTone = BannerTone.Info, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    val (color, icon) = when (tone) {
        BannerTone.Info -> Naro.Lichen to Icons.Rounded.Info
        BannerTone.Warning -> Naro.Amber to Icons.Rounded.WarningAmber
        BannerTone.Error -> Naro.Rust to Icons.Rounded.ErrorOutline
    }
    Row(
        modifier.fillMaxWidth().clip(Naro.CutSmall).background(color.copy(alpha = 0.10f)).border(1.dp, color.copy(alpha = 0.45f), Naro.CutSmall).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Naro.Paper, style = MaterialTheme.typography.titleMedium)
            Text(body, color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
            if (action != null) { Spacer(Modifier.height(4.dp)); action() }
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Naro.Paper, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Naro.PaperDim, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(8.dp)); action() }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall, modifier = modifier.padding(top = 20.dp, bottom = 8.dp))

fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}

@Composable
fun Mono(text: String, color: Color = Naro.Paper, modifier: Modifier = Modifier) =
    Text(text, color = color, fontFamily = Naro.Mono, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium, modifier = modifier)
