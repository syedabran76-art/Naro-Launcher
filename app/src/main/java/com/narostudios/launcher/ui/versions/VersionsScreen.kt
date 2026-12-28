package com.narostudios.launcher.ui.versions

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.data.db.DownloadEntity
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.launcher.downloads.DownloadState
import com.narostudios.launcher.launcher.downloads.InstallQueue
import com.narostudios.launcher.launcher.downloads.InstallWorker
import com.narostudios.launcher.launcher.versions.LoaderInfo
import com.narostudios.launcher.launcher.versions.LoaderType
import com.narostudios.launcher.launcher.versions.ManifestEntry
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.formatBytes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.narostudios.launcher.ui.components.RailTab
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.ZalithRailScaffold
import com.narostudios.launcher.ui.home.DownloadRow
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class VersionFilter(val label: String, val types: Set<String>) {
    RELEASE("Release", setOf("release")), SNAPSHOT("Snapshot", setOf("snapshot")), OLD("Legacy", setOf("old_beta", "old_alpha"))
}

sealed interface ManifestUi {
    data object Loading : ManifestUi
    data class Error(val message: String) : ManifestUi
    data class Loaded(val entries: List<ManifestEntry>, val fromCache: Boolean) : ManifestUi
}

sealed interface LoaderUi {
    data object Hidden : LoaderUi
    data class Open(val base: String, val type: LoaderType, val versions: List<LoaderInfo>?, val error: String?) : LoaderUi
}

class VersionsViewModel(private val c: AppContainer) : ViewModel() {
    val manifest = MutableStateFlow<ManifestUi>(ManifestUi.Loading)
    val filter = MutableStateFlow(VersionFilter.RELEASE)
    val query = MutableStateFlow("")
    val loaderUi = MutableStateFlow<LoaderUi>(LoaderUi.Hidden)
    val message = MutableStateFlow<String?>(null)
    val validation = MutableStateFlow<Map<String, com.narostudios.launcher.diag.ValidationResult>>(emptyMap())
    val usage = MutableStateFlow<Map<String, Long>>(emptyMap())
    val busy = MutableStateFlow<Set<String>>(emptySet())
    val confirmRemove = MutableStateFlow<InstalledVersionEntity?>(null)

    val installed = c.db.versions().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val downloads = c.db.downloads().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        refresh()
        viewModelScope.launch {
            installed.collect { list ->
                validation.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { list.mapNotNull { v -> c.installValidator.last(v.id)?.let { v.id to it } }.toMap() }
                usage.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { list.associate { v -> v.id to diskUsage(v) } }
            }
        }
        // Re-read persisted validation results whenever an install/repair finishes (state change only, not progress ticks).
        viewModelScope.launch {
            downloads.map { l -> l.map { it.id to it.state } }.distinctUntilChanged().collect {
                validation.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { installed.value.mapNotNull { v -> c.installValidator.last(v.id)?.let { v.id to it } }.toMap() }
            }
        }
    }

    /** Bytes used by the version's own files plus the data of instances that use it (libraries/assets are shared and not counted). */
    private suspend fun diskUsage(v: InstalledVersionEntity): Long {
        fun size(f: java.io.File) = f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val own = size(c.paths.versionDir(v.id))
        val inst = c.db.instances().observeAll().first().filter { it.versionId == v.id }.sumOf { size(c.paths.instanceDir(it.id)) }
        return own + inst
    }

    fun verify(v: InstalledVersionEntity) {
        busy.value += v.id
        viewModelScope.launch {
            com.narostudios.launcher.diag.NaroLog.i("Versions", "Verifying ${v.id} (checksums)")
            val r = c.installValidator.validate(v.id, deep = true)
            com.narostudios.launcher.diag.NaroLog.log(if (r.problems.isEmpty()) com.narostudios.launcher.diag.Severity.INFO else com.narostudios.launcher.diag.Severity.ERROR,
                "Versions", "Verification of ${v.id}: ${r.state} (${r.checkedFiles} files, ${r.problems.size} problems)${r.problems.take(5).joinToString("") { "\n  - $it" }}")
            validation.value = validation.value + (v.id to r)
            busy.value -= v.id
        }
    }

    /** Re-runs the installer, which skips files whose checksums already match and re-downloads the rest. */
    fun repair(v: InstalledVersionEntity) {
        viewModelScope.launch {
            com.narostudios.launcher.diag.NaroLog.i("Versions", "Repair requested for ${v.id}")
            if (v.loader == "vanilla") InstallQueue.vanilla(c, v.id)
            else v.loaderVersion?.let { InstallQueue.loader(c, LoaderType.valueOf(v.loader.uppercase()), v.baseVersion, it) }
        }
    }

    fun refresh() {
        manifest.value = ManifestUi.Loading
        viewModelScope.launch {
            manifest.value = try { c.versionRepo.manifest().let { ManifestUi.Loaded(it.manifest.versions, it.fromCache) } }
            catch (e: Exception) { ManifestUi.Error(e.userMessage()) }
        }
    }

    fun install(id: String) { viewModelScope.launch { InstallQueue.vanilla(c, id) } }
    fun cancel(id: String) { viewModelScope.launch { InstallQueue.cancel(c, id) } }
    fun clearFinished() { viewModelScope.launch { c.db.downloads().clearFinished() } }

    fun openLoaders(base: String, type: LoaderType) {
        loaderUi.value = LoaderUi.Open(base, type, null, null)
        viewModelScope.launch {
            loaderUi.value = try { LoaderUi.Open(base, type, c.versionRepo.loaderVersions(type, base), null) }
            catch (e: Exception) { LoaderUi.Open(base, type, null, e.userMessage()) }
        }
    }
    fun closeLoaders() { loaderUi.value = LoaderUi.Hidden }
    fun installLoader(base: String, type: LoaderType, v: String) { viewModelScope.launch { InstallQueue.loader(c, type, base, v) }; closeLoaders() }

    fun delete(v: InstalledVersionEntity) {
        confirmRemove.value = null
        viewModelScope.launch {
            val usedBy = c.db.instances().observeAll().first().filter { it.versionId == v.id }
            if (usedBy.isNotEmpty()) { message.value = "${v.id} is used by instance “${usedBy.first().name}”. Remove that instance first."; return@launch }
            c.db.versions().delete(v.id)
            c.paths.versionDir(v.id).deleteRecursively()
        }
    }
    fun dismissMessage() { message.value = null }
}

