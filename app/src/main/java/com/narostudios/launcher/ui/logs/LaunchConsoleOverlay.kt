package com.narostudios.launcher.ui.logs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.narostudios.launcher.diag.SessionMeta
import com.narostudios.launcher.diag.SessionState
import com.narostudios.launcher.diag.Severity
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.theme.NaroTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ANSI_ESCAPE_REGEX = Regex("\u001B\\[[0-9;]*[A-Za-z]")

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
            return@NaroTheme
        }

        var autoScroll by remember { mutableStateOf(true) }
        var outputEnabled by remember { mutableStateOf(true) }
        val listState = rememberLazyListState()

        LaunchedEffect(listState.isScrollInProgress) {
            if (listState.isScrollInProgress) {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                if (lastVisible < (lines.size - 2).coerceAtLeast(0)) {
                    autoScroll = false
                }
            }
        }

        LaunchedEffect(lines.size, autoScroll, outputEnabled) {
            if (autoScroll && outputEnabled && lines.isNotEmpty()) {
                listState.scrollToItem(lines.size - 1)
            }
        }

        val currentStageLabel = when {
            sessionState?.failed != null -> "Failed: ${sessionState.failed.stage.label}"
            sessionState?.launched == true -> "Game running"
            sessionState?.current != null -> sessionState.current.label
            else -> "${meta?.baseVersion ?: "Minecraft"} · Starting…"
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xD90B1120))
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Column(Modifier.fillMaxSize()) {
                // Pro terminal top bar: "Log Output:" | AUTO-SCROLL | OUTPUT | COPY | X
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xF0151E32))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Log Output:  $currentStageLabel",
                        color = Color(0xFFF1F5F9),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    ZalithLogToggleButton(
                        label = if (autoScroll) "AUTO-SCROLL: ON" else "AUTO-SCROLL: OFF",
                        active = autoScroll,
                        onClick = { autoScroll = !autoScroll },
                    )
                    ZalithLogToggleButton(
                        label = if (outputEnabled) "OUTPUT: ON" else "OUTPUT: OFF",
                        active = outputEnabled,
                        onClick = { outputEnabled = !outputEnabled },
                    )
                    ZalithLogToggleButton(
                        label = "COPY",
                        active = false,
                        onClick = {
                            onCopyLogs(lines.joinToString("\n") { it.text })
                        },
                    )
                    IconButton(onClick = onToggleMinimize, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Log Output", tint = Color.White)
                    }
                }

                // Live streaming console output (monochrome)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (outputEnabled) {
                        if (lines.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    "Waiting for JVM & Minecraft output…",
                                    color = Color(0xFF94A3B8),
                                    fontFamily = Naro.Mono,
                                    fontSize = 12.sp,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                itemsIndexed(lines, key = { _, item -> item.id }) { _, item ->
                                    val cleanText = remember(item.text) {
                                        item.text.replace(ANSI_ESCAPE_REGEX, "")
                                    }
                                    val color = if (item.severity == Severity.DEBUG) Color(0xFF94A3B8) else Color(0xFFF1F5F9)
                                    Text(
                                        text = cleanText,
                                        color = color,
                                        fontWeight = if (item.severity >= Severity.ERROR) FontWeight.SemiBold else FontWeight.Normal,
                                        fontFamily = Naro.Mono,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                if (exited || sessionState?.failed != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xF0151E32))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        NaroButton(
                            "Share Logs",
                            { onShareLogs(lines.joinToString("\n") { it.text }) },
                            kind = ButtonKind.Quiet,
                        )
                        NaroButton("Return to Launcher", onCancelLaunch, kind = ButtonKind.Danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun ZalithLogToggleButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = Color(0xFF26334D),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            )
            Box(
                Modifier
                    .height(2.dp)
                    .width(76.dp)
                    .background(if (active) Color(0xFF3B82F6) else Color.Transparent),
            )
        }
    }
}
