package com.narostudios.launcher.ui.settings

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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.BuildConfig
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.launcher.launcher.engine.BackendStatus
import com.narostudios.launcher.launcher.engine.FclBackend
import com.narostudios.launcher.launcher.performance.PerformancePreset
import com.narostudios.launcher.launcher.performance.PerformanceProfiles
import com.narostudios.launcher.launcher.performance.SuggestedMods
import com.narostudios.launcher.launcher.runtime.RuntimeStatus
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val device = c.device
    val settings = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.narostudios.launcher.data.settings.AppSettings())
    val instance = combine(c.settings.settings, c.instances.instances) { s, i -> i.firstOrNull { it.id == s.selectedInstanceId } ?: i.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val notice = MutableStateFlow<Pair<BannerTone, String>?>(null)
    val runtimeBusy = MutableStateFlow<Int?>(null)
    val backend = FclBackend.status(c.app)

    fun setWifi(v: Boolean) = viewModelScope.launch { c.settings.setWifiOnly(v) }
    fun dismiss() { notice.value = null }

    fun setRam(inst: InstanceEntity, mb: Int) = viewModelScope.launch {
        c.instances.update(inst.copy(ramMb = PerformanceProfiles.clampRam(mb, device)))
    }

    /** Writes the preset's video options into the instance's options.txt, preserving every other line. */
    fun applyPreset(inst: InstanceEntity, preset: PerformancePreset) = viewModelScope.launch {
        try {
            val file = File(c.paths.instanceDir(inst.id), "options.txt")
            val merged = PerformanceProfiles.mergeOptions(if (file.isFile) file.readText() else "", PerformanceProfiles.video(preset).toMap())
            file.parentFile?.mkdirs(); file.writeText(merged)
            c.instances.update(inst.copy(performancePreset = preset.id))
            notice.value = BannerTone.Info to "Applied ${preset.title} to options.txt for ${inst.name}. Minecraft may override these on first launch if it migrates the file."
        } catch (e: Exception) { notice.value = BannerTone.Error to e.userMessage() }
    }

    fun backup(inst: InstanceEntity, roots: List<String>, uri: android.net.Uri) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val n = c.app.contentResolver.openOutputStream(uri)?.use { com.narostudios.launcher.launcher.BackupManager.backup(c.paths.instanceDir(inst.id), roots, it) } ?: error("Could not open the destination")
            com.narostudios.launcher.diag.NaroLog.i("Backup", "Backed up ${inst.name}: $roots ($n files)")
            notice.value = BannerTone.Info to "Backed up $n files from ${inst.name}."
        } catch (e: Exception) { com.narostudios.launcher.diag.NaroLog.e("Backup", "Backup failed", e); notice.value = BannerTone.Error to "Backup failed: ${e.message}" }
    }

    fun restore(inst: InstanceEntity, roots: List<String>, uri: android.net.Uri) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val r = c.app.contentResolver.openInputStream(uri)?.use { com.narostudios.launcher.launcher.BackupManager.restore(c.paths.instanceDir(inst.id), roots, it) } ?: error("Could not open the backup")
            com.narostudios.launcher.diag.NaroLog.i("Backup", "Restored into ${inst.name}: ${r.files} files, ${r.skippedExisting} skipped (already exist), ${r.rejected} rejected")
            notice.value = BannerTone.Info to "Restored ${r.files} files. ${r.skippedExisting} already existed and were left untouched${if (r.rejected > 0) "; ${r.rejected} entries were rejected as unsafe or out of scope" else ""}."
        } catch (e: Exception) { com.narostudios.launcher.diag.NaroLog.e("Backup", "Restore failed", e); notice.value = BannerTone.Error to "Restore failed: ${e.message}" }
    }

    fun gameDirPath(inst: InstanceEntity): String = c.paths.instanceDir(inst.id).absolutePath

    fun installRuntime(major: Int) = viewModelScope.launch {
        runtimeBusy.value = major
        try { c.runtimeManager.ensureInstalled(major); notice.value = BannerTone.Info to "Java $major runtime unpacked." }
        catch (e: Exception) { notice.value = BannerTone.Error to e.userMessage() }
        runtimeBusy.value = null
    }

    fun runtimeStatus(major: Int) = c.runtimeManager.status(major)
}

