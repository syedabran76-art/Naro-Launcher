package com.narostudios.launcher.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.ui.theme.Naro
import java.io.File

/** Tonal Material 3 card container inspired by Zalith Launcher 2's BackgroundCard. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    containerColor: Color = Naro.Panel,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val border = BorderStroke(
        width = if (accent != null) 1.dp else 0.75.dp,
        color = accent ?: Naro.Line.copy(alpha = 0.6f),
    )
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = Naro.Cut,
            color = containerColor,
            contentColor = Naro.Paper,
            border = border,
            tonalElevation = 2.dp,
            content = content,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = Naro.Cut,
            color = containerColor,
            contentColor = Naro.Paper,
            border = border,
            tonalElevation = 2.dp,
            content = content,
        )
    }
}

enum class ButtonKind { Primary, Quiet, Danger }

@Composable
fun NaroButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val (bg, fg) = when (kind) {
        ButtonKind.Primary -> Naro.Ember to Naro.Ink
        ButtonKind.Quiet -> Naro.PanelHigh to Naro.Paper
        ButtonKind.Danger -> Naro.Rust.copy(alpha = 0.16f) to Naro.Rust
    }
    val alpha = if (enabled) 1f else 0.42f
    Row(
        modifier
            .heightIn(min = 42.dp)
            .clip(Naro.CutSmall)
            .background(bg.copy(alpha = if (kind == ButtonKind.Danger) bg.alpha * alpha else alpha))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg.copy(alpha = alpha), modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
        }
        Text(text, color = fg.copy(alpha = alpha), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Tag(text: String, color: Color = Naro.PaperDim, modifier: Modifier = Modifier) {
    Text(
        text,
        color = color,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        modifier = modifier
            .clip(Naro.Pill)
            .background(color.copy(alpha = 0.14f))
            .border(0.75.dp, color.copy(alpha = 0.35f), Naro.Pill)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
fun Kicker(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), color = Naro.Ember, style = MaterialTheme.typography.labelSmall, modifier = modifier)

@Composable
fun ScreenHeader(kicker: String, title: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)) {
        Kicker(kicker)
        Spacer(Modifier.height(2.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = Naro.Paper)
    }
}

/** Smooth Material 3 progress bar; indeterminate when total is unknown (progress = null). */
@Composable
fun ProgressStrip(progress: Float?, modifier: Modifier = Modifier) {
    if (progress == null) {
        LinearProgressIndicator(
            modifier = modifier.fillMaxWidth().height(6.dp).clip(Naro.Pill),
            color = Naro.Ember,
            trackColor = Naro.Line,
            strokeCap = StrokeCap.Round,
        )
    } else {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = modifier.fillMaxWidth().height(6.dp).clip(Naro.Pill),
            color = Naro.Ember,
            trackColor = Naro.Line,
            strokeCap = StrokeCap.Round,
        )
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
        modifier
            .fillMaxWidth()
            .clip(Naro.Cut)
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.35f), Naro.Cut)
            .padding(14.dp),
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
    Column(modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Naro.Paper, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Naro.PaperDim, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(8.dp)); action() }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall, modifier = modifier.padding(top = 14.dp, bottom = 4.dp))

fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}

@Composable
fun Mono(text: String, color: Color = Naro.Paper, modifier: Modifier = Modifier) =
    Text(text, color = color, fontFamily = Naro.Mono, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium, modifier = modifier)

/**
 * Renders the 8x8 Minecraft player head from a local 64x64/64x32 skin PNG,
 * or a clean Material 3 initial/person badge when no skin is imported.
 */
@Composable
fun PlayerFaceAvatar(
    name: String?,
    skinPath: String?,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
) {
    val modified = remember(skinPath) { skinPath?.let { File(it).takeIf(File::isFile)?.lastModified() } ?: 0L }
    val faceBitmap = remember(skinPath, modified) {
        skinPath?.let { path ->
            runCatching {
                val file = File(path)
                if (!file.isFile) return@runCatching null
                val src = BitmapFactory.decodeFile(file.absolutePath) ?: return@runCatching null
                if (src.width >= 64 && src.height >= 32) {
                    val out = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                    for (y in 0 until 8) {
                        for (x in 0 until 8) {
                            val base = src.getPixel(8 + x, 8 + y)
                            val overlay = src.getPixel(40 + x, 8 + y)
                            val a = (overlay ushr 24) and 0xFF
                            out.setPixel(x, y, if (a > 128) overlay else base)
                        }
                    }
                    src.recycle()
                    out.asImageBitmap()
                } else {
                    src.recycle()
                    null
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Naro.PanelHigh)
            .border(1.dp, Naro.Line, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (faceBitmap != null) {
            Image(
                bitmap = faceBitmap,
                contentDescription = name ?: "Player avatar",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.None,
            )
        } else if (!name.isNullOrBlank()) {
            Text(
                text = name.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = Naro.Ember,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Icon(Icons.Rounded.Person, contentDescription = null, tint = Naro.PaperDim, modifier = Modifier.size(size * 0.55f))
        }
    }
}

data class RailTab<T>(val id: T, val label: String, val icon: ImageVector)

/**
 * Zalith-style split Navigation Rail (left vertical rail in landscape, top scrollable pills in portrait).
 */
@Composable
fun <T> ZalithRailScaffold(
    tabs: List<RailTab<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isWide = maxWidth >= 560.dp
        if (isWide) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(188.dp)
                        .fillMaxHeight()
                        .padding(start = 12.dp, top = 8.dp, bottom = 12.dp, end = 6.dp)
                        .clip(Naro.Cut)
                        .background(Naro.Panel)
                        .border(0.75.dp, Naro.Line.copy(alpha = 0.6f), Naro.Cut)
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    tabs.forEach { tab ->
                        val active = tab.id == selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(Naro.CutSmall)
                                .background(if (active) Naro.EmberContainer else Color.Transparent)
                                .clickable(role = Role.Tab) { onSelect(tab.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = tab.label,
                                tint = if (active) Naro.Ember else Naro.PaperDim,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                tab.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (active) Naro.Paper else Naro.PaperDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    content(PaddingValues(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 16.dp))
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tabs.forEach { tab ->
                        val active = tab.id == selected
                        Row(
                            modifier = Modifier
                                .clip(Naro.Pill)
                                .background(if (active) Naro.EmberContainer else Naro.Panel)
                                .border(0.75.dp, if (active) Naro.Ember.copy(alpha = 0.6f) else Naro.Line, Naro.Pill)
                                .clickable(role = Role.Tab) { onSelect(tab.id) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(tab.icon, null, tint = if (active) Naro.Ember else Naro.PaperDim, modifier = Modifier.size(16.dp))
                            Text(tab.label, style = MaterialTheme.typography.labelLarge, color = if (active) Naro.Paper else Naro.PaperDim)
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    content(PaddingValues(horizontal = 16.dp, vertical = 4.dp))
                }
            }
        }
    }
}
