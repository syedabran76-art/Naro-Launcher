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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.BuildConfig
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.engine.core.EngineBrand
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.launcher.launcher.engine.BackendStatus
import com.narostudios.launcher.launcher.engine.NaroEngineBackend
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.saveable.rememberSaveable
import com.narostudios.launcher.ui.components.RailTab
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.ZalithRailScaffold
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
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
    val runtimeProgress = MutableStateFlow<com.narostudios.engine.core.EngineProgress?>(null)
    val runtimeRevision = MutableStateFlow(0)
    val rendererBusy = MutableStateFlow<RendererBackend?>(null)
    val rendererProgress = MutableStateFlow<com.narostudios.engine.core.EngineProgress?>(null)
    val lwjglBusy = MutableStateFlow(false)
    val lwjglProgress = MutableStateFlow<com.narostudios.engine.core.EngineProgress?>(null)
    val nativeRevision = MutableStateFlow(0)
    val backend = NaroEngineBackend.status(c.app)
    val nativeAudit = NaroEngineBackend.audit(c.app)

    fun setWifi(v: Boolean) = viewModelScope.launch { c.settings.setWifiOnly(v) }
    fun setHud(v: Boolean) = viewModelScope.launch { c.settings.setHud(v) }
    fun setShowHotbar(v: Boolean) = viewModelScope.launch { c.settings.setShowHotbar(v) }
    fun setRenderer(r: RendererBackend) = viewModelScope.launch { c.settings.setRenderer(r) }
    fun setRendererId(id: String) = viewModelScope.launch { c.settings.setRendererId(id) }
    fun setResolutionScale(v: Float) = viewModelScope.launch { c.settings.setResolutionScale(v) }
    fun setTouchSensitivity(v: Float) = viewModelScope.launch { c.settings.setTouchSensitivity(v) }
    fun setControlsOpacity(v: Float) = viewModelScope.launch { c.settings.setControlsOpacity(v) }
    fun setControlsScale(v: Float) = viewModelScope.launch { c.settings.setControlsScale(v) }
    fun setInstanceJavaOverride(instanceId: String, major: Int?) = viewModelScope.launch {
        c.settings.setInstanceJavaOverride(instanceId, major)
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

    fun downloadRuntime(major: Int) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        runtimeBusy.value = major
        runtimeProgress.value = com.narostudios.engine.core.EngineProgress("Preparing Java $major download")
        try {
            com.narostudios.launcher.diag.NaroLog.i("Runtime", "Downloading official ARM64 Java $major runtime")
            c.runtimeManager.downloadAndInstall(major) { p -> runtimeProgress.value = p }
            com.narostudios.launcher.diag.NaroLog.i("Runtime", "Java $major ARM64 runtime installed and SHA-256 verified")
            notice.value = BannerTone.Info to "Java $major ARM64 runtime downloaded, SHA-256 verified, and ready."
        } catch (e: Exception) {
            com.narostudios.launcher.diag.NaroLog.e("Runtime", "Java $major download failed", e)
            notice.value = BannerTone.Error to "Java $major download failed: ${e.userMessage()}"
        } finally {
            runtimeProgress.value = null
            runtimeBusy.value = null
            runtimeRevision.value++
        }
    }

    fun importRuntime(major: Int, uri: android.net.Uri) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        runtimeBusy.value = major
        runtimeProgress.value = com.narostudios.engine.core.EngineProgress("Importing Java $major archive")
        try {
            c.app.contentResolver.openInputStream(uri)?.use { stream ->
                c.runtimeManager.installFromArchive(major, stream, isZip = null)
            } ?: error("Could not open selected archive")
            com.narostudios.launcher.diag.NaroLog.i("Runtime", "Java $major ARM64 runtime imported and validated")
            notice.value = BannerTone.Info to "Java $major ARM64 runtime imported, validated, and ready."
        } catch (e: Exception) {
            com.narostudios.launcher.diag.NaroLog.e("Runtime", "Java $major import failed", e)
            notice.value = BannerTone.Error to e.userMessage()
        } finally {
            runtimeProgress.value = null
            runtimeBusy.value = null
            runtimeRevision.value++
        }
    }

    fun removeRuntime(major: Int) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val removed = c.runtimeManager.remove(major)
        com.narostudios.launcher.diag.NaroLog.i("Runtime", "Removed Java $major runtime (existed=$removed)")
        notice.value = BannerTone.Info to if (removed) "Java $major runtime removed. Game files and accounts were preserved." else "Java $major was not installed."
        runtimeRevision.value++
    }

    fun runtimeStatus(major: Int) = c.runtimeManager.exactStatus(major)
    fun runtimeDistribution(major: Int) = c.runtimeManager.distributionFor(major)

    fun allRenderers() = c.naroEngine.listAllRenderers()
    fun rendererStatus(backend: RendererBackend) = c.naroEngine.renderers.inspect(backend, c.naroEngine.natives.appNativeDir())
    fun rendererDistribution(backend: RendererBackend) = com.narostudios.engine.rendering.RendererCatalog.forBackend(backend)
    fun auditFor(renderer: RendererBackend) = NaroEngineBackend.audit(c.app, renderer)
    fun backendStatusFor(renderer: RendererBackend) = NaroEngineBackend.status(c.app, renderer)
    fun backendStatusForId(id: String) = NaroEngineBackend.statusForId(c.app, id)

    fun importAnyRenderer(uri: android.net.Uri) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val fileName = c.app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            } ?: uri.lastPathSegment
            val mf = c.app.contentResolver.openInputStream(uri)?.use { stream ->
                c.naroEngine.importAnyRenderer(stream, fileNameHint = fileName)
            } ?: error("Could not open selected renderer file")
            c.settings.setRendererId(mf.id)
            com.narostudios.launcher.diag.NaroLog.i("Renderer", "Imported custom renderer ${mf.displayName} (${mf.glLibName})")
            notice.value = BannerTone.Info to "Imported & selected ${mf.displayName} (${mf.glLibName})."
        } catch (e: Exception) {
            com.narostudios.launcher.diag.NaroLog.e("Renderer", "Custom renderer import failed", e)
            notice.value = BannerTone.Error to e.userMessage()
        } finally {
            nativeRevision.value++
        }
    }

    fun removeImportedRenderer(id: String) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val removed = c.naroEngine.removeImportedRenderer(id)
        if (settings.value.selectedRendererId == id) {
            c.settings.setRenderer(RendererBackend.DEFAULT)
        }
        notice.value = BannerTone.Info to if (removed) "Custom renderer removed." else "Renderer not found."
        nativeRevision.value++
    }

    fun downloadRenderer(backend: RendererBackend) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        rendererBusy.value = backend
        rendererProgress.value = com.narostudios.engine.core.EngineProgress("Preparing ${backend.displayName}")
        try {
            com.narostudios.launcher.diag.NaroLog.i("Renderer", "Downloading ${backend.displayName}")
            val ready = c.naroEngine.downloadRenderer(backend) { p -> rendererProgress.value = p }
            com.narostudios.launcher.diag.NaroLog.i("Renderer", "${backend.displayName} installed (${ready.file.name}, ${ready.sizeBytes} bytes)")
            notice.value = BannerTone.Info to "${backend.displayName} downloaded, SHA-256 verified, and ready."
        } catch (e: Exception) {
            com.narostudios.launcher.diag.NaroLog.e("Renderer", "${backend.displayName} download failed", e)
            notice.value = BannerTone.Error to "${backend.displayName} download failed: ${e.userMessage()}"
        } finally {
            rendererProgress.value = null
            rendererBusy.value = null
            nativeRevision.value++
        }
    }

    fun importRenderer(backend: RendererBackend, uri: android.net.Uri) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        rendererBusy.value = backend
        rendererProgress.value = com.narostudios.engine.core.EngineProgress("Importing ${backend.displayName}")
        try {
            c.app.contentResolver.openInputStream(uri)?.use { stream ->
                c.naroEngine.importRenderer(backend, stream)
            } ?: error("Could not open selected file")
            com.narostudios.launcher.diag.NaroLog.i("Renderer", "Imported ARM64 library for ${backend.displayName}")
            notice.value = BannerTone.Info to "${backend.displayName} ARM64 library imported and verified."
        } catch (e: Exception) {
            com.narostudios.launcher.diag.NaroLog.e("Renderer", "Import failed for ${backend.displayName}", e)
            notice.value = BannerTone.Error to e.userMessage()
        } finally {
            rendererProgress.value = null
            rendererBusy.value = null
            nativeRevision.value++
        }
    }

    fun removeRenderer(backend: RendererBackend) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val removed = c.naroEngine.removeRenderer(backend)
        com.narostudios.launcher.diag.NaroLog.i("Renderer", "Removed ${backend.displayName} (existed=$removed)")
        notice.value = BannerTone.Info to if (removed) "${backend.displayName} removed." else "${backend.displayName} was not installed."
        nativeRevision.value++
    }

    fun downloadLwjgl3() = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        lwjglBusy.value = true
        lwjglProgress.value = com.narostudios.engine.core.EngineProgress("Preparing LWJGL 3.3.3 (ARM64)")
        try {
            com.narostudios.launcher.diag.NaroLog.i("LWJGL", "Installing bundled Android ARM64 LWJGL 3.3.3 + OpenAL")
            val bundled = c.naroEngine.lwjgl.installFromAssetsIfNeeded(c.app)
            val ready = if (bundled is com.narostudios.engine.natives.LwjglBundleStatus.Ready) {
                bundled
            } else {
                com.narostudios.launcher.diag.NaroLog.i("LWJGL", "Downloading verified Android ARM64 LWJGL 3.3.3 + OpenAL")
                c.naroEngine.downloadLwjgl3 { p -> lwjglProgress.value = p }
            }
            com.narostudios.launcher.diag.NaroLog.i("LWJGL", "LWJGL 3.3.3 ready: ${ready.jarCount} JARs, ${ready.nativeCount} ARM64 natives, openal=${ready.hasOpenAl}")
            notice.value = BannerTone.Info to "LWJGL 3.3.3 (${ready.jarCount} JARs, ${ready.nativeCount} ARM64 libs${if (ready.hasOpenAl) ", OpenAL" else ""}) SHA-256 verified and ready."
        } catch (e: Exception) {
            com.narostudios.launcher.diag.NaroLog.e("LWJGL", "LWJGL 3.3.3 download failed", e)
            notice.value = BannerTone.Error to "LWJGL 3.3.3 download failed: ${e.userMessage()}"
        } finally {
            lwjglProgress.value = null
            lwjglBusy.value = false
            nativeRevision.value++
        }
    }

    fun importLwjglBundle(uri: android.net.Uri) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        lwjglBusy.value = true
        try {
            val res = c.app.contentResolver.openInputStream(uri)?.use { stream ->
                c.naroEngine.importLwjglBundle(stream)
            } ?: error("Could not open selected archive")
            com.narostudios.launcher.diag.NaroLog.i("LWJGL", "Imported ${res.jars.size} JARs, ${res.arm64Natives.size} ARM64 .so (skipped ${res.skippedNonArm64.size})")
            notice.value = BannerTone.Info to "Imported ${res.jars.size} LWJGL JAR(s) and ${res.arm64Natives.size} ARM64 native lib(s)" +
                if (res.skippedNonArm64.isNotEmpty()) " (skipped ${res.skippedNonArm64.size} non-ARM64)." else "."
        } catch (e: Exception) {
            com.narostudios.launcher.diag.NaroLog.e("LWJGL", "LWJGL bundle import failed", e)
            notice.value = BannerTone.Error to e.userMessage()
        } finally {
            lwjglBusy.value = false
            nativeRevision.value++
        }
    }

    fun removeLwjglBundle() = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val removed = c.naroEngine.removeLwjglBundle()
        notice.value = BannerTone.Info to if (removed) "LWJGL3 bundle removed." else "No LWJGL3 bundle was installed."
        nativeRevision.value++
    }
}

