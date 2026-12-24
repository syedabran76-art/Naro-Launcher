package com.narostudios.launcher.ui.logs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.narostudios.launcher.diag.SessionMeta
import com.narostudios.launcher.diag.SessionState
import com.narostudios.launcher.diag.Severity
import com.narostudios.launcher.diag.Stage
import com.narostudios.launcher.diag.StageStatus
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.theme.NaroTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ConsoleLine(
    val id: Long,
    val timestampMs: Long,
    val severity: Severity,
    val text: String,
)

/**
 * Bounded, thread-safe live log buffer for GameActivity's launch console.
 * Caps retained lines at [maxLines] so memory remains bounded during long sessions.
 */
class LiveConsoleBuffer(val maxLines: Int = 2000) {
    private val lock = Any()
    private val lines = ArrayList<ConsoleLine>(256)
    private var nextId = 1L

    fun append(rawLine: String, severity: Severity = classifySeverity(rawLine), timestampMs: Long = System.currentTimeMillis()): ConsoleLine {
        val entry = synchronized(lock) {
            val item = ConsoleLine(nextId++, timestampMs, severity, rawLine)
            if (lines.size >= maxLines) {
                lines.removeAt(0)
            }
            lines.add(item)
            item
        }
        return entry
    }

    fun snapshot(): List<ConsoleLine> = synchronized(lock) { lines.toList() }

    fun filter(minSeverity: Severity, query: String): List<ConsoleLine> {
        val q = query.trim()
        return synchronized(lock) {
            lines.filter { line ->
                line.severity.ordinal >= minSeverity.ordinal &&
                    (q.isEmpty() || line.text.contains(q, ignoreCase = true))
            }
        }
    }

    fun formatAll(minSeverity: Severity = Severity.DEBUG, query: String = ""): String {
        val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        return filter(minSeverity, query).joinToString("\n") { line ->
            "[${fmt.format(Date(line.timestampMs))}] [${line.severity.tag.trim()}] ${line.text}"
        }
    }

    companion object {
        private val ERROR_REGEX = Regex("/(ERROR|FATAL)]|\\bFATAL\\b|\\bSEVERE\\b|^Exception in thread|^\\s+at |Caused by:|UnsatisfiedLinkError|dlopen failed|Error occurred during initialization of VM|GLFW error")
        private val WARN_REGEX = Regex("/WARN]|\\bWARNING\\b|\\bWARN\\b")
        private val DEBUG_REGEX = Regex("/DEBUG]|\\bDEBUG\\b")

        fun classifySeverity(line: String): Severity = when {
            line.contains("FATAL", ignoreCase = false) || line.contains("A fatal error has been detected") -> Severity.FATAL
            ERROR_REGEX.containsMatchIn(line) -> Severity.ERROR
            WARN_REGEX.containsMatchIn(line) -> Severity.WARNING
            DEBUG_REGEX.containsMatchIn(line) -> Severity.DEBUG
            else -> Severity.INFO
        }
    }
}

