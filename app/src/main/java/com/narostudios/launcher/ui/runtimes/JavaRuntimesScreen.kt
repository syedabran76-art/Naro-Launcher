package com.narostudios.launcher.ui.runtimes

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.settings.SettingsViewModel
import com.narostudios.launcher.ui.theme.Naro

@Composable
fun JavaRuntimesScreen(container: AppContainer) {
    val vm: SettingsViewModel = naroViewModel(container) { SettingsViewModel(container) }
    val notice by vm.notice.collectAsState()
    val settings by vm.settings.collectAsState()
    val instance by vm.instance.collectAsState()
    val busyMajor by vm.runtimeBusy.collectAsState()
    val progress by vm.runtimeProgress.collectAsState()
    val rev by vm.runtimeRevision.collectAsState()
    var pendingImportMajor by remember { mutableIntStateOf(21) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importRuntime(pendingImportMajor, uri)
    }

    val majors = listOf(8, 17, 21)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text("Java Runtimes (ARM64 Bionic)", style = MaterialTheme.typography.headlineMedium, color = Naro.Paper)
                Text(
                    text = "Automatic per-version Java selection or manual override for ${instance?.name ?: "current instance"}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Naro.PaperDim,
                )
            }
        }

        notice?.let { (tone, msg) ->
            item {
                Banner(
                    title = if (tone == BannerTone.Error) "Runtime Error" else "Java Runtime",
                    body = msg,
                    tone = tone,
                    action = { NaroButton("Dismiss", vm::dismiss, kind = ButtonKind.Quiet) },
                )
            }
        }

        item { SectionLabel("Available Runtimes") }

        items(majors, key = { "$it-$rev" }) { major ->
            val st = remember(major, rev) { vm.runtimeStatus(major) }
            val ready = st as? JavaRuntimeStatus.Ready
            val installed = ready != null
            val dist = remember(major) { vm.runtimeDistribution(major) }
            val isBusy = busyMajor == major
            val overrideMajor = instance?.let { settings.javaOverrideFor(it.id) }
            val isSelectedOverride = overrideMajor == major

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = Naro.Cut,
                color = Naro.Panel,
                border = BorderStroke(1.dp, if (isSelectedOverride) Naro.Ember else Naro.Line),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Java $major", style = MaterialTheme.typography.titleLarge, color = Naro.Paper)
                            Text(
                                text = when {
                                    major == 8 -> "Recommended for Minecraft 1.16.5 and older"
                                    major == 17 -> "Recommended for Minecraft 1.17 – 1.20.4"
                                    else -> "Required for Minecraft 1.20.5 – 1.21+"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Naro.PaperDim,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Tag(
                                text = if (installed) "INSTALLED (arm64)" else "NOT INSTALLED",
                                color = if (installed) Naro.Lichen else Naro.Rust,
                            )
                            if (isSelectedOverride) {
                                Tag("OVERRIDE", Naro.Ember)
                            }
                        }
                    }

                    Text(
                        text = if (ready != null) {
                            "Version: ${ready.detectedVersion ?: "OpenJDK $major"} · libjli: ${if (ready.libJli != null) "OK" else "Missing"} · libjvm: OK"
                        } else {
                            "Source: ${dist?.displayName ?: "Official Android ARM64 Bionic JRE"} (SHA-256 verified)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Naro.PaperDim,
                    )

                    if (isBusy && progress != null) {
                        val p = progress!!
                        val frac = p.fraction ?: 0f
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(Naro.Pill),
                            color = Naro.Ember,
                            trackColor = Naro.Line,
                            strokeCap = StrokeCap.Round,
                        )
                        Text(p.stage, style = MaterialTheme.typography.labelSmall, color = Naro.Ember)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NaroButton(
                            text = if (installed) "Reinstall / Update" else "Download",
                            onClick = { vm.downloadRuntime(major) },
                            enabled = busyMajor == null,
                            kind = if (installed) ButtonKind.Quiet else ButtonKind.Primary,
                            icon = Icons.Rounded.Download,
                        )
                        NaroButton(
                            text = "Import Archive",
                            onClick = {
                                pendingImportMajor = major
                                importLauncher.launch(arrayOf("application/x-xz", "application/zip", "application/octet-stream", "*/*"))
                            },
                            enabled = busyMajor == null,
                            kind = ButtonKind.Quiet,
                            icon = Icons.Rounded.UploadFile,
                        )
                        if (installed && instance != null) {
                            NaroButton(
                                text = if (isSelectedOverride) "Use Auto" else "Use for Instance",
                                onClick = {
                                    vm.setInstanceJavaOverride(instance!!.id, if (isSelectedOverride) null else major)
                                },
                                kind = if (isSelectedOverride) ButtonKind.Primary else ButtonKind.Quiet,
                                icon = Icons.Rounded.CheckCircle,
                            )
                        }
                        if (installed) {
                            NaroButton(
                                text = "Remove",
                                onClick = { vm.removeRuntime(major) },
                                enabled = busyMajor == null,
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
