package com.narostudios.launcher.ui.logs

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.diag.LogEntry
import com.narostudios.launcher.diag.LogFormat
import com.narostudios.launcher.diag.LogReader
import com.narostudios.launcher.diag.Redactor
import com.narostudios.launcher.diag.ReportExport
import com.narostudios.launcher.diag.SessionSummary
import com.narostudios.launcher.diag.Severity
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/** Where entries come from. Sessions merge launcher, engine and Minecraft output for one launch attempt. */
sealed interface LogSource {
    val label: String
    data class Session(val id: String, override val label: String) : LogSource
    data object LauncherUi : LogSource { override val label = "Launcher (UI process)" }
    data object GameProcess : LogSource { override val label = "Game process (all launches)" }
}

class LogsViewModel(private val c: AppContainer, initialSession: String?) : ViewModel() {
    val sessions = MutableStateFlow<List<SessionSummary>>(emptyList())
    val source = MutableStateFlow<LogSource>(LogSource.LauncherUi)
    val entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val minSeverity = MutableStateFlow(Severity.DEBUG)
    val component = MutableStateFlow<String?>(null)
    val query = MutableStateFlow("")
    val autoScroll = MutableStateFlow(true)
    val paused = MutableStateFlow(false)
    val visibleLimit = MutableStateFlow(500)
    val selected = MutableStateFlow<Set<Int>>(emptySet())       // indices into the *filtered* list's absolute positions
    val message = MutableStateFlow<Pair<BannerTone, String>?>(null)
    private var lastStamp = ""

    init {
        viewModelScope.launch(Dispatchers.IO) {
            refreshSessionsBlocking()
            val latest = sessions.value.firstOrNull()
            source.value = when {
                initialSession != null ->
                    sessions.value.firstOrNull { it.id == initialSession }
                        ?.let { LogSource.Session(it.id, describe(it)) }
                        ?: LogSource.LauncherUi
                latest != null -> LogSource.Session(latest.id, describe(latest))
                else -> LogSource.LauncherUi
            }
            reloadBlocking(force = true)
            while (isActive) {
                delay(2_000)
                if (!paused.value) {
                    refreshSessionsBlocking()
                    reloadBlocking(force = false)
                }
            }
        }
    }

    fun describe(s: SessionSummary): String {
        val t = SimpleDateFormat("MMM d HH:mm:ss", Locale.US).format(java.util.Date(s.meta?.startedAt ?: 0L))
        return "$t · ${s.meta?.baseVersion ?: "?"} · ${s.status.name.lowercase()}"
    }

    suspend fun openSession(id: String) {
        val l = withContext(Dispatchers.IO) { c.sessions.list() }
        sessions.value = l
        l.firstOrNull { it.id == id }?.let { choose(LogSource.Session(it.id, describe(it))) }
    }

    fun refreshSessions() {
        viewModelScope.launch(Dispatchers.IO) { refreshSessionsBlocking() }
    }

    private fun refreshSessionsBlocking() {
        sessions.value = try { c.sessions.list() } catch (_: Exception) { emptyList() }
    }

    private fun files(src: LogSource): List<File> = when (src) {
        is LogSource.Session -> listOf(c.sessions.sessionLog(src.id))
        LogSource.LauncherUi -> (1..3).reversed().map { File(c.logsDir, "launcher-main.$it.log") } + File(c.logsDir, "launcher-main.log")
        LogSource.GameProcess -> (1..3).reversed().map { File(c.logsDir, "launcher-game.$it.log") } + File(c.logsDir, "launcher-game.log")
    }

    /** File metadata and log reads are performed on IO. */
    private fun reloadBlocking(force: Boolean) {
        val src = source.value
        val stamp = buildString {
            for (f in files(src)) {
                val len = try { if (f.isFile) f.length() else -1L } catch (_: Exception) { -1L }
                val mod = try { if (f.isFile) f.lastModified() else 0L } catch (_: Exception) { 0L }
                append(f.name).append(':').append(len).append(':').append(mod).append('|')
            }
        }
        if (!force && stamp == lastStamp) return
        lastStamp = stamp
        entries.value = try { LogReader.read(files(src)) } catch (_: Exception) { emptyList() }
    }

    suspend fun reload(force: Boolean) =
        withContext(Dispatchers.IO) { reloadBlocking(force) }

    fun choose(src: LogSource) { source.value = src; selected.value = emptySet(); component.value = null; visibleLimit.value = 500; viewModelScope.launch(Dispatchers.IO) { reloadBlocking(true) } }