@Composable
fun SettingsScreen(container: AppContainer, onOpenLogs: () -> Unit = {}, onOpenDiagnostics: () -> Unit = {}) {
    val vm = naroViewModel(container) { SettingsViewModel(it) }
    val settings by vm.settings.collectAsState()
    val inst by vm.instance.collectAsState()
    val notice by vm.notice.collectAsState()
    val busy by vm.runtimeBusy.collectAsState()
    val device = vm.device

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader("Tuning", "Settings") }
        notice?.let { (tone, msg) -> item { Banner(if (tone == BannerTone.Error) "Something went wrong" else "Done", msg, tone) { NaroButton("OK", vm::dismiss, kind = ButtonKind.Quiet) } } }

        item { SectionLabel("Diagnostics") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Find out why a launch failed. Logs record every launch stage; diagnostics check this device and your installation.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NaroButton("Logs", onOpenLogs)
                        NaroButton("Device diagnostics", onOpenDiagnostics, kind = ButtonKind.Quiet)
                    }
                }
            }
        }

        item { SectionLabel("Performance center") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This device", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column { Text("RAM", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono("${device.totalRamMb} MB") }
                        Column { Text("CORES", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono("${device.cores}") }
                        Column { Text("TIER", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono(device.tier.name.lowercase()) }
                    }
                    Text("Suggested preset: ${PerformancePreset.suggestFor(device).title} · memory ${PerformanceProfiles.recommendedRamMb(device)} MB",
                        color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        val i = inst
        if (i == null) {
            item { Text("Install a version to tune an instance.", color = Naro.PaperDim) }
        } else {
            item { InstanceTuning(i, device.let { PerformanceProfiles.clampRam(Int.MAX_VALUE, it) }, onRam = { vm.setRam(i, it) }, onPreset = { vm.applyPreset(i, it) }) }
        }
        item { SectionLabel("Performance mods") }
        items(SuggestedMods.list, key = { it.slug }) { m ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Mono(m.slug); if (m.risk != null) Tag("experimental", Naro.Amber)
                }
                Text(m.reason + (m.risk?.let { " $it" } ?: ""), color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { Text("Find these in the Mods tab. Compatibility is checked against your instance's version and loader.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium) }

        item { SectionLabel("Game management") }
        val gi = inst
        if (gi == null) item { Text("Install a version to manage its worlds and settings.", color = Naro.PaperDim) }
        else item { GameManagement(gi, vm) }

        item { SectionLabel("Downloads") }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Wi‑Fi only", color = Naro.Paper, style = MaterialTheme.typography.titleMedium)
                    Text("Installs wait for an unmetered network.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                }
                Switch(settings.wifiOnlyDownloads, vm::setWifi)
            }
        }

        item { SectionLabel("Java runtimes") }
        items(listOf(8, 17, 21), key = { it }) { major ->
            val status = vm.runtimeStatus(major)
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Mono("Java $major")
                        Text(when (status) {
                            is RuntimeStatus.Installed -> "Unpacked and ready"
                            is RuntimeStatus.NeedsUnpack -> "Bundled in the APK; not unpacked yet"
                            is RuntimeStatus.Unavailable -> "Not bundled in this build"
                        }, color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                    }
                    when {
                        status is RuntimeStatus.Installed -> Tag("ready", Naro.Lichen)
                        status is RuntimeStatus.NeedsUnpack -> NaroButton(if (busy == major) "Unpacking" else "Unpack", { vm.installRuntime(major) }, kind = ButtonKind.Quiet, enabled = busy == null)
                        else -> Tag("unavailable", Naro.Amber)
                    }
                }
            }
        }

        item { SectionLabel("About") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mono("NARO Launcher ${BuildConfig.VERSION_NAME}")
                    Text("Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                    when (val b = vm.backend) {
                        BackendStatus.Ready -> Tag("launch backend ready", Naro.Lichen)
                        is BackendStatus.Missing -> Banner("Launch backend not bundled", b.reason, BannerTone.Warning)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun InstanceTuning(inst: InstanceEntity, maxRam: Int, onRam: (Int) -> Unit, onPreset: (PerformancePreset) -> Unit) {
    var ram by remember(inst.id, inst.ramMb) { mutableFloatStateOf(inst.ramMb.toFloat()) }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(inst.name, style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
            Row { Text("Memory", color = Naro.PaperDim, modifier = Modifier.weight(1f)); Mono("${ram.toInt()} MB") }
            Slider(ram, { ram = it }, valueRange = 512f..maxRam.coerceAtLeast(1024).toFloat(), onValueChangeFinished = { onRam((ram.toInt() / 256) * 256) })
            Text("Presets (writes options.txt)", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
            PerformancePreset.entries.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.title, color = Naro.Paper, style = MaterialTheme.typography.titleMedium)
                        Text(p.blurb, color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (inst.performancePreset == p.id) Tag("applied", Naro.Lichen)
                    NaroButton("Apply", { onPreset(p) }, kind = ButtonKind.Quiet)
                }
            }
        }
    }
}

@Composable
private fun GameManagement(inst: InstanceEntity, vm: SettingsViewModel) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val worldsOut = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) vm.backup(inst, listOf(com.narostudios.launcher.launcher.BackupManager.WORLDS), u) }
    val worldsIn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.restore(inst, listOf(com.narostudios.launcher.launcher.BackupManager.WORLDS), u) }
    val cfgOut = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) vm.backup(inst, com.narostudios.launcher.launcher.BackupManager.SETTINGS, u) }
    val cfgIn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.restore(inst, com.narostudios.launcher.launcher.BackupManager.SETTINGS, u) }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(inst.name, style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mono(vm.gameDirPath(inst), Naro.PaperDim, Modifier.weight(1f))
                NaroButton("Copy path", { clipboard.setText(androidx.compose.ui.text.AnnotatedString(vm.gameDirPath(inst))) }, kind = ButtonKind.Quiet)
            }
            Text("Android does not let apps open another app's data folder in a file manager on recent versions, so the path is provided instead. Backups below go to a location you choose.", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NaroButton("Back up worlds", { worldsOut.launch("naro-worlds-${inst.name.replace(' ', '_')}.zip") }, kind = ButtonKind.Quiet)
                NaroButton("Restore worlds", { worldsIn.launch(arrayOf("application/zip", "application/octet-stream")) }, kind = ButtonKind.Quiet)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NaroButton("Back up settings", { cfgOut.launch("naro-config-${inst.name.replace(' ', '_')}.zip") }, kind = ButtonKind.Quiet)
                NaroButton("Restore settings", { cfgIn.launch(arrayOf("application/zip", "application/octet-stream")) }, kind = ButtonKind.Quiet)
            }
            Text("Settings backups include options.txt, config, resource packs and shader packs. Restores never overwrite existing files.", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
        }
    }
}