private enum class VersionSection { INSTALLED, DOWNLOAD }

@Composable
fun VersionsScreen(container: AppContainer) {
    val vm = naroViewModel(container) { VersionsViewModel(it) }
    val manifest by vm.manifest.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val loaderUi by vm.loaderUi.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val validation by vm.validation.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val confirmRemove by vm.confirmRemove.collectAsStateWithLifecycle()
    val dlById = downloads.associateBy { it.id }
    val installedIds = installed.map { it.id }.toSet()
    var section by rememberSaveable { mutableStateOf(VersionSection.INSTALLED) }

    val tabs = listOf(
        RailTab(VersionSection.INSTALLED, "Installed (${installed.size})", Icons.Rounded.Layers),
        RailTab(VersionSection.DOWNLOAD, "Download Game", Icons.Rounded.Download),
    )

    ZalithRailScaffold(tabs = tabs, selected = section, onSelect = { section = it }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            message?.let { m -> item { Banner("Can't remove", m, BannerTone.Warning) { NaroButton("OK", vm::dismissMessage, kind = ButtonKind.Quiet) } } }

            if (section == VersionSection.INSTALLED) {
                item { ScreenHeader("Game management", "Installed Versions") }
                if (installed.isEmpty()) {
                    item {
                        EmptyState("No versions installed", "Download a Minecraft version to start playing.") {
                            NaroButton("Browse Downloads", { section = VersionSection.DOWNLOAD })
                        }
                    }
                } else {
                    items(installed, key = { "i:" + it.id }) { v ->
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Mono(v.id, modifier = Modifier.weight(1f))
                                    Tag(compat(container, v).label, Naro.Amber)
                                    Tag(v.loader, if (v.loader == "vanilla") Naro.PaperDim else Naro.Lichen)
                                    Tag("Java ${v.javaMajor}")
                                }
                                val vr = validation[v.id]
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    when (vr?.state) {
                                        null, com.narostudios.launcher.diag.InstallState.UNVERIFIED -> Tag("Unverified", Naro.PaperDim)
                                        com.narostudios.launcher.diag.InstallState.VERIFIED -> Tag(if (vr.deep) "Verified · checksums" else "Verified · sizes", Naro.Lichen)
                                        com.narostudios.launcher.diag.InstallState.INCOMPLETE -> Tag("Incomplete · ${vr.problems.size}", Naro.Rust)
                                    }
                                    usage[v.id]?.let { Mono("${formatBytes(it)} used", Naro.PaperDim) }
                                }
                                if (vr != null && vr.problems.isNotEmpty()) {
                                    Text(vr.problems.take(3).joinToString("\n") + if (vr.problems.size > 3) "\n… ${vr.problems.size - 3} more (see Logs)" else "", color = Naro.Rust, style = MaterialTheme.typography.labelSmall)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NaroButton(if (v.id in busy) "Verifying…" else "Verify", { vm.verify(v) }, kind = ButtonKind.Quiet, enabled = v.id !in busy)
                                    NaroButton("Repair", { vm.repair(v) }, kind = ButtonKind.Quiet)
                                    if (v.loader == "vanilla") {
                                        NaroButton("Fabric", { vm.openLoaders(v.baseVersion, LoaderType.FABRIC) }, kind = ButtonKind.Quiet)
                                        NaroButton("Quilt", { vm.openLoaders(v.baseVersion, LoaderType.QUILT) }, kind = ButtonKind.Quiet)
                                    }
                                    NaroButton("Remove", { vm.confirmRemove.value = v }, kind = ButtonKind.Danger)
                                }
                            }
                        }
                    }
                    item {
                        Text(
                            "Forge and NeoForge need their installers run on a Java runtime on the device; that is not implemented yet.",
                            color = Naro.PaperDim,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                (loaderUi as? LoaderUi.Open)?.let { open ->
                    item { LoaderPicker(open, onPick = { vm.installLoader(open.base, open.type, it) }, onClose = vm::closeLoaders) }
                }
            } else {
                item { ScreenHeader("Mojang manifest", "Download Minecraft") }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VersionFilter.entries.forEach { f ->
                            NaroButton(f.label, { vm.filter.value = f }, kind = if (f == filter) ButtonKind.Primary else ButtonKind.Quiet)
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        query,
                        { vm.query.value = it },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Search, e.g. 1.21") },
                        keyboardOptions = KeyboardOptions.Default,
                    )
                }
                when (val m = manifest) {
                    ManifestUi.Loading -> item { ProgressStrip(null) }
                    is ManifestUi.Error -> item { Banner("Couldn't load versions", m.message, BannerTone.Error) { NaroButton("Retry", vm::refresh, kind = ButtonKind.Quiet) } }
                    is ManifestUi.Loaded -> {
                        if (m.fromCache) item { Banner("Offline", "Showing the last list downloaded. Installing needs a connection.", BannerTone.Info) }
                        val shown = m.entries.filter { it.type in filter.types && (query.isBlank() || it.id.contains(query.trim(), true)) }
                        if (shown.isEmpty()) item { EmptyState("No matches", "Try another filter or search term.") }
                        items(shown.take(200), key = { it.id }) { e ->
                            val dl = dlById[InstallWorker.trackerId(InstallWorker.KIND_VANILLA, e.id, null)]
                            val busyDl = dl != null && (dl.state == DownloadState.RUNNING || dl.state == DownloadState.QUEUED)
                            Panel(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Mono(e.id)
                                            Text(e.releaseTime.take(10), color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        when {
                                            e.id in installedIds -> Tag("Installed", Naro.Lichen)
                                            busyDl -> Tag("Installing", Naro.Ember)
                                            else -> NaroButton("Install", { vm.install(e.id) }, kind = ButtonKind.Primary)
                                        }
                                    }
                                    if (dl != null && (busyDl || dl.state == DownloadState.FAILED)) {
                                        DownloadRow(dl, { vm.cancel(dl.id) }, vm::clearFinished)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    confirmRemove?.let { v ->
        AlertDialog(
            onDismissRequest = { vm.confirmRemove.value = null },
            title = { Text("Remove ${v.id}?") },
            text = { Text("This deletes the version files. Worlds and data inside instances are kept, but you cannot launch this version until it is installed again.") },
            confirmButton = { TextButton({ vm.delete(v) }) { Text("Remove", color = Naro.Rust) } },
            dismissButton = { TextButton({ vm.confirmRemove.value = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LoaderPicker(open: LoaderUi.Open, onPick: (String) -> Unit, onClose: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), accent = Naro.Lichen.copy(alpha = 0.6f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${open.type.displayName} for ${open.base}", style = MaterialTheme.typography.titleMedium, color = Naro.Paper, modifier = Modifier.weight(1f))
                NaroButton("Close", onClose, kind = ButtonKind.Quiet)
            }
            when {
                open.error != null -> Text(open.error, color = Naro.Rust)
                open.versions == null -> ProgressStrip(null)
                open.versions.isEmpty() -> Text("No ${open.type.displayName} loader exists for ${open.base}.", color = Naro.PaperDim)
                else -> open.versions.take(8).forEach { lv ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(lv.version) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Mono(lv.version, modifier = Modifier.weight(1f)); if (lv.stable) Tag("stable", Naro.Lichen) else Tag("unstable", Naro.Amber)
                    }
                }
            }
        }
    }
}

private fun compat(c: AppContainer, v: InstalledVersionEntity): com.narostudios.launcher.launcher.versions.Compat {
    val st = c.runtimeManager.status(v.javaMajor)
    return com.narostudios.launcher.launcher.versions.VersionCompat.assess(
        v.javaMajor,
        runtimePinned = c.runtimeManager.distributionFor(v.javaMajor) != null || st is com.narostudios.launcher.launcher.runtime.RuntimeStatus.Installed,
        runtimeInstalled = st is com.narostudios.launcher.launcher.runtime.RuntimeStatus.Installed,
        backendReady = com.narostudios.launcher.launcher.engine.NaroEngineBackend.status(c.app) == com.narostudios.launcher.launcher.engine.BackendStatus.Ready,
    )
}
