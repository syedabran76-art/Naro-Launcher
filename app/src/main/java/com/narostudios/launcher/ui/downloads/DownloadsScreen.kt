package com.narostudios.launcher.ui.downloads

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.data.db.DownloadEntity
import com.narostudios.launcher.launcher.downloads.DownloadState
import com.narostudios.launcher.launcher.downloads.InstallQueue
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.formatBytes
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.LocalNaroColors
import com.narostudios.launcher.ui.theme.Naro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DownloadsViewModel(private val c: AppContainer) : ViewModel() {
    val downloads = c.db.downloads().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun cancel(id: String) = viewModelScope.launch { InstallQueue.cancel(c, id) }
    fun clearFinished() = viewModelScope.launch { c.db.downloads().clearFinished() }
    fun retry(id: String) = viewModelScope.launch {
        val row = c.db.downloads().get(id) ?: return@launch
        InstallQueue.cancel(c, id)
        // Parse install:* ids back into InstallQueue requests.
        when {
            id.startsWith("install:") && id.count { it == ':' } == 1 -> {
                val version = id.removePrefix("install:")
                InstallQueue.vanilla(c, version)
            }
            id.startsWith("install:") -> {
                // install:mc:loaderVersion — loader type is not embedded; user must retry from Versions.
                notice.value = "Retry this loader install from the Versions screen (loader type is not stored in the job id)."
            }
            else -> notice.value = "Cannot auto-retry this job. Start it again from Versions or Mods."
        }
    }
    val notice = MutableStateFlow<String?>(null)
}

@Composable
fun DownloadsScreen(container: AppContainer) {
    val vm = naroViewModel(container) { DownloadsViewModel(it) }
    val list by vm.downloads.collectAsState()
    val colors = LocalNaroColors.current
    val active = list.filter { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }
    val failed = list.filter { it.state == DownloadState.FAILED }
    val done = list.filter { it.state == DownloadState.DONE || it.state == DownloadState.CANCELLED }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader("Downloads", "Active transfers and install jobs") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tag("${active.size} active", colors.accent)
                if (failed.isNotEmpty()) Tag("${failed.size} failed", colors.danger)
                Tag("${done.size} finished", colors.textDim)
                Spacer(Modifier.weight(1f))
                if (done.isNotEmpty() || failed.isNotEmpty()) {
                    NaroButton("Clear finished", onClick = { vm.clearFinished() }, kind = ButtonKind.Quiet)
                }
            }
        }
        if (list.isEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(20.dp)) {
                        Text("No downloads yet", style = MaterialTheme.typography.titleMedium, color = colors.text)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Install a version from the Versions screen. Progress, speed, and cancellation appear here and in the system notification.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textDim,
                        )
                    }
                }
            }
        }
        items(list, key = { it.id }) { d -> DownloadRow(d, onCancel = { vm.cancel(d.id) }, onRetry = { vm.retry(d.id) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun DownloadRow(d: DownloadEntity, onCancel: () -> Unit, onRetry: () -> Unit = {}) {
    val colors = LocalNaroColors.current
    val progress = if (d.bytesTotal > 0) (d.bytesDone.toFloat() / d.bytesTotal).coerceIn(0f, 1f) else 0f
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.label.ifBlank { d.id }, style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.weight(1f))
                Tag(
                    d.state.name,
                    when (d.state) {
                        DownloadState.RUNNING -> colors.accent
                        DownloadState.QUEUED -> colors.warning
                        DownloadState.FAILED -> colors.danger
                        DownloadState.DONE -> colors.success
                        else -> colors.textDim
                    },
                )
            }
            if (d.state == DownloadState.RUNNING || d.state == DownloadState.QUEUED) {
                ProgressStrip(progress)
                Row {
                    Mono("${formatBytes(d.bytesDone)} / ${if (d.bytesTotal > 0) formatBytes(d.bytesTotal) else "…"}")
                    Spacer(Modifier.weight(1f))
                    if (d.speedBps > 0) Mono("${formatBytes(d.speedBps)}/s")
                }
            }
            if (d.state == DownloadState.FAILED && !d.error.isNullOrBlank()) {
                Text(d.error!!, style = MaterialTheme.typography.bodyMedium, color = colors.danger)
            }
            if (d.state == DownloadState.RUNNING || d.state == DownloadState.QUEUED) {
                NaroButton("Cancel", onClick = onCancel, kind = ButtonKind.Danger)
            }
            if (d.state == DownloadState.FAILED) {
                NaroButton("Retry", onClick = onRetry, kind = ButtonKind.Quiet)
            }
        }
    }
}