private enum class SettingsTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    GAME("Game & Memory", Icons.Rounded.Memory),
    GRAPHICS("Graphics & LWJGL", Icons.Rounded.DisplaySettings),
    JAVA("Java Runtimes", Icons.Rounded.Terminal),
    CONTROLS("Controls & HUD", Icons.Rounded.Gamepad),
    SYSTEM("Files & System", Icons.Rounded.Folder),
}

@Composable
fun SettingsScreen(container: AppContainer, onOpenLogs: () -> Unit = {}, onOpenDiagnostics: () -> Unit = {}) {
    val vm = naroViewModel(container) { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val inst by vm.instance.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val busy by vm.runtimeBusy.collectAsStateWithLifecycle()
    val rtProgress by vm.runtimeProgress.collectAsStateWithLifecycle()
    val rtRevision by vm.runtimeRevision.collectAsStateWithLifecycle()
    val renBusy by vm.rendererBusy.collectAsStateWithLifecycle()
    val renProgress by vm.rendererProgress.collectAsStateWithLifecycle()
    val lwjglBusy by vm.lwjglBusy.collectAsStateWithLifecycle()
    val lwjglProg by vm.lwjglProgress.collectAsStateWithLifecycle()
    val nativeRev by vm.nativeRevision.collectAsStateWithLifecycle()
    val device = vm.device
    var confirmRemoveJava by remember { mutableStateOf<Int?>(null) }
    var tab by rememberSaveable { mutableStateOf(SettingsTab.GAME) }
    val tabs = SettingsTab.entries.map { RailTab(it, it.label, it.icon) }

    ZalithRailScaffold(tabs = tabs, selected = tab, onSelect = { tab = it }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { ScreenHeader("Settings", tab.label) }
            notice?.let { (tone, msg) -> item { Banner(if (tone == BannerTone.Error) "Something went wrong" else "Done", msg, tone) { NaroButton("OK", vm::dismiss, kind = ButtonKind.Quiet) } } }

            when (tab) {
                SettingsTab.GAME -> {
                    item { SectionLabel("Device Hardware") }
                    item {
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("This device", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
                                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                                    Column { Text("RAM", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono("${device.totalRamMb} MB") }
                                    Column { Text("CORES", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono("${device.cores}") }
                                    Column { Text("TIER", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono(device.tier.name.lowercase()) }
                                }
                                Text(
                                    "Suggested preset: ${PerformancePreset.suggestFor(device).title} · memory ${PerformanceProfiles.recommendedRamMb(device)} MB",
                                    color = Naro.PaperDim,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    item { SectionLabel("Instance Tuning") }
                    val i = inst
                    if (i == null) {
                        item { Text("Install a version to tune an instance.", color = Naro.PaperDim) }
                    } else {
                        item {
                            InstanceTuning(
                                inst = i,
                                maxRam = device.let { PerformanceProfiles.clampRam(Int.MAX_VALUE, it) },
                                javaOverride = settings.javaOverrideFor(i.id),
                                onRam = { vm.setRam(i, it) },
                                onPreset = { vm.applyPreset(i, it) },
                                onJavaOverride = { vm.setInstanceJavaOverride(i.id, it) },
                            )
                        }
                    }
                    item { SectionLabel("Recommended Performance Mods") }
                    items(SuggestedMods.list, key = { it.slug }) { m ->
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Mono(m.slug); if (m.risk != null) Tag("experimental", Naro.Amber)
                                }
                                Text(m.reason + (m.risk?.let { " $it" } ?: ""), color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                SettingsTab.GRAPHICS -> {
                    item { SectionLabel("Built-in Renderers (ARM64)") }
                    item {
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                RendererBackend.entries.forEach { r ->
                                    val rStatus = remember(r, nativeRev) { vm.rendererStatus(r) }
                                    val rDist = remember(r) { vm.rendererDistribution(r) }
                                    val pickRenderer = androidx.activity.compose.rememberLauncherForActivityResult(
                                        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                                    ) { uri -> if (uri != null) vm.importRenderer(r, uri) }
                                    val isThisRenBusy = renBusy == r
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(r.displayName, color = Naro.Paper, style = MaterialTheme.typography.titleSmall)
                                                    when (rStatus) {
                                                        is com.narostudios.engine.rendering.RendererStatus.Ready -> Tag("ready", Naro.Lichen)
                                                        is com.narostudios.engine.rendering.RendererStatus.IncompatibleArch -> Tag("wrong arch", Naro.Rust)
                                                        is com.narostudios.engine.rendering.RendererStatus.Missing -> Tag("missing", Naro.PaperDim)
                                                    }
                                                }
                                                Text("${r.description} (${r.license})", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                            }
                                            if (settings.selectedRendererId == r.id) Tag("Selected", Naro.Ember)
                                            else NaroButton("Use", { vm.setRendererId(r.id) }, kind = ButtonKind.Quiet)
                                        }
                                        if (isThisRenBusy) {
                                            val p = renProgress
                                            com.narostudios.launcher.ui.components.ProgressStrip(p?.fraction)
                                            if (p != null) {
                                                val bytesText = if (p.bytesTotal > 0L) {
                                                    val speed = if (p.speedBps > 0L) " · ${com.narostudios.launcher.ui.components.formatBytes(p.speedBps)}/s" else ""
                                                    "${p.stage}: ${com.narostudios.launcher.ui.components.formatBytes(p.bytesDone)} / ${com.narostudios.launcher.ui.components.formatBytes(p.bytesTotal)}$speed"
                                                } else p.stage
                                                Mono(bytesText, Naro.PaperDim)
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (rDist != null) {
                                                NaroButton(
                                                    when {
                                                        isThisRenBusy -> "Working…"
                                                        rStatus is com.narostudios.engine.rendering.RendererStatus.Ready -> "Update"
                                                        else -> "Download"
                                                    },
                                                    { vm.downloadRenderer(r) },
                                                    kind = if (rStatus is com.narostudios.engine.rendering.RendererStatus.Ready) ButtonKind.Quiet else ButtonKind.Primary,
                                                    enabled = renBusy == null,
                                                )
                                            }
                                            NaroButton("Import .so/.apk", { pickRenderer.launch(arrayOf("*/*")) }, kind = ButtonKind.Quiet, enabled = renBusy == null)
                                            if (rStatus !is com.narostudios.engine.rendering.RendererStatus.Missing) {
                                                NaroButton("Remove", { vm.removeRenderer(r) }, kind = ButtonKind.Danger, enabled = renBusy == null)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { SectionLabel("Custom & Plugin Renderers (Zalith / FCL Compatible)") }
                    item {
                        val pickAny = androidx.activity.compose.rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                        ) { uri -> if (uri != null) vm.importAnyRenderer(uri) }
                        val plugins = remember(nativeRev) {
                            vm.allRenderers().filter { it.sourceKind != com.narostudios.engine.rendering.RendererSourceKind.BUILTIN }
                        }
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "Use any Android ARM64 renderer: install an FCL / Zalith renderer plugin APK on your device, or import any .apk / .zip / .so renderer bundle directly (MobileGlues, NGGL4ES, GL4ES, Kopper/Zink, ANGLE).",
                                    color = Naro.PaperDim,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                NaroButton("Import Any Renderer (.apk / .zip / .so)", { pickAny.launch(arrayOf("*/*")) }, kind = ButtonKind.Primary)
                                if (plugins.isEmpty()) {
                                    Text("No external renderer plugins detected or imported yet.", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                } else {
                                    plugins.forEach { p ->
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(p.displayName, color = Naro.Paper, style = MaterialTheme.typography.titleSmall)
                                                    Tag(if (p.sourceKind == com.narostudios.engine.rendering.RendererSourceKind.APK_PLUGIN) "APK Plugin" else "Imported", Naro.Lichen)
                                                }
                                                Text(p.description, color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                            }
                                            if (settings.selectedRendererId == p.id) Tag("Selected", Naro.Ember)
                                            else NaroButton("Use", { vm.setRendererId(p.id) }, kind = ButtonKind.Quiet)
                                            if (p.canRemove) {
                                                NaroButton("Remove", { vm.removeImportedRenderer(p.id) }, kind = ButtonKind.Danger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { SectionLabel("Android LWJGL3 & Resolution") }
                    item {
                        val pickLwjgl = androidx.activity.compose.rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                        ) { uri -> if (uri != null) vm.importLwjglBundle(uri) }
                        val curAudit = remember(nativeRev, settings.renderer) { vm.auditFor(settings.renderer) }
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Android LWJGL 3.3.3 bundle (BSD-3-Clause + OpenAL LGPL-2.1)", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
                                Text(
                                    "JARs: ${curAudit.lwjglAndroidJars.size} · ARM64 libs: ${curAudit.lwjglNativeLibs.size} · OpenAL: ${if (curAudit.openAlLib != null) "ready" else "missing"}",
                                    color = if (curAudit.hasLwjglComplete) Naro.Lichen else Naro.Amber,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                if (!curAudit.hasLwjglComplete) {
                                    val missing = (curAudit.missingLwjglJars + curAudit.missingLwjglNatives).take(6).joinToString()
                                    if (missing.isNotEmpty()) {
                                        Text("Missing for MC 1.21: $missing", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                if (lwjglBusy) {
                                    val p = lwjglProg
                                    com.narostudios.launcher.ui.components.ProgressStrip(p?.fraction)
                                    if (p != null) {
                                        val bytesText = if (p.bytesTotal > 0L) {
                                            val speed = if (p.speedBps > 0L) " · ${com.narostudios.launcher.ui.components.formatBytes(p.speedBps)}/s" else ""
                                            "${p.stage}: ${com.narostudios.launcher.ui.components.formatBytes(p.bytesDone)} / ${com.narostudios.launcher.ui.components.formatBytes(p.bytesTotal)}$speed"
                                        } else p.stage
                                        Mono(bytesText, Naro.PaperDim)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NaroButton(
                                        when {
                                            lwjglBusy -> "Working…"
                                            curAudit.hasLwjglComplete -> "Re-verify"
                                            else -> "Download"
                                        },
                                        vm::downloadLwjgl3,
                                        kind = if (curAudit.hasLwjglComplete) ButtonKind.Quiet else ButtonKind.Primary,
                                        enabled = !lwjglBusy,
                                    )
                                    NaroButton("Import .zip", { pickLwjgl.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, kind = ButtonKind.Quiet, enabled = !lwjglBusy)
                                    if (curAudit.lwjglAndroidJars.isNotEmpty() || curAudit.lwjglNativeLibs.isNotEmpty()) {
                                        NaroButton("Remove", vm::removeLwjglBundle, kind = ButtonKind.Danger, enabled = !lwjglBusy)
                                    }
                                }
                                Row { Text("Resolution scale", color = Naro.PaperDim, modifier = Modifier.weight(1f)); Mono("${(settings.resolutionScale * 100).toInt()}%") }
                                Slider(settings.resolutionScale, { vm.setResolutionScale(it) }, valueRange = 0.5f..1.0f)
                            }
                        }
                    }
                }

                SettingsTab.JAVA -> {
                    item {
                        Text(
                            "Official Android ARM64 OpenJDK builds are downloaded on demand with SHA-256 verification (AngelAuraMC, GPLv2+CE) or imported manually (.tar.xz / .zip). Updates preserve your existing runtime until the new one passes validation.",
                            color = Naro.PaperDim,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    items(listOf(8, 17, 21), key = { it }) { major ->
                        val status = remember(major, rtRevision) { vm.runtimeStatus(major) }
                        val dist = remember(major) { vm.runtimeDistribution(major) }
                        val pickJre = androidx.activity.compose.rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                        ) { uri -> if (uri != null) vm.importRuntime(major, uri) }
                        val isThisBusy = busy == major
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Mono("Java $major")
                                            when (status) {
                                                is RuntimeStatus.Installed -> Tag("ready", Naro.Lichen)
                                                is RuntimeStatus.Corrupted -> Tag("corrupted", Naro.Rust)
                                                is RuntimeStatus.IncompatibleArch -> Tag("wrong arch", Naro.Rust)
                                                is RuntimeStatus.Unavailable -> Tag("not installed", Naro.PaperDim)
                                            }
                                        }
                                        if (dist != null) {
                                            Text(
                                                "${dist.minMinecraftHint} · ${com.narostudios.launcher.ui.components.formatBytes(dist.sizeBytes)} download · GPLv2+CE",
                                                color = Naro.PaperDim,
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                }
                                when (status) {
                                    is RuntimeStatus.Installed -> {
                                        val ver = status.detectedVersion ?: dist?.releaseVersion ?: "Java $major"
                                        val sizePart = if (status.sizeBytes > 0L) " · ${com.narostudios.launcher.ui.components.formatBytes(status.sizeBytes)}" else ""
                                        val srcPart = status.source?.let { s -> if (s.startsWith("catalog:")) " · official catalog" else " · manual import" } ?: ""
                                        Text("ARM64 verified: $ver$sizePart$srcPart", color = Naro.Lichen, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    is RuntimeStatus.Corrupted -> Text("Corrupted: ${status.reason}", color = Naro.Rust, style = MaterialTheme.typography.bodyMedium)
                                    is RuntimeStatus.IncompatibleArch -> Text("Incompatible architecture (${status.arch}); ARM64 (arm64-v8a) required", color = Naro.Rust, style = MaterialTheme.typography.bodyMedium)
                                    is RuntimeStatus.Unavailable -> Text("Download the verified ARM64 JRE or import a local .tar.xz / .zip archive.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (isThisBusy) {
                                    val p = rtProgress
                                    com.narostudios.launcher.ui.components.ProgressStrip(p?.fraction)
                                    if (p != null) {
                                        val bytesText = if (p.bytesTotal > 0L) {
                                            val speed = if (p.speedBps > 0L) " · ${com.narostudios.launcher.ui.components.formatBytes(p.speedBps)}/s" else ""
                                            "${p.stage}: ${com.narostudios.launcher.ui.components.formatBytes(p.bytesDone)} / ${com.narostudios.launcher.ui.components.formatBytes(p.bytesTotal)}$speed"
                                        } else p.stage
                                        Mono(bytesText, Naro.PaperDim)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (dist != null) {
                                        val dlLabel = when {
                                            isThisBusy -> "Working…"
                                            status is RuntimeStatus.Installed -> "Update"
                                            status is RuntimeStatus.Corrupted -> "Repair"
                                            else -> "Download"
                                        }
                                        NaroButton(dlLabel, { vm.downloadRuntime(major) }, kind = if (status is RuntimeStatus.Installed) ButtonKind.Quiet else ButtonKind.Primary, enabled = busy == null)
                                    }
                                    NaroButton("Import", { pickJre.launch(arrayOf("*/*")) }, kind = ButtonKind.Quiet, enabled = busy == null)
                                    if (status !is RuntimeStatus.Unavailable) {
                                        NaroButton("Remove", { confirmRemoveJava = major }, kind = ButtonKind.Danger, enabled = busy == null)
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsTab.CONTROLS -> {
                    item {
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row { Text("Touch sensitivity", color = Naro.PaperDim, modifier = Modifier.weight(1f)); Mono("%.1fx".format(settings.touchSensitivity)) }
                                Slider(settings.touchSensitivity, { vm.setTouchSensitivity(it) }, valueRange = 0.3f..2.5f)
                                Row { Text("Controls opacity", color = Naro.PaperDim, modifier = Modifier.weight(1f)); Mono("${(settings.controlsOpacity * 100).toInt()}%") }
                                Slider(settings.controlsOpacity, { vm.setControlsOpacity(it) }, valueRange = 0.2f..1.0f)
                                Row { Text("Controls scale", color = Naro.PaperDim, modifier = Modifier.weight(1f)); Mono("%.1fx".format(settings.controlsScale)) }
                                Slider(settings.controlsScale, { vm.setControlsScale(it) }, valueRange = 0.6f..1.5f)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Performance HUD in-game", color = Naro.Paper, modifier = Modifier.weight(1f))
                                    Switch(settings.showPerformanceHud, vm::setHud)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Show hotbar 1–9 strip", color = Naro.Paper, modifier = Modifier.weight(1f))
                                    Switch(settings.showHotbar, vm::setShowHotbar)
                                }
                            }
                        }
                    }
                }

                SettingsTab.SYSTEM -> {
                    item { SectionLabel("Downloads") }
                    item {
                        Panel(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Wi‑Fi only", color = Naro.Paper, style = MaterialTheme.typography.titleMedium)
                                    Text("Installs wait for an unmetered network.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                                }
                                Switch(settings.wifiOnlyDownloads, vm::setWifi)
                            }
                        }
                    }
                    item { SectionLabel("Game Management & Backups") }
                    val gi = inst
                    if (gi == null) item { Text("Install a version to manage its worlds and settings.", color = Naro.PaperDim) }
                    else item { GameManagement(gi, vm) }

                    item { SectionLabel("Diagnostics & Logs") }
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

                    item { SectionLabel("About & Native Audit") }
                    item {
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Mono("NARO Launcher ${BuildConfig.VERSION_NAME}")
                                Mono("${EngineBrand.NAME} ${EngineBrand.VERSION} · ${EngineBrand.PRODUCT_LINE}")
                                Text("Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                                val curBackend = remember(nativeRev, settings.selectedRendererId) { vm.backendStatusForId(settings.selectedRendererId) }
                                when (curBackend) {
                                    BackendStatus.Ready -> Tag("NARO ENGINE ready", Naro.Lichen)
                                    is BackendStatus.Missing -> Banner("NARO ENGINE prerequisites incomplete", curBackend.reason, BannerTone.Warning)
                                }
                                val audit = remember(nativeRev, settings.selectedRendererId) { vm.auditFor(settings.renderer) }
                                Text("Native runtime audit (${settings.selectedRendererId}):", color = Naro.Paper, style = MaterialTheme.typography.labelSmall)
                                Mono("• libpojavexec.so + libexithook.so: ${if (audit.engineBridgePresent) "ARM64 ready" else "missing"}", if (audit.engineBridgePresent) Naro.Lichen else Naro.Rust)
                                Mono("• Renderer lib: ${audit.glTranslationLib?.name ?: "missing (${settings.renderer.candidateLibNames.joinToString()})"}", if (audit.glTranslationLib != null) Naro.Lichen else Naro.Amber)
                                Mono("• Android LWJGL3 JARs: ${if (audit.lwjglAndroidJars.isNotEmpty()) "${audit.lwjglAndroidJars.size} installed" else "missing (runtimes/lwjgl)"}", if (audit.lwjglAndroidJars.isNotEmpty()) Naro.Lichen else Naro.Amber)
                                Mono("• LWJGL3 ARM64 native (liblwjgl.so): ${if (audit.hasLwjglCoreNative) "ARM64 ready (${audit.lwjglNativeLibs.size} libs)" else "missing (runtimes/natives)"}", if (audit.hasLwjglCoreNative) Naro.Lichen else Naro.Amber)
                                Mono("• libopenal.so: ${audit.openAlLib?.name ?: "not installed (optional audio)"}", Naro.PaperDim)
                                if (audit.rejectedNonArm64.isNotEmpty()) {
                                    Mono("• Rejected non-ARM64: ${audit.rejectedNonArm64.joinToString()}", Naro.Rust)
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    confirmRemoveJava?.let { major ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRemoveJava = null },
            title = { Text("Remove Java $major runtime?") },
            text = { Text("This deletes the ARM64 Java $major runtime files. Other Java runtimes, accounts, worlds, and installed Minecraft versions are preserved.") },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    confirmRemoveJava = null
                    vm.removeRuntime(major)
                }) { Text("Remove", color = Naro.Rust) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton({ confirmRemoveJava = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun InstanceTuning(
    inst: InstanceEntity,
    maxRam: Int,
    javaOverride: Int?,
    onRam: (Int) -> Unit,
    onPreset: (PerformancePreset) -> Unit,
    onJavaOverride: (Int?) -> Unit,
) {
    var ram by remember(inst.id, inst.ramMb) { mutableFloatStateOf(inst.ramMb.toFloat()) }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(inst.name, style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
            Row { Text("Memory", color = Naro.PaperDim, modifier = Modifier.weight(1f)); Mono("${ram.toInt()} MB") }
            Slider(ram, { ram = it }, valueRange = 512f..maxRam.coerceAtLeast(1024).toFloat(), onValueChangeFinished = { onRam((ram.toInt() / 256) * 256) })
            Text("Java runtime", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val choices: List<Pair<String, Int?>> = listOf("Auto" to null, "Java 8" to 8, "Java 17" to 17, "Java 21" to 21)
                choices.forEach { (label, value) ->
                    NaroButton(
                        label,
                        { onJavaOverride(value) },
                        kind = if (javaOverride == value) ButtonKind.Primary else ButtonKind.Quiet,
                    )
                }
            }
            Text(
                if (javaOverride == null) "Auto-selects the lowest installed ARM64 runtime compatible with ${inst.versionId}."
                else "Pinned to Java $javaOverride for this instance (fails if older than the version requires).",
                color = Naro.PaperDim,
                style = MaterialTheme.typography.labelSmall,
            )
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