    fun filtered(): List<LogEntry> {
        val q = query.value.trim()
        return entries.value.filter { e ->
            e.severity.ordinal >= minSeverity.value.ordinal && (component.value == null || e.component == component.value) &&
                (q.isEmpty() || e.message.contains(q, true) || e.component.contains(q, true) || (e.stack?.contains(q, true) == true))
        }
    }

    fun toggle(i: Int) { selected.value = if (i in selected.value) selected.value - i else selected.value + i }

    /** Full, unfiltered text of the current source (read from disk, redacted), for export/share. */
    suspend fun fullText(): String = withContext(Dispatchers.IO) {
        Redactor.redact(files(source.value).filter { it.isFile }.joinToString("\n") { it.readText() })
    }

    fun clearAll() {
        viewModelScope.launch(Dispatchers.IO) {
            c.sessions.clearAll()
            c.logsDir.listFiles { f -> f.isFile && f.name.startsWith("launcher-") }?.forEach { it.delete() }
            entries.value = emptyList(); selected.value = emptySet(); lastStamp = ""
            refreshSessions()
            message.value = BannerTone.Info to "Logs and launch sessions cleared. New entries will appear as the launcher runs."
        }
    }

    fun say(t: BannerTone, m: String) { message.value = t to m }
    fun dismiss() { message.value = null }
    fun reportText(): suspend () -> String = { ReportExport.diagnosticReport(c) }
}

