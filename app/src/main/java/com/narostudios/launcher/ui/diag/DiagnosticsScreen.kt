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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.diag.AndroidDiagnosticsEnv
import com.narostudios.launcher.diag.CheckResult
import com.narostudios.launcher.diag.CheckStatus
import com.narostudios.launcher.diag.DiagnosticsRunner
import com.narostudios.launcher.diag.NaroLog
import com.narostudios.launcher.diag.ReportExport
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class DiagnosticsViewModel(private val c: AppContainer) : ViewModel() {
    val results = MutableStateFlow<List<CheckResult>?>(null)
    val running = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    fun run() {
        if (running.value) return
        running.value = true; error.value = null
        viewModelScope.launch {
            try {
                NaroLog.i("Diagnostics", "Running device diagnostics")
                val r = DiagnosticsRunner.run(AndroidDiagnosticsEnv.create(c))
                r.forEach { NaroLog.log(when (it.status) { CheckStatus.PASS -> com.narostudios.launcher.diag.Severity.INFO; CheckStatus.FAIL -> com.narostudios.launcher.diag.Severity.ERROR; else -> com.narostudios.launcher.diag.Severity.WARNING }, "Diagnostics", "${it.status} ${it.title}: ${it.detail}") }
                results.value = r
            } catch (e: Exception) { NaroLog.e("Diagnostics", "Diagnostics run failed", e); error.value = e.message ?: e.javaClass.simpleName }
            running.value = false
        }
    }
    suspend fun report() = ReportExport.diagnosticReport(c, results.value)
}

@Composable
fun DiagnosticsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm = naroViewModel(container) { DiagnosticsViewModel(it) }
    val results by vm.results.collectAsState()
    val running by vm.running.collectAsState()
    val error by vm.error.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (vm.results.value == null) vm.run() }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ScreenHeader("Tuning", "Device diagnostics") }
                NaroButton("Back", onBack, kind = ButtonKind.Quiet)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NaroButton(if (running) "Running…" else "Run diagnostics", vm::run, enabled = !running)
                NaroButton("Share report", { scope.launch { ReportExport.shareText(ctx, ReportExport.fileName("naro-diagnostics"), vm.report()) } }, kind = ButtonKind.Quiet, enabled = results != null)
            }
        }
        if (running) item { ProgressStrip(null) }
        error?.let { e -> item { Banner("Diagnostics failed to run", e, BannerTone.Error) } }
        val r = results
        if (r != null) {
            val fail = r.count { it.status == CheckStatus.FAIL }; val warn = r.count { it.status == CheckStatus.WARNING }; val skip = r.count { it.status == CheckStatus.SKIPPED }
            item {
                Banner(if (fail > 0) "$fail check(s) failed" else if (warn > 0) "Passed with $warn warning(s)" else "All performed checks passed",
                    "${r.count { it.status == CheckStatus.PASS }} passed · $warn warnings · $fail failed · $skip skipped (skipped checks are not counted as passes)",
                    if (fail > 0) BannerTone.Error else if (warn > 0 || skip > 0) BannerTone.Warning else BannerTone.Info)
            }
            items(r, key = { it.id }) { c ->
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(c.title, color = Naro.Paper, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Tag(c.status.name, when (c.status) { CheckStatus.PASS -> Naro.Lichen; CheckStatus.WARNING -> Naro.Amber; CheckStatus.FAIL -> Naro.Rust; CheckStatus.SKIPPED -> Naro.PaperDim })
                        }
                        Text(c.detail, color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
