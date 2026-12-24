package com.narostudios.launcher.ui.logs

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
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
    private var initialized = false
    private val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = c.sessions.list()
            sessions.value = loaded
            val latest = loaded.firstOrNull()
            source.value = when {
                initialSession != null -> loaded.firstOrNull { it.id == initialSession }?.let { LogSource.Session(it.id, describe(it)) } ?: LogSource.LauncherUi
                latest != null -> LogSource.Session(latest.id, describe(latest))
                else -> LogSource.LauncherUi
            }
            initialized = true
            reload(force = true)
        }
    }

    /** Called by the screen only while Lifecycle is at least STARTED, preventing background polling/ANR churn. */
    suspend fun pollOnce() {
        if (!initialized || paused.value) return
        if (!refreshing.compareAndSet(false, true)) return
        try {
            val list = withContext(Dispatchers.IO) { c.sessions.list() }
            if (list != sessions.value) sessions.value = list
            reload(force = false)
        } finally {
            refreshing.set(false)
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
        if (!refreshing.compareAndSet(false, true)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                sessions.value = c.sessions.list()
            } finally {
                refreshing.set(false)
            }
        }
    }

    private fun files(src: LogSource): List<File> = when (src) {
        is LogSource.Session -> listOf(c.sessions.sessionLog(src.id))
        LogSource.LauncherUi -> (1..3).reversed().map { File(c.logsDir, "launcher-main.$it.log") } + File(c.logsDir, "launcher-main.log")
        LogSource.GameProcess -> (1..3).reversed().map { File(c.logsDir, "launcher-game.$it.log") } + File(c.logsDir, "launcher-game.log")
    }

    /** Only re-reads when file sizes/timestamps changed; all disk stat calls run on Dispatchers.IO. */
    suspend fun reload(force: Boolean) {
        val src = source.value
        val result = withContext(Dispatchers.IO) {
            val fs = files(src)
            val stamp = fs.joinToString { "${it.name}:${it.length()}:${it.lastModified()}" }
            if (!force && stamp == lastStamp) null else stamp to LogReader.read(fs)
        } ?: return
        lastStamp = result.first
        entries.value = result.second
    }

    fun choose(src: LogSource) {
        source.value = src
        selected.value = emptySet()
        component.value = null
        visibleLimit.value = 500
        viewModelScope.launch { reload(true) }
    }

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
            sessions.value = c.sessions.list()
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
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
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
    val hidden = filtered.size - shown.size
    val components = remember(entries) { entries.map { it.component }.distinct().sorted() }
    val listState = rememberLazyListState()
    LaunchedEffect(initialSession) { initialSession?.let { vm.openSession(it) } }
    LaunchedEffect(lifecycleOwner, vm) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                vm.pollOnce()
                delay(2000)
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            val total = listState.layoutInfo.totalItemsCount
            val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (total > 0 && lastVis < total - 2 && auto) {
                vm.autoScroll.value = false
            }
        }
    }

    LaunchedEffect(shown.size, auto, paused) {
        if (auto && !paused && shown.isNotEmpty()) {
            val target = listState.layoutInfo.totalItemsCount - 1
            if (target >= 0) listState.scrollToItem(target)
        }
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = vm.fullText()
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("Could not open the destination") }
                vm.say(BannerTone.Info, "Exported ${text.length / 1024} KB of logs.")
            } catch (e: Exception) { vm.say(BannerTone.Error, "Export failed: ${e.message}") }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ScreenHeader("Diagnostics", "Logs") }
                NaroButton("Back", onBack, kind = ButtonKind.Quiet)
            }
        }
        message?.let { (tone, m) ->
            item(key = "notice") {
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
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(LogSource.LauncherUi.label) }, onClick = { vm.choose(LogSource.LauncherUi); menu = false })
                    DropdownMenuItem(text = { Text(LogSource.GameProcess.label) }, onClick = { vm.choose(LogSource.GameProcess); menu = false })
                    sessions.forEachIndexed { i, s ->
                        DropdownMenuItem(
                            text = { Text((if (i == 0) "Latest · " else "") + vm.describe(s)) },
                            onClick = { vm.choose(LogSource.Session(s.id, vm.describe(s))); menu = false },
                        )
                    }
                }
            }
        }
        item(key = "severity") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(Severity.entries) { s ->
                    NaroButton(s.name, { vm.minSeverity.value = s }, kind = if (s == sev) ButtonKind.Primary else ButtonKind.Quiet)
                }
            }
        }
        item(key = "components") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { NaroButton("All components", { vm.component.value = null }, kind = if (comp == null) ButtonKind.Primary else ButtonKind.Quiet) }
                items(components) { cName ->
                    NaroButton(cName, { vm.component.value = cName }, kind = if (comp == cName) ButtonKind.Primary else ButtonKind.Quiet)
                }
            }
        }
        item(key = "search") {
            OutlinedTextField(query, { vm.query.value = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search logs") })
        }
        item(key = "toggles") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Auto-scroll", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                Switch(auto, { vm.autoScroll.value = it })
                Text("Pause", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                Switch(paused, { vm.paused.value = it })
                Spacer(Modifier.weight(1f))
                Mono("${shown.size}/${filtered.size}", Naro.PaperDim)
            }
        }
        item(key = "actions") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    NaroButton("Copy ${if (selected.isEmpty()) "visible" else "${selected.size} selected"}", {
                        val picked = if (selected.isEmpty()) shown else selected.sorted().mapNotNull { shown.getOrNull(it) }
                        clipboard.setText(AnnotatedString(Redactor.redact(picked.joinToString("\n") { LogFormat.format(it) })))
                        vm.say(BannerTone.Info, "Copied ${picked.size} entries.")
                    }, kind = ButtonKind.Quiet)
                }
                item { NaroButton("Export .txt", { exporter.launch(ReportExport.fileName("naro-logs")) }, kind = ButtonKind.Quiet) }
                item { NaroButton("Share logs", { scope.launch { ReportExport.shareText(ctx, ReportExport.fileName("naro-logs"), vm.fullText()) } }, kind = ButtonKind.Quiet) }
                item { NaroButton("Share report", { scope.launch { ReportExport.shareText(ctx, ReportExport.fileName("naro-report"), vm.reportText()()) } }, kind = ButtonKind.Quiet) }
                item { NaroButton("Clear", { confirmClear = true }, kind = ButtonKind.Danger) }
            }
        }

        if (shown.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    if (entries.isEmpty()) "No log entries yet" else "Nothing matches the filters",
                    if (entries.isEmpty()) "Entries appear here as the launcher runs and when you launch a game." else "Lower the severity filter or clear the search.",
                )
            }
        } else {
            if (hidden > 0) {
                item(key = "load_earlier") {
                    NaroButton("Load earlier ($hidden hidden)", { vm.visibleLimit.value = limit + 500 }, Modifier.fillMaxWidth(), kind = ButtonKind.Quiet)
                }
            }
            items(shown.size, key = { i -> "log:$i:${shown[i].timeMillis}:${shown[i].component}" }) { i ->
                val e = shown[i]
                val on = i in selected
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.toggle(i) }
                        .background(if (on) Naro.PanelHigh else Naro.Ink)
                        .padding(vertical = 4.dp, horizontal = 6.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(sevColorText(e.severity), color = sevColor(e.severity), style = MaterialTheme.typography.labelSmall)
                        Text(SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(java.util.Date(e.timeMillis)), color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                        Text(e.component, color = Naro.Lichen, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(e.message, color = Naro.Paper, style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis, fontFamily = Naro.Mono)
                    e.stack?.let { st ->
                        val lines = st.lines()
                        Text(
                            lines.take(4).joinToString("\n") + if (lines.size > 4) "\n… (+${lines.size - 4} more lines; included in copy/export)" else "",
                            color = Naro.Rust,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = Naro.Mono,
                        )
                    }
                }
            }
        }
        item(key = "bottom_spacer") { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear all logs?") },
        text = { Text("This permanently deletes every launch session, crash report and launcher log stored on this device. Exported files are not affected.") },
        confirmButton = { TextButton({ confirmClear = false; vm.clearAll() }) { Text("Clear", color = Naro.Rust) } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } },
    )
}

private fun sevColor(s: Severity) = when (s) { Severity.DEBUG -> Naro.PaperDim; Severity.INFO -> Naro.Paper; Severity.WARNING -> Naro.Amber; Severity.ERROR -> Naro.Rust; Severity.FATAL -> Naro.Ember }
private fun sevColorText(s: Severity) = s.tag.trim()