@Composable
fun LogsScreen(container: AppContainer, initialSession: String?, onBack: () -> Unit) {
    val vm = naroViewModel(container) { LogsViewModel(it, initialSession) }
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val entries by vm.entries.collectAsState()
    val sev by vm.minSeverity.collectAsState()
    val comp by vm.component.collectAsState()
    val query by vm.query.collectAsState()
    val auto by vm.autoScroll.collectAsState()
    val paused by vm.paused.collectAsState()
    val limit by vm.visibleLimit.collectAsState()
    val selected by vm.selected.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val source by vm.source.collectAsState()
    val message by vm.message.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val filtered = remember(entries, sev, comp, query) { vm.filtered() }
    val shown = remember(filtered, limit) { filtered.takeLast(limit) }
    val hidden = (filtered.size - shown.size).coerceAtLeast(0)
    val components = remember(entries) { entries.map { it.component }.distinct().sorted() }
    val listState = rememberLazyListState()

    LaunchedEffect(initialSession) { initialSession?.let { vm.openSession(it) } }

    LaunchedEffect(shown.size, auto, paused) {
        if (!auto || paused || shown.isEmpty()) return@LaunchedEffect
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        val target = listState.layoutInfo.totalItemsCount - 1
        if (target >= 0 && (lastVisible < 0 || lastVisible >= target - 3)) {
            listState.scrollToItem(target)
        }
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = vm.fullText()
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                        ?: error("Could not open the destination")
                }
                vm.say(BannerTone.Info, "Exported ${text.length / 1024} KB of logs.")
            } catch (e: Exception) {
                vm.say(BannerTone.Error, "Export failed: ${e.message}")
            }
        }
    }

    // ONE LazyColumn for the whole screen: filters + log lines scroll together.
    // This avoids weight/nested-scroll bugs that left an empty non-scrollable region.
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        state = listState,
        userScrollEnabled = true,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ScreenHeader("Diagnostics", "Logs") }
                NaroButton("Back", onBack, kind = ButtonKind.Quiet)
            }
        }
        message?.let { (tone, m) ->
            item(key = "banner") {
                Banner(if (tone == BannerTone.Error) "Something went wrong" else "Done", m, tone) {
                    NaroButton("OK", vm::dismiss, kind = ButtonKind.Quiet)
                }
            }
        }
        item(key = "source") {
            Box {
                Panel(Modifier.fillMaxWidth(), onClick = { menu = true }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("SOURCE", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim)
                            Text(source.label, color = Naro.Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("▾", color = Naro.Ember)
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(LogSource.LauncherUi.label) },
                        onClick = { vm.choose(LogSource.LauncherUi); menu = false },
                    )
                    DropdownMenuItem(
                        text = { Text(LogSource.GameProcess.label) },
                        onClick = { vm.choose(LogSource.GameProcess); menu = false },
                    )
                    sessions.forEachIndexed { i, s ->
                        DropdownMenuItem(
                            text = { Text((if (i == 0) "Latest · " else "") + vm.describe(s)) },
                            onClick = {
                                vm.choose(LogSource.Session(s.id, vm.describe(s)))
                                menu = false
                            },
                        )
                    }
                }
            }
        }
        item(key = "severity") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Severity.entries.forEach { s ->
                    NaroButton(
                        s.name,
                        { vm.minSeverity.value = s },
                        kind = if (s == sev) ButtonKind.Primary else ButtonKind.Quiet,
                    )
                }
            }
        }
        item(key = "components") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NaroButton(
                    "All",
                    { vm.component.value = null },
                    kind = if (comp == null) ButtonKind.Primary else ButtonKind.Quiet,
                )
                components.forEach { cName ->
                    NaroButton(
                        cName,
                        { vm.component.value = cName },
                        kind = if (comp == cName) ButtonKind.Primary else ButtonKind.Quiet,
                    )
                }
            }
        }
        item(key = "search") {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.query.value = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Search logs") },
            )
        }
        item(key = "toggles") {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Auto-scroll", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                Switch(checked = auto, onCheckedChange = { vm.autoScroll.value = it })
                Text("Pause", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                Switch(checked = paused, onCheckedChange = { vm.paused.value = it })
                Spacer(Modifier.weight(1f))
                Text("${shown.size}/${filtered.size}", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
            }
        }
        item(key = "actions") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NaroButton("Copy selected", {
                    val picked = selected.mapNotNull { i -> shown.getOrNull(i) }
                    if (picked.isEmpty()) vm.say(BannerTone.Error, "Select one or more lines first.")
                    else {
                        clipboard.setText(AnnotatedString(picked.joinToString("\n") { LogFormat.format(it) }))
                        vm.say(BannerTone.Info, "Copied ${picked.size} entries.")
                    }
                }, kind = ButtonKind.Quiet)
                NaroButton("Export", { exporter.launch(ReportExport.fileName("naro-logs")) }, kind = ButtonKind.Quiet)
                NaroButton("Share", {
                    scope.launch { ReportExport.shareText(ctx, ReportExport.fileName("naro-logs"), vm.fullText()) }
                }, kind = ButtonKind.Quiet)
                NaroButton("Report", {
                    scope.launch { ReportExport.shareText(ctx, ReportExport.fileName("naro-report"), vm.reportText()()) }
                }, kind = ButtonKind.Quiet)
                NaroButton("Clear", { confirmClear = true }, kind = ButtonKind.Danger)
            }
        }
        if (hidden > 0) {
            item(key = "load_earlier") {
                NaroButton(
                    "Load earlier ($hidden hidden)",
                    { vm.visibleLimit.value = limit + 500 },
                    Modifier.fillMaxWidth(),
                    kind = ButtonKind.Quiet,
                )
            }
        }
        if (shown.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    if (entries.isEmpty()) "No log entries yet" else "Nothing matches the filters",
                    if (entries.isEmpty()) {
                        when (source) {
                            LogSource.LauncherUi ->
                                "Switch SOURCE to Game process or a launch session to see JVM / Minecraft output."
                            LogSource.GameProcess ->
                                "No game-process log yet. Launch once, then reopen Logs."
                            else -> "Entries appear as the launcher runs."
                        }
                    } else {
                        "Lower the severity filter or clear the search."
                    },
                )
            }
        } else {
            items(
                count = shown.size,
                key = { i -> "log-${shown[i].timeMillis}-${shown[i].component}-${i}" },
            ) { i ->
                val e = shown[i]
                val on = i in selected
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.toggle(i) }
                        .background(if (on) Naro.PanelHigh else Color.Transparent)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(sevColorText(e.severity), color = sevColor(e.severity), style = MaterialTheme.typography.labelSmall)
                        Text(
                            SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(java.util.Date(e.timeMillis)),
                            color = Naro.PaperDim,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(e.component, color = Naro.Lichen, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(
                        e.message,
                        color = Naro.Paper,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = Naro.Mono,
                    )
                    e.stack?.let { st ->
                        val lines = st.lines()
                        Text(
                            lines.take(6).joinToString("\n") +
                                if (lines.size > 6) "\n… (+${lines.size - 6} more)" else "",
                            color = Naro.Rust,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = Naro.Mono,
                        )
                    }
                }
            }
        }
        item(key = "bottom_pad") { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all logs?") },
            text = {
                Text("This permanently deletes every launch session, crash report and launcher log on this device.")
            },
            confirmButton = {
                TextButton({ confirmClear = false; vm.clearAll() }) { Text("Clear", color = Naro.Rust) }
            },
            dismissButton = {
                TextButton({ confirmClear = false }) { Text("Cancel") }
            },
        )
    }
}

private fun sevColor(s: Severity) = when (s) {
    Severity.DEBUG -> Naro.PaperDim
    Severity.INFO -> Naro.Paper
    Severity.WARNING -> Naro.Amber
    Severity.ERROR -> Naro.Rust
    Severity.FATAL -> Naro.Ember
}

private fun sevColorText(s: Severity) = s.tag.trim()
