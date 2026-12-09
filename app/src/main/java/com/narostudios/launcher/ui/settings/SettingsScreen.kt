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
import com.narostudios.launcher.data.settings.DownloadConcurrency
import com.narostudios.launcher.data.settings.ThemeMode
import com.narostudios.launcher.data.settings.UiDensity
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
import com.narostudios.launcher.ui.theme.LocalNaroColors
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
    fun setTheme(m: ThemeMode) = viewModelScope.launch { c.settings.setThemeMode(m) }
    fun setDensity(d: UiDensity) = viewModelScope.launch { c.settings.setUiDensity(d) }
    fun setConcurrency(cny: DownloadConcurrency) = viewModelScope.launch { c.settings.setDownloadConcurrency(cny) }
    fun setNotifications(v: Boolean) = viewModelScope.launch { c.settings.setNotificationsEnabled(v) }
    fun setConfirmDelete(v: Boolean) = viewModelScope.launch { c.settings.setConfirmDeleteInstall(v) }
    fun setAutoRuntime(v: Boolean) = viewModelScope.launch { c.settings.setAutoSelectRuntime(v) }
    fun setReduceMotion(v: Boolean) = viewModelScope.launch { c.settings.setReduceMotion(v) }
    fun setRetries(v: Int) = viewModelScope.launch { c.settings.setDownloadRetries(v) }
    fun setExtraJvm(v: String) = viewModelScope.launch { c.settings.setExtraJvmArgs(v) }
    fun setPreferredJava(v: Int) = viewModelScope.launch { c.settings.setPreferredJavaMajor(v) }
    fun setResolution(w: Int, h: Int) = viewModelScope.launch {
        val ww = w.coerceIn(0, 7680); val hh = h.coerceIn(0, 4320)
        if (ww == 0 && hh == 0) c.settings.setGameResolution(0, 0)
        else if (ww < 320 || hh < 240) notice.value = BannerTone.Error to "Resolution too small (min 320×240), or set both to 0 for default."
        else c.settings.setGameResolution(ww, hh)
    }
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
    val colors = LocalNaroColors.current

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader("Tuning", "Settings") }
        notice?.let { (tone, msg) -> item { Banner(if (tone == BannerTone.Error) "Something went wrong" else "Done", msg, tone) { NaroButton("OK", vm::dismiss, kind = ButtonKind.Quiet) } } }

        item { SectionLabel("Appearance") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Theme", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { m ->
                            NaroButton(m.label, onClick = { vm.setTheme(m) }, kind = if (settings.themeMode == m) ButtonKind.Primary else ButtonKind.Quiet)
                        }
                    }
                    Text("Density", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UiDensity.entries.forEach { d ->
                            NaroButton(d.label, onClick = { vm.setDensity(d) }, kind = if (settings.uiDensity == d) ButtonKind.Primary else ButtonKind.Quiet)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Reduce motion", modifier = Modifier.weight(1f))
                        Switch(settings.reduceMotion, vm::setReduceMotion)
                    }
                }
            }
        }
        item { SectionLabel("Notifications") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Download notifications", style = MaterialTheme.typography.titleMedium)
                            Text("Progress and completion alerts. Denied permission disables optional alerts. Foreground installs may still show a required system notification. Re-enable here then restart the app to be prompted again on Android 13+.", style = MaterialTheme.typography.bodyMedium, color = Naro.PaperDim)
                        }
                        Switch(settings.notificationsEnabled, vm::setNotifications)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Confirm before deleting installs", modifier = Modifier.weight(1f))
                        Switch(settings.confirmDeleteInstall, vm::setConfirmDelete)
                    }
                }
            }
        }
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

        item { SectionLabel("Game launch") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Extra JVM arguments (global)", style = MaterialTheme.typography.titleMedium)
                    Text("Appended after performance flags. Dangerous flags can prevent launch.", style = MaterialTheme.typography.bodyMedium, color = Naro.PaperDim)
                    var jvm by remember { mutableStateOf(settings.extraJvmArgs) }
                    androidx.compose.material3.OutlinedTextField(value = jvm, onValueChange = { jvm = it.take(512) }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("JVM args") })
                    NaroButton("Save JVM args", onClick = { vm.setExtraJvm(jvm) }, kind = ButtonKind.Quiet)
                    Text("Preferred Java major when automatic is off: 8, 17, or 21.", style = MaterialTheme.typography.bodyMedium, color = Naro.PaperDim)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 8, 17, 21).forEach { major ->
                            val label = if (major == 0) "Auto" else "Java $major"
                            NaroButton(label, onClick = { vm.setPreferredJava(major) }, kind = if (settings.preferredJavaMajor == major) ButtonKind.Primary else ButtonKind.Quiet)
                        }
                    }
                    Text("Game resolution (0×0 = engine default)", style = MaterialTheme.typography.titleMedium)
                    var resW by remember { mutableStateOf(if (settings.gameResolutionWidth == 0) "" else settings.gameResolutionWidth.toString()) }
                    var resH by remember { mutableStateOf(if (settings.gameResolutionHeight == 0) "" else settings.gameResolutionHeight.toString()) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedTextField(value = resW, onValueChange = { resW = it.filter { ch -> ch.isDigit() }.take(5) }, label = { Text("Width") }, modifier = Modifier.weight(1f), singleLine = true)
                        androidx.compose.material3.OutlinedTextField(value = resH, onValueChange = { resH = it.filter { ch -> ch.isDigit() }.take(5) }, label = { Text("Height") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    NaroButton("Apply resolution", onClick = {
                        val w = resW.toIntOrNull() ?: 0
                        val h = resH.toIntOrNull() ?: 0
                        vm.setResolution(w, h)
                    }, kind = ButtonKind.Quiet)
                }
            }
        }
        item { SectionLabel("Game management") }
        val gi = inst
        if (gi == null) item { Text("Install a version to manage its worlds and settings.", color = Naro.PaperDim) }
        else item { GameManagement(gi, vm) }

        item { SectionLabel("Downloads") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Wi‑Fi only", color = Naro.Paper, style = MaterialTheme.typography.titleMedium)
                            Text("Installs wait for an unmetered network.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                        }
                        Switch(settings.wifiOnlyDownloads, vm::setWifi)
                    }
                    Text("Download concurrency", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadConcurrency.entries.forEach { cny ->
                            NaroButton(cny.label, onClick = { vm.setConcurrency(cny) }, kind = if (settings.downloadConcurrency == cny) ButtonKind.Primary else ButtonKind.Quiet)
                        }
                    }
                    Text(
                        "Workers: ${if (settings.downloadConcurrency == DownloadConcurrency.AUTO) "auto (2–16)" else settings.downloadConcurrency.workers}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Naro.PaperDim,
                    )
                    Text("Download retries: ${settings.downloadRetries}", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3, 5, 8).forEach { n ->
                            NaroButton("$n", onClick = { vm.setRetries(n) }, kind = if (settings.downloadRetries == n) ButtonKind.Primary else ButtonKind.Quiet)
                        }
                    }
                }
            }
        }

        item { SectionLabel("Java runtimes") }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Automatic runtime selection", style = MaterialTheme.typography.titleMedium)
                        Text("Pick Java major from the version metadata when possible.", style = MaterialTheme.typography.bodyMedium, color = Naro.PaperDim)
                    }
                    Switch(settings.autoSelectRuntime, vm::setAutoRuntime)
                }
            }
        }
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
