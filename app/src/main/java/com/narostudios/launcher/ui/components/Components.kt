package com.narostudios.launcher.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
    val border = if (accent != null) BorderStroke(1.25.dp, accent) else BorderStroke(0.75.dp, Naro.Line)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = Naro.Cut,
            color = containerColor,
            contentColor = Naro.Paper,
            border = border,
            tonalElevation = 0.dp,
            content = content,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = Naro.Cut,
            color = containerColor,
            contentColor = Naro.Paper,
            border = border,
            tonalElevation = 0.dp,
            content = content,
        )
    }
}

/**
 * Zalith Launcher 2 style tactile action button with press-scale feedback.
 */
@Composable
fun ScalingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = Naro.CutSmall,
    colors: ButtonColors = ButtonDefaults.buttonColors(
        containerColor = Naro.EmberDeep,
        contentColor = Color.White,
        disabledContainerColor = Naro.PanelHighest,
        disabledContentColor = Naro.PaperDim,
    ),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.95f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "ButtonScale",
    )

    Button(
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content,
    )
}

@Composable
fun ScalingIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    containerColor: Color = Naro.PanelHigh,
    contentColor: Color = Naro.Paper,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.92f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "IconButtonScale",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interactionSource,
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * Zalith Launcher 2 style navigation rail item with animated expanding capsule pill background.
 */
@Composable
fun TextRailItem(
    text: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeCount: Int = 0,
    shape: Shape = Naro.Pill,
) {
    val progress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "RailSelection",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Naro.Ember else Naro.PaperDim,
        animationSpec = tween(durationMillis = 200),
        label = "RailColor",
    )
    val pillColor = Naro.EmberContainer

    Box(
        modifier = modifier
            .clip(shape)
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Canvas(
            modifier = Modifier
                .matchParentSize()
                .alpha(progress),
        ) {
            val w = size.width * progress
            val x = (size.width - w) / 2f
            drawRoundRect(
                color = pillColor,
                topLeft = Offset(x, 0f),
                size = Size(w, size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) Naro.Ember else Naro.PaperDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(Naro.Pill)
                        .background(Naro.EmberDeep)
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                ) {
                    Text("$badgeCount", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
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
        ButtonKind.Primary -> Naro.EmberDeep to Color.White
        ButtonKind.Quiet -> Naro.PanelHigh to Naro.Paper
        ButtonKind.Danger -> Naro.Rust.copy(alpha = 0.12f) to Naro.Rust
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.96f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "NaroButtonScale",
    )
    val alpha = if (enabled) 1f else 0.42f
    Row(
        modifier
            .heightIn(min = 44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(Naro.CutSmall)
            .background(bg.copy(alpha = if (kind == ButtonKind.Danger) bg.alpha * alpha else alpha))
            .then(
                if (kind == ButtonKind.Quiet) Modifier.border(0.75.dp, Naro.Line, Naro.CutSmall) else Modifier
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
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
            .background(color.copy(alpha = 0.11f))
            .border(0.75.dp, color.copy(alpha = 0.28f), Naro.Pill)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
fun Kicker(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), color = Naro.Ember, style = MaterialTheme.typography.labelSmall, modifier = modifier)

@Composable
fun ScreenHeader(kicker: String, title: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp).semantics { heading() }) {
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
            trackColor = Naro.PanelHighest,
            strokeCap = StrokeCap.Round,
        )
    } else {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = modifier.fillMaxWidth().height(6.dp).clip(Naro.Pill),
            color = Naro.Ember,
            trackColor = Naro.PanelHighest,
            strokeCap = StrokeCap.Round,
        )
    }
}

enum class BannerTone { Info, Warning, Error }

@Composable
fun Banner(title: String, body: String, tone: BannerTone = BannerTone.Info, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    val (color, icon) = when (tone) {
        BannerTone.Info -> Naro.Ember to Icons.Rounded.Info
        BannerTone.Warning -> Naro.Amber to Icons.Rounded.WarningAmber
        BannerTone.Error -> Naro.Rust to Icons.Rounded.ErrorOutline
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(Naro.Cut)
            .background(color.copy(alpha = 0.08f))
            .border(0.75.dp, color.copy(alpha = 0.3f), Naro.Cut)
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
    Text(text, color = Naro.Ember, style = MaterialTheme.typography.labelLarge, modifier = modifier.padding(top = 6.dp).semantics { heading() })

@Composable
fun Mono(text: String, color: Color = Naro.PaperDim, modifier: Modifier = Modifier) =
    Text(
        text,
        color = color,
        fontFamily = Naro.Mono,
        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
        modifier = modifier,
    )

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
fun PlayerFaceAvatar(
    skinPath: String?,
    name: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) = PlayerFace(skinPath = skinPath, name = name, modifier = modifier, size = size)

/**
 * Renders the 8x8 Minecraft player face (+ optional hat overlay) from a local 64x64/64x32 skin PNG.
 * Falls back to a clean initial badge when no skin file is cached.
 */
@Composable
fun PlayerFace(
    skinPath: String?,
    name: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    val faceBitmap = remember(skinPath) {
        if (skinPath.isNullOrBlank()) null
        else {
            runCatching {
                val f = File(skinPath)
                if (!f.isFile) return@runCatching null
                val src = BitmapFactory.decodeFile(f.absolutePath) ?: return@runCatching null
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
            .border(0.75.dp, Naro.Line, RoundedCornerShape(12.dp)),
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
 * Zalith Launcher 2 style split Navigation Rail using animated TextRailItem pills.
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
                        .width(204.dp)
                        .fillMaxHeight()
                        .padding(start = 12.dp, top = 10.dp, bottom = 12.dp, end = 6.dp)
                        .clip(Naro.Cut)
                        .background(Naro.Panel)
                        .border(0.75.dp, Naro.Line, Naro.Cut)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    tabs.forEach { tab ->
                        TextRailItem(
                            text = tab.label,
                            icon = tab.icon,
                            selected = tab.id == selected,
                            onClick = { onSelect(tab.id) },
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    content(PaddingValues(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 16.dp))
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
                                .heightIn(min = 40.dp)
                                .clip(Naro.Pill)
                                .background(if (active) Naro.EmberContainer else Naro.Panel)
                                .border(0.75.dp, if (active) Naro.Ember else Naro.Line, Naro.Pill)
                                .clickable(role = Role.Tab) { onSelect(tab.id) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(tab.icon, null, tint = if (active) Naro.Ember else Naro.PaperDim, modifier = Modifier.size(16.dp))
                            Text(tab.label, style = MaterialTheme.typography.labelLarge, color = if (active) Naro.Ember else Naro.PaperDim)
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