@Composable
fun LaunchConsoleOverlay(
    meta: SessionMeta?,
    rendererName: String,
    javaMajor: Int,
    sessionState: SessionState?,
    lines: List<ConsoleLine>,
    minimized: Boolean,
    exited: Boolean,
    onToggleMinimize: () -> Unit,
    onCopyLogs: (String) -> Unit,
    onExportLogs: (String) -> Unit,
    onCancelLaunch: () -> Unit,
    onShareLogs: (String) -> Unit = onExportLogs,
) {
    NaroTheme {
        if (minimized) {
            val currentLabel = sessionState?.failed?.stage?.label
                ?: sessionState?.current?.label
                ?: if (sessionState?.launched == true) "Game running" else "Starting…"
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(10.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Surface(
                    onClick = onToggleMinimize,
                    shape = Naro.Pill,
                    color = Naro.Panel.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, if (sessionState?.failed != null) Naro.Rust else Naro.Ember.copy(alpha = 0.7f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = "Open Log Output", tint = Naro.Ember, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Log Output · $currentLabel",
                            style = MaterialTheme.typography.labelLarge,
                            color = Naro.Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(Icons.Rounded.OpenInFull, contentDescription = "Expand", tint = Naro.PaperDim, modifier = Modifier.size(14.dp))
                    }
                }
            }
            return@NaroTheme
        }

        var minSeverity by remember { mutableStateOf(Severity.DEBUG) }
        var query by remember { mutableStateOf("") }
        var autoScroll by remember { mutableStateOf(true) }
        var outputEnabled by remember { mutableStateOf(true) }
        var expanded by remember { mutableStateOf(true) }
        var showStages by remember { mutableStateOf(false) }

        val filtered by remember(lines, minSeverity, query) {
            derivedStateOf {
                val q = query.trim()
                lines.filter { l ->
                    l.severity.ordinal >= minSeverity.ordinal &&
                        (q.isEmpty() || l.text.contains(q, ignoreCase = true))
                }
            }
        }

        val listState = rememberLazyListState()
        val userScrolling = listState.isScrollInProgress

        // Pause auto-scroll automatically if user manually scrolls away from the bottom
        LaunchedEffect(userScrolling) {
            if (userScrolling) {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                if (lastVisible < (filtered.size - 2).coerceAtLeast(0)) {
                    autoScroll = false
                }
            }
        }

        LaunchedEffect(filtered.size, autoScroll) {
            if (autoScroll && filtered.isNotEmpty()) {
                listState.scrollToItem(filtered.size - 1)
            }
        }

        val completedCount = sessionState?.stages?.count { it.status == StageStatus.COMPLETED } ?: 0
        val totalStages = Stage.entries.size.coerceAtLeast(1)
        val progress = (completedCount.toFloat() / totalStages.toFloat()).coerceIn(0f, 1f)
        val currentStageLabel = when {
            sessionState?.failed != null -> "Failed: ${sessionState.failed.stage.label}"
            sessionState?.launched == true -> "Game started"
            sessionState?.current != null -> sessionState.current.label
            else -> "Preparing launch"
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (expanded) Naro.Ink.copy(alpha = 0.94f) else Naro.Ink.copy(alpha = 0.45f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(10.dp),
            contentAlignment = if (expanded) Alignment.Center else Alignment.TopCenter,
        ) {
            Surface(
                modifier = if (expanded) Modifier.fillMaxSize() else Modifier.fillMaxWidth().fillMaxHeight(0.55f),
                shape = Naro.Cut,
                color = Naro.Panel,
                border = BorderStroke(1.dp, Naro.Line),
            ) {
                Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Header row: Log Output title, metadata, stage toggle, expand/collapse, Close, Exit
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, tint = Naro.Ember, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Log Output · ${meta?.baseVersion ?: "Minecraft"} (${meta?.loader ?: "vanilla"})",
                                style = MaterialTheme.typography.titleMedium,
                                color = Naro.Paper,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${meta?.profileName ?: "Profile"} · Java $javaMajor · $rendererName · $currentStageLabel ($completedCount/$totalStages)",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sessionState?.failed != null) Naro.Rust else Naro.PaperDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { showStages = !showStages }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                if (showStages) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle stages",
                                tint = Naro.PaperDim,
                            )
                        }
                        NaroButton(if (expanded) "Collapse" else "Expand", { expanded = !expanded }, kind = ButtonKind.Quiet)
                        NaroButton("Close", onToggleMinimize, kind = ButtonKind.Quiet)
                        NaroButton(if (exited) "Return" else "Cancel", onCancelLaunch, kind = ButtonKind.Danger)
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(Naro.Pill),
                        color = if (sessionState?.failed != null) Naro.Rust else Naro.Ember,
                        trackColor = Naro.Line,
                        strokeCap = StrokeCap.Round,
                    )

                    if (showStages && sessionState != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(Naro.CutSmall)
                                .background(Naro.Ink.copy(alpha = 0.7f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            sessionState.stages.forEach { st ->
                                val (mark, color) = when (st.status) {
                                    StageStatus.COMPLETED -> "✓" to Naro.Lichen
                                    StageStatus.STARTED -> "…" to Naro.Ember
                                    StageStatus.FAILED -> "✗" to Naro.Rust
                                    null -> "·" to Naro.PaperDim
                                }
                                val dur = if (st.startedAt != null && st.endedAt != null) {
                                    " (${"%.2f".format((st.endedAt - st.startedAt) / 1000.0)}s)"
                                } else ""
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(mark, color = color, fontFamily = Naro.Mono, fontSize = 11.sp)
                                    Text(
                                        text = "${st.stage.label}$dur${st.detail?.let { " — $it" } ?: ""}",
                                        color = if (st.status == StageStatus.FAILED) Naro.Rust else if (st.status == null) Naro.PaperDim else Naro.Paper,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Filter & Action bar (horizontally scrollable so nothing clips on small phones)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Severity.entries.forEach { s ->
                            val on = s == minSeverity
                            Box(
                                modifier = Modifier
                                    .clip(Naro.Pill)
                                    .background(if (on) Naro.EmberContainer else Naro.PanelHigh)
                                    .border(0.75.dp, if (on) Naro.Ember else Naro.Line, Naro.Pill)
                                    .clickable { minSeverity = s }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(s.name, style = MaterialTheme.typography.labelSmall, color = if (on) Naro.Ember else Naro.PaperDim)
                            }
                        }

                        Spacer(Modifier.width(4.dp))

                        NaroButton(
                            text = if (autoScroll) "AUTO-SCROLL ON" else "AUTO-SCROLL OFF",
                            onClick = { autoScroll = !autoScroll },
                            kind = if (autoScroll) ButtonKind.Primary else ButtonKind.Quiet,
                            icon = if (autoScroll) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        )
                        NaroButton(
                            text = if (outputEnabled) "OUTPUT ON" else "OUTPUT OFF",
                            onClick = { outputEnabled = !outputEnabled },
                            kind = if (outputEnabled) ButtonKind.Primary else ButtonKind.Quiet,
                        )
                        NaroButton(
                            text = "Copy",
                            onClick = {
                                val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
                                val txt = filtered.joinToString("\n") { "[${fmt.format(Date(it.timestampMs))}] [${it.severity.tag.trim()}] ${it.text}" }
                                onCopyLogs(txt)
                            },
                            kind = ButtonKind.Quiet,
                            icon = Icons.Rounded.ContentCopy,
                        )
                        NaroButton(
                            text = "Export",
                            onClick = {
                                val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
                                val txt = filtered.joinToString("\n") { "[${fmt.format(Date(it.timestampMs))}] [${it.severity.tag.trim()}] ${it.text}" }
                                onExportLogs(txt)
                            },
                            kind = ButtonKind.Quiet,
                            icon = Icons.Rounded.SaveAlt,
                        )
                        NaroButton(
                            text = "Share",
                            onClick = {
                                val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
                                val txt = filtered.joinToString("\n") { "[${fmt.format(Date(it.timestampMs))}] [${it.severity.tag.trim()}] ${it.text}" }
                                onShareLogs(txt)
                            },
                            kind = ButtonKind.Quiet,
                        )
                    }

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Search live JVM / Minecraft output (${filtered.size} lines)") },
                    )

                    // Live streaming log output
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(Naro.CutSmall)
                            .background(Color(0xFF0A0D10))
                            .border(0.75.dp, Naro.Line, Naro.CutSmall),
                    ) {
                        if (!outputEnabled) {
                            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Visual output paused (OUTPUT OFF) · Logs are still captured and saved (${lines.size} lines).",
                                    color = Naro.PaperDim,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else if (filtered.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (lines.isEmpty()) "Waiting for JVM / Minecraft output…" else "No log lines match the current filter.",
                                    color = Naro.PaperDim,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else {
                            val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                itemsIndexed(filtered, key = { _, item -> item.id }) { _, item ->
                                    val color = when (item.severity) {
                                        Severity.FATAL -> Naro.Ember
                                        Severity.ERROR -> Naro.Rust
                                        Severity.WARNING -> Naro.Amber
                                        Severity.INFO -> Naro.Paper
                                        Severity.DEBUG -> Naro.PaperDim
                                    }
                                    Text(
                                        text = "${timeFmt.format(Date(item.timestampMs))} [${item.severity.tag.trim()}] ${item.text}",
                                        color = color,
                                        fontFamily = Naro.Mono,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                    )
                                }
                            }
                        }

                        if (!autoScroll && filtered.isNotEmpty()) {
                            Surface(
                                onClick = { autoScroll = true },
                                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                                shape = Naro.Pill,
                                color = Naro.Ember,
                                contentColor = Naro.Ink,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Text("Latest", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
