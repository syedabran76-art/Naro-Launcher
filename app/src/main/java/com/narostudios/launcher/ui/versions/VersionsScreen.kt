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
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.home.DownloadRow
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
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

    val installed = c.db.versions().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val downloads = c.db.downloads().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init { refresh() }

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
        viewModelScope.launch {
            val usedBy = c.db.instances().observeAll().first().filter { it.versionId == v.id }
            if (usedBy.isNotEmpty()) { message.value = "${v.id} is used by instance “${usedBy.first().name}”. Remove that instance first."; return@launch }
            c.db.versions().delete(v.id)
            c.paths.versionDir(v.id).deleteRecursively()
        }
    }
    fun dismissMessage() { message.value = null }
}

@Composable
fun VersionsScreen(container: AppContainer) {
    val vm = naroViewModel(container) { VersionsViewModel(it) }
    val manifest by vm.manifest.collectAsState()
    val filter by vm.filter.collectAsState()
    val query by vm.query.collectAsState()
    val installed by vm.installed.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val loaderUi by vm.loaderUi.collectAsState()
    val message by vm.message.collectAsState()
    val dlById = downloads.associateBy { it.id }
    val installedIds = installed.map { it.id }.toSet()

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader("Game files", "Versions") }
        message?.let { m -> item { Banner("Can't remove", m, BannerTone.Warning) { NaroButton("OK", vm::dismissMessage, kind = ButtonKind.Quiet) } } }

        if (installed.isNotEmpty()) {
            item { SectionLabel("Installed") }
            items(installed, key = { "i:" + it.id }) { v ->
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Mono(v.id, modifier = Modifier.weight(1f)); Tag(compat(container, v).label, Naro.Amber); Tag(v.loader, if (v.loader == "vanilla") Naro.PaperDim else Naro.Lichen); Tag("java ${v.javaMajor}")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (v.loader == "vanilla") {
                                NaroButton("Fabric", { vm.openLoaders(v.baseVersion, LoaderType.FABRIC) }, kind = ButtonKind.Quiet)
                                NaroButton("Quilt", { vm.openLoaders(v.baseVersion, LoaderType.QUILT) }, kind = ButtonKind.Quiet)
                            }
                            NaroButton("Remove", { vm.delete(v) }, kind = ButtonKind.Danger)
                        }
                    }
                }
            }
            item {
                Text("Forge and NeoForge need their installers run on a Java runtime on the device; that is not implemented yet.",
                    color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
            }
        }

        (loaderUi as? LoaderUi.Open)?.let { open ->
            item { LoaderPicker(open, onPick = { vm.installLoader(open.base, open.type, it) }, onClose = vm::closeLoaders) }
        }

        item { SectionLabel("Available") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VersionFilter.entries.forEach { f ->
                    NaroButton(f.label, { vm.filter.value = f }, kind = if (f == filter) ButtonKind.Primary else ButtonKind.Quiet)
                }
            }
        }
        item {
            OutlinedTextField(query, { vm.query.value = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search, e.g. 1.21") },
                keyboardOptions = KeyboardOptions.Default)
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
                    val busy = dl != null && (dl.state == DownloadState.RUNNING || dl.state == DownloadState.QUEUED)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Mono(e.id); Text(e.releaseTime.take(10), color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                            }
                            when {
                                e.id in installedIds -> Tag("Installed", Naro.Lichen)
                                busy -> Tag("Installing", Naro.Ember)
                                else -> NaroButton("Install", { vm.install(e.id) }, kind = ButtonKind.Quiet)
                            }
                        }
                        if (dl != null && (busy || dl.state == DownloadState.FAILED)) DownloadRow(dl, { vm.cancel(dl.id) }, vm::clearFinished)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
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
        runtimePinned = st !is com.narostudios.launcher.launcher.runtime.RuntimeStatus.Unavailable,
        runtimeInstalled = st is com.narostudios.launcher.launcher.runtime.RuntimeStatus.Installed,
        backendReady = com.narostudios.launcher.launcher.engine.FclBackend.status(c.app) == com.narostudios.launcher.launcher.engine.BackendStatus.Ready,
    )
}
