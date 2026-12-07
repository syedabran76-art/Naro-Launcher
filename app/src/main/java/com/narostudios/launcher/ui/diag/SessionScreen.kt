package com.narostudios.launcher.ui.diag

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.diag.SessionStatus
import com.narostudios.launcher.diag.SessionSummary
import com.narostudios.launcher.diag.ReportExport
import com.narostudios.launcher.diag.StageStatus
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.theme.Naro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Stage list shared by the Home tracker and the session detail. Every row reflects a recorded event. */
@Composable
fun StageList(s: SessionSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        s.state.stages.forEach { v ->
            val (mark, color) = when (v.status) {
                StageStatus.COMPLETED -> "✓" to Naro.Lichen; StageStatus.STARTED -> "…" to Naro.Ember
                StageStatus.FAILED -> "✗" to Naro.Rust; null -> "·" to Naro.PaperDim
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Text(mark, color = color, fontFamily = Naro.Mono, modifier = Modifier.padding(top = 1.dp))
                Column(Modifier.weight(1f)) {
                    Text(v.stage.label, color = if (v.status == null) Naro.PaperDim else Naro.Paper, style = MaterialTheme.typography.bodyMedium)
                    val dur = if (v.startedAt != null && v.endedAt != null) " (${(v.endedAt - v.startedAt) / 1000.0}s)" else ""
                    v.detail?.let { Text(it + dur, color = if (v.status == StageStatus.FAILED) Naro.Rust else Naro.PaperDim, style = MaterialTheme.typography.labelSmall) }
                        ?: if (dur.isNotEmpty()) Text(dur.trim(), color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall) else Unit
                }
            }
        }
    }
}

@Composable
fun SessionScreen(container: AppContainer, sessionId: String, onBack: () -> Unit, onOpenLogs: (String) -> Unit, onRetry: (String) -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf<SessionSummary?>(null) }
    var report by remember { mutableStateOf("") }
    LaunchedEffect(sessionId) {
        while (true) {
            val (summary, rep) = withContext(Dispatchers.IO) {
                val sum = container.sessions.list().firstOrNull { it.id == sessionId }
                sum to (container.sessions.crashReport(sessionId).takeIf { it.isFile }?.readText() ?: "")
            }
            s = summary; report = rep
            if (summary?.result != null) break
            delay(1000)
        }
    }
    val cur = s
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { ScreenHeader("Launch attempt", "Details") }; NaroButton("Back", onBack, kind = ButtonKind.Quiet) } }
        if (cur == null) { item { Text("Session not found (it may have been cleared).", color = Naro.PaperDim) }; return@LazyColumn }
        val m = cur.meta; val r = cur.result
        item {
            val (tone, title) = when (cur.status) {
                SessionStatus.SUCCESS -> BannerTone.Info to "Game ran and exited normally"
                SessionStatus.RUNNING -> BannerTone.Info to "In progress (no result recorded yet)"
                SessionStatus.FAILED -> BannerTone.Error to "Launch failed"
                SessionStatus.CRASHED -> BannerTone.Error to "Game crashed"
                SessionStatus.UNKNOWN -> BannerTone.Warning to "Outcome unknown"
            }
            Banner(title, buildString {
                m?.let { append("${it.baseVersion} (${it.loader}) · ${it.profileType} profile · started ${SimpleDateFormat("MMM d HH:mm:ss", Locale.US).format(Date(it.startedAt))}\n") }
                if (r != null) { append(r.reason ?: "No reason recorded"); append("\nCause: ${r.causeLabel ?: "Unknown"}${if (r.causeIdentified) "" else " (not identified)"}") }
                append("\nLast completed stage: ${cur.state.lastCompleted?.label ?: "none"}")
            }, tone)
        }
        item { SectionLabel("Launch stages") }
        item { Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) { StageList(cur) } } }
        if (cur.status != SessionStatus.SUCCESS) {
            item { SectionLabel("Actions") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NaroButton("View logs", { onOpenLogs(cur.id) }, kind = ButtonKind.Quiet)
                    NaroButton("Copy details", { clipboard.setText(AnnotatedString(report.ifEmpty { "No report was generated for this session." }.take(100_000))) }, kind = ButtonKind.Quiet, enabled = report.isNotEmpty())
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NaroButton("Export report", { scope.launch { ReportExport.shareText(ctx, ReportExport.fileName("naro-crash"), report) } }, kind = ButtonKind.Quiet, enabled = report.isNotEmpty())
                    m?.let { NaroButton("Retry launch", { onRetry(it.instanceId) }) }
                }
            }
        }
        if (report.isNotEmpty()) {
            item { SectionLabel("Report preview") }
            item { Panel(Modifier.fillMaxWidth()) { Text(report.take(6000), color = Naro.PaperDim, fontFamily = Naro.Mono, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(12.dp)) } }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
