package com.narostudios.launcher.ui.downloads

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.data.db.DownloadEntity
import com.narostudios.launcher.launcher.downloads.DownloadState
import com.narostudios.launcher.launcher.downloads.InstallQueue
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.theme.Naro
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val downloads by container.db.downloads().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())

    val active = downloads.filter { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }
    val failed = downloads.filter { it.state == DownloadState.FAILED }
    val completed = downloads.filter { it.state == DownloadState.DONE || it.state == DownloadState.CANCELLED }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Download Manager", style = MaterialTheme.typography.headlineMedium, color = Naro.Paper)
                    Text(
                        text = "${active.size} active · ${failed.size} failed · ${completed.size} finished",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Naro.PaperDim,
                    )
                }
                if (completed.isNotEmpty() || failed.isNotEmpty()) {
                    NaroButton(
                        text = "Clear Finished",
                        onClick = { scope.launch { container.db.downloads().clearFinished() } },
                        kind = ButtonKind.Quiet,
                        icon = Icons.Rounded.DeleteSweep,
                    )
                }
            }
        }

        if (downloads.isEmpty()) {
            item {
                EmptyState(
                    title = "No downloads yet",
                    body = "Install a Minecraft version from Versions or a mod from Mods to track real-time progress here.",
                )
            }
        } else {
            if (active.isNotEmpty()) {
                item { SectionLabel("Active Downloads") }
                items(active, key = { it.id }) { item ->
                    DownloadItemCard(
                        item = item,
                        onCancel = { scope.launch { InstallQueue.cancel(container, item.id) } },
                    )
                }
            }
            if (failed.isNotEmpty()) {
                item { SectionLabel("Failed Downloads") }
                items(failed, key = { it.id }) { item ->
                    DownloadItemCard(
                        item = item,
                        onCancel = { scope.launch { InstallQueue.cancel(container, item.id) } },
                    )
                }
            }
            if (completed.isNotEmpty()) {
                item { SectionLabel("Completed") }
                items(completed, key = { it.id }) { item ->
                    DownloadItemCard(
                        item = item,
                        onCancel = {},
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadItemCard(
    item: DownloadEntity,
    onCancel: () -> Unit,
) {
    val isRunning = item.state == DownloadState.RUNNING || item.state == DownloadState.QUEUED
    val isFailed = item.state == DownloadState.FAILED
    val progress = if (item.bytesTotal > 0) (item.bytesDone.toFloat() / item.bytesTotal.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = Naro.Cut,
        color = Naro.Panel,
        border = BorderStroke(1.dp, if (isFailed) Naro.Rust.copy(alpha = 0.7f) else Naro.Line),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = when (item.state) {
                        DownloadState.DONE -> Icons.Rounded.CheckCircle
                        DownloadState.FAILED -> Icons.Rounded.ErrorOutline
                        DownloadState.CANCELLED -> Icons.Rounded.Cancel
                        else -> Icons.Rounded.Download
                    },
                    contentDescription = null,
                    tint = when (item.state) {
                        DownloadState.DONE -> Naro.Lichen
                        DownloadState.FAILED -> Naro.Rust
                        DownloadState.CANCELLED -> Naro.PaperDim
                        else -> Naro.Ember
                    },
                )
                Column(Modifier.weight(1f)) {
                    Text(item.label, style = MaterialTheme.typography.titleMedium, color = Naro.Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item.error?.takeIf { it.isNotBlank() }?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = Naro.Rust, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Tag(
                    text = item.state,
                    color = when (item.state) {
                        DownloadState.DONE -> Naro.Lichen
                        DownloadState.FAILED -> Naro.Rust
                        DownloadState.CANCELLED -> Naro.PaperDim
                        else -> Naro.Ember
                    },
                )
                if (isRunning) {
                    NaroButton("Cancel", onCancel, kind = ButtonKind.Danger)
                }
            }
            if (isRunning) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(Naro.Pill),
                    color = Naro.Ember,
                    trackColor = Naro.Line,
                    strokeCap = StrokeCap.Round,
                )
                if (item.bytesTotal > 0) {
                    Text(
                        text = "${item.bytesDone} / ${item.bytesTotal} (${(progress * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = Naro.PaperDim,
                    )
                }
            }
        }
    }
}
