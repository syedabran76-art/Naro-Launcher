package com.narostudios.launcher.ui.renderers

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.SectionHeading
import com.narostudios.launcher.ui.components.StatusBadge
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.settings.SettingsViewModel
import com.narostudios.launcher.ui.theme.Naro

@Composable
fun RenderersScreen(container: AppContainer) {
    val vm: SettingsViewModel = naroViewModel { SettingsViewModel(container) }
    val notice by vm.notice.collectAsState()
    val settings by vm.settings.collectAsState()
    val busyRenderer by vm.rendererBusy.collectAsState()
    val progress by vm.rendererProgress.collectAsState()
    val rev by vm.nativeRevision.collectAsState()
    var pendingImportBackend by remember { mutableStateOf<RendererBackend?>(null) }

    val importBackendLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val b = pendingImportBackend
        if (uri != null && b != null) vm.importRenderer(b, uri)
    }
    val importAnyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importAnyRenderer(uri)
    }

    val allRenderers = remember(rev) { vm.allRenderers() }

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
                    Text("Graphics Renderers", style = MaterialTheme.typography.headlineMedium, color = Naro.Paper)
                    Text(
                        text = "Built-in MobileGlues, GL4ES, ANGLE & universal Zalith/FCL APK/ZIP/SO renderer plugins.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Naro.PaperDim,
                    )
                }
                NaroButton(
                    text = "Import Plugin (.apk/.zip/.so)",
                    onClick = { importAnyLauncher.launch(arrayOf("*/*")) },
                    kind = ButtonKind.Primary,
                    icon = Icons.Rounded.UploadFile,
                )
            }
        }

        notice?.let { (tone, msg) ->
            item { Banner(tone = tone, text = msg, onDismiss = vm::dismiss) }
        }

        item { SectionHeading("Available Renderers (${allRenderers.size})") }

        items(allRenderers, key = { "${it.id}-$rev" }) { choice ->
            val selected = settings.selectedRendererId == choice.id
            val builtin = choice.builtin
            val status = remember(choice.id, rev) {
                builtin?.let { vm.rendererStatus(it) }
            }
            val installed = status?.installed ?: choice.installed
            val isBusy = builtin != null && busyRenderer == builtin

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = Naro.Cut,
                color = Naro.Panel,
                border = BorderStroke(1.dp, if (selected) Naro.Ember else Naro.Line),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(choice.displayName, style = MaterialTheme.typography.titleLarge, color = Naro.Paper)
                            Text(
                                text = choice.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = Naro.PaperDim,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(
                                label = if (installed) "INSTALLED" else "MISSING",
                                color = if (installed) Naro.Lichen else Naro.Rust,
                            )
                            if (selected) {
                                StatusBadge("ACTIVE", Naro.Ember)
                            }
                        }
                    }

                    Text(
                        text = if (status != null) {
                            "Library: ${status.libraryName} · Source: ${status.source}"
                        } else {
                            "Plugin ID: ${choice.id} · GL: ${choice.glLibName}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Naro.PaperDim,
                    )

                    if (isBusy && progress != null) {
                        val p = progress!!
                        val frac = if (p.totalBytes > 0) (p.bytesDone.toFloat() / p.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(Naro.Pill),
                            color = Naro.Ember,
                            trackColor = Naro.Line,
                            strokeCap = StrokeCap.Round,
                        )
                        Text(p.phase, style = MaterialTheme.typography.labelSmall, color = Naro.Ember)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NaroButton(
                            text = if (selected) "Selected" else "Select",
                            onClick = { vm.setRendererId(choice.id) },
                            enabled = !selected && installed,
                            kind = if (selected) ButtonKind.Primary else ButtonKind.Quiet,
                            icon = Icons.Rounded.CheckCircle,
                        )
                        if (builtin != null) {
                            NaroButton(
                                text = if (installed) "Reinstall" else "Download",
                                onClick = { vm.downloadRenderer(builtin) },
                                enabled = busyRenderer == null,
                                kind = if (installed) ButtonKind.Quiet else ButtonKind.Primary,
                                icon = Icons.Rounded.Download,
                            )
                            NaroButton(
                                text = "Import .so",
                                onClick = {
                                    pendingImportBackend = builtin
                                    importBackendLauncher.launch(arrayOf("*/*"))
                                },
                                enabled = busyRenderer == null,
                                kind = ButtonKind.Quiet,
                                icon = Icons.Rounded.UploadFile,
                            )
                        } else {
                            NaroButton(
                                text = "Remove Plugin",
                                onClick = { vm.removeImportedRenderer(choice.id) },
                                kind = ButtonKind.Danger,
                                icon = Icons.Rounded.DeleteOutline,
                            )
                        }
                    }
                }
            }
        }
    }
}
