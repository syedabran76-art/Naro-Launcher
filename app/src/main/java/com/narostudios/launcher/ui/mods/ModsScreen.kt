package com.narostudios.launcher.ui.mods

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.data.db.InstalledModEntity
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.launcher.launcher.mods.ModCompat
import com.narostudios.launcher.launcher.mods.ModVersion
import com.narostudios.launcher.launcher.mods.ProjectHit
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.RailTab
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.ZalithRailScaffold
import com.narostudios.launcher.ui.components.formatBytes
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ModTarget(val instance: InstanceEntity, val version: InstalledVersionEntity)

sealed interface SearchUi {
    data object Idle : SearchUi
    data object Loading : SearchUi
    data class Error(val message: String) : SearchUi
    data class Results(val hits: List<ProjectHit>, val totalHits: Int = hits.size) : SearchUi
}

data class DependencyUi(
    val projectId: String,
    val title: String,
    val required: Boolean,
    val alreadyInstalled: Boolean,
)

data class ModDetailUi(
    val hit: ProjectHit,
    val loading: Boolean = true,
    val versions: List<ModVersion> = emptyList(),
    val selectedVersion: ModVersion? = null,
    val deps: List<DependencyUi> = emptyList(),
    val error: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ModsViewModel(private val c: AppContainer) : ViewModel() {
    val target = combine(c.settings.settings, c.instances.instances, c.db.versions().observeAll()) { s, insts, vers ->
        val inst = insts.firstOrNull { it.id == s.selectedInstanceId } ?: insts.firstOrNull()
        inst?.let { i -> vers.firstOrNull { it.id == i.versionId }?.let { ModTarget(i, it) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val installedMods = target.flatMapLatest { t -> if (t == null) flowOf(emptyList()) else c.db.mods().observe(t.instance.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val query = MutableStateFlow("")
    val sortIndex = MutableStateFlow("downloads")
    val category = MutableStateFlow<String?>(null)
    val search = MutableStateFlow<SearchUi>(SearchUi.Idle)
    val working = MutableStateFlow<Set<String>>(emptySet())
    val notice = MutableStateFlow<Pair<BannerTone, String>?>(null)
    val detail = MutableStateFlow<ModDetailUi?>(null)

    fun runSearch(append: Boolean = false) {
        val t = target.value ?: return
        val prev = (search.value as? SearchUi.Results)?.hits.orEmpty()
        val offset = if (append) prev.size else 0
        if (!append) search.value = SearchUi.Loading
        viewModelScope.launch {
            search.value = try {
                val q = query.value.trim()
                val idx = if (q.isNotBlank() && sortIndex.value == "downloads") "relevance" else sortIndex.value
                val res = c.modrinth.search(
                    query = q,
                    mcVersion = t.version.baseVersion,
                    loader = t.version.loader.takeIf { it != "vanilla" },
                    offset = offset,
                    limit = 20,
                    sortIndex = idx,
                    category = category.value,
                )
                SearchUi.Results(if (append) prev + res.hits else res.hits, res.totalHits)
            } catch (e: Exception) {
                SearchUi.Error(e.userMessage())
            }
        }
    }

    fun openModDetail(hit: ProjectHit, installedProjectIds: Set<String>) {
        val t = target.value ?: return
        detail.value = ModDetailUi(hit = hit, loading = true)
        viewModelScope.launch {
            try {
                val all = c.modrinth.versions(hit.projectId, t.version.baseVersion, t.version.loader)
                    .filter { it.files.isNotEmpty() && ModCompat.isCompatible(it, t.version.baseVersion, t.version.loader) }
                    .sortedByDescending { it.datePublished }
                val best = ModCompat.pickBest(all, t.version.baseVersion, t.version.loader) ?: all.firstOrNull()
                val deps = if (best != null) resolveDepsPreview(best, installedProjectIds) else emptyList()
                detail.value = ModDetailUi(
                    hit = hit,
                    loading = false,
                    versions = all,
                    selectedVersion = best,
                    deps = deps,
                )
            } catch (e: Exception) {
                detail.value = ModDetailUi(hit = hit, loading = false, error = e.userMessage())
            }
        }
    }

    fun selectDetailVersion(v: ModVersion, installedProjectIds: Set<String>) {
        val cur = detail.value ?: return
        detail.value = cur.copy(selectedVersion = v, loading = true)
        viewModelScope.launch {
            val deps = runCatching { resolveDepsPreview(v, installedProjectIds) }.getOrDefault(emptyList())
            detail.value = cur.copy(selectedVersion = v, deps = deps, loading = false)
        }
    }

    private suspend fun resolveDepsPreview(v: ModVersion, installedProjectIds: Set<String>): List<DependencyUi> {
        val t = target.value ?: return emptyList()
        val out = LinkedHashMap<String, DependencyUi>()
        val visited = HashSet<String>()
        suspend fun walk(ver: ModVersion, includeOptional: Boolean) {
            for (d in ver.dependencies) {
                val isReq = d.type == "required"
                val isOpt = d.type == "optional" && includeOptional
                if (!isReq && !isOpt) continue
                val depVer = when {
                    d.versionId != null -> runCatching { c.modrinth.version(d.versionId) }.getOrNull()
                    d.projectId != null -> runCatching {
                        ModCompat.pickBest(c.modrinth.versions(d.projectId, t.version.baseVersion, t.version.loader), t.version.baseVersion, t.version.loader)
                    }.getOrNull()
                    else -> null
                }
                val pid = depVer?.projectId ?: d.projectId ?: continue
                if (pid !in out) {
                    val title = runCatching { c.modrinth.project(pid).title }.getOrDefault(pid)
                    out[pid] = DependencyUi(
                        projectId = pid,
                        title = title,
                        required = isReq,
                        alreadyInstalled = pid in installedProjectIds,
                    )
                }
                if (isReq && depVer != null && visited.add(pid)) {
                    walk(depVer, includeOptional = false)
                }
            }
        }
        walk(v, includeOptional = true)
        return out.values.toList()
    }

    fun closeModDetail() { detail.value = null }

    fun installSelectedVersion(v: ModVersion, optionalPids: Set<String>) {
        val t = target.value ?: return
        working.value += v.projectId
        detail.value = null
        viewModelScope.launch {
            try {
                val done = c.mods.installVersion(t.instance.id, v, t.version.baseVersion, t.version.loader, optionalPids)
                notice.value = BannerTone.Info to if (done.isEmpty()) "Already installed." else "Installed ${done.size} file(s): ${done.joinToString { it.title }}."
            } catch (e: Exception) {
                notice.value = BannerTone.Error to e.userMessage()
            }
            working.value -= v.projectId
        }
    }

    fun install(projectId: String) {
        val t = target.value ?: return
        working.value += projectId
        viewModelScope.launch {
            try {
                val done = c.mods.install(t.instance.id, projectId, t.version.baseVersion, t.version.loader)
                notice.value = BannerTone.Info to if (done.isEmpty()) "Already installed." else "Installed ${done.size} file(s): ${done.joinToString { it.title }}."
            } catch (e: Exception) { notice.value = BannerTone.Error to e.userMessage() }
            working.value -= projectId
        }
    }

    fun toggle(m: InstalledModEntity, on: Boolean) { viewModelScope.launch { c.mods.setEnabled(m, on) } }
    fun remove(m: InstalledModEntity) { viewModelScope.launch { c.mods.remove(m) } }

    fun checkUpdates() {
        val t = target.value ?: return
        viewModelScope.launch {
            notice.value = try {
                val u = c.mods.updatesAvailable(t.instance.id, t.version.baseVersion, t.version.loader)
                BannerTone.Info to if (u.isEmpty()) "Everything is up to date." else "${u.size} update(s) available: ${u.keys.joinToString { it.title }}. Reinstall to update."
            } catch (e: Exception) { BannerTone.Error to e.userMessage() }
        }
    }
    fun dismissNotice() { notice.value = null }
}

private enum class ModsSection { INSTALLED, BROWSE }

@Composable
fun ModsScreen(container: AppContainer) {
    val vm = naroViewModel(container) { ModsViewModel(it) }
    val target by vm.target.collectAsState()
    val installed by vm.installedMods.collectAsState()
    val search by vm.search.collectAsState()
    val query by vm.query.collectAsState()
    val sortIndex by vm.sortIndex.collectAsState()
    val category by vm.category.collectAsState()
    val working by vm.working.collectAsState()
    val notice by vm.notice.collectAsState()
    val detail by vm.detail.collectAsState()
    val installedIds = installed.map { it.projectId }.toSet()
    var section by rememberSaveable { mutableStateOf(ModsSection.BROWSE) }
    var diskTick by remember { mutableIntStateOf(0) }

    val localFiles = remember(target?.instance?.id, installed, diskTick) {
        val t = target ?: return@remember emptyList()
        val trackedNames = installed.flatMap { listOf(it.fileName, it.fileName + ".disabled") }.toSet()
        container.mods.listLocalModFiles(t.instance.id).filterNot { it.name in trackedNames }
    }

    val importJar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val t = target ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            vm.viewModelScope.launch {
                val msg = withContext(Dispatchers.IO) {
                    val name = container.app.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                    } ?: "mod_${System.currentTimeMillis()}.jar"
                    val dir = container.paths.modsDir(t.instance.id).apply { mkdirs() }
                    val dest = SafePath.resolve(dir, SafePath.fileName(name))
                    container.app.contentResolver.openInputStream(uri)?.use { i ->
                        dest.outputStream().use { o -> i.copyTo(o) }
                    } ?: error("Cannot read selected jar")
                    dest.name
                }
                diskTick++
                vm.notice.value = BannerTone.Info to "Imported $msg into mods/"
            }
        }
    }

    LaunchedEffect(target?.version?.id) {
        if (target != null && target?.version?.loader != "vanilla" && search is SearchUi.Idle) vm.runSearch()
    }

    val tabs = listOf(
        RailTab(ModsSection.BROWSE, "Modrinth Browse", Icons.Rounded.Search),
        RailTab(ModsSection.INSTALLED, "Installed (${installed.size + localFiles.size})", Icons.Rounded.Extension),
    )

    ZalithRailScaffold(tabs = tabs, selected = section, onSelect = { section = it }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { ScreenHeader("Modrinth", if (section == ModsSection.BROWSE) "Download Mods & Dependencies" else "Installed Mods") }
            val t = target
            if (t == null) {
                item { EmptyState("No instance", "Install a Minecraft version first. Mods are installed per instance.") }
                return@LazyColumn
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.instance.name, color = Naro.Paper, style = MaterialTheme.typography.titleMedium)
                    Tag(t.version.baseVersion)
                    Tag(t.version.loader, Naro.Lichen)
                }
            }
            notice?.let { (tone, msg) -> item { Banner(if (tone == BannerTone.Error) "Couldn't finish" else "Done", msg, tone) { NaroButton("OK", vm::dismissNotice, kind = ButtonKind.Quiet) } } }

            if (t.version.loader == "vanilla") {
                item { Banner("Vanilla can't load mods", "Install Fabric or Quilt for ${t.version.baseVersion} from the Versions tab, then come back.", BannerTone.Warning) }
                return@LazyColumn
            }

            if (section == ModsSection.INSTALLED) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NaroButton("Import .jar", { importJar.launch(arrayOf("application/java-archive", "*/*")) }, kind = ButtonKind.Quiet, icon = Icons.Rounded.UploadFile)
                        if (installed.isNotEmpty()) {
                            NaroButton("Check Updates", vm::checkUpdates, kind = ButtonKind.Quiet)
                        }
                    }
                }
                if (installed.isEmpty() && localFiles.isEmpty()) {
                    item {
                        EmptyState("No mods installed", "Browse Modrinth to install mods (with dependencies) for ${t.instance.name}.") {
                            NaroButton("Browse Modrinth", { section = ModsSection.BROWSE })
                        }
                    }
                } else {
                    items(installed, key = { "m:" + it.projectId }) { m ->
                        Panel(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.title, color = Naro.Paper, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (m.isDependency) "${m.fileName} · dependency" else m.fileName, color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                                Switch(m.enabled, { vm.toggle(m, it) })
                                NaroButton("Remove", { vm.remove(m) }, kind = ButtonKind.Danger)
                            }
                        }
                    }
                    items(localFiles, key = { "f:" + it.absolutePath }) { f ->
                        val enabled = f.name.endsWith(".jar")
                        Panel(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(f.name.removeSuffix(".disabled"), color = Naro.Paper, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Local jar · ${formatBytes(f.length())}", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                }
                                Switch(enabled, { on ->
                                    val targetFile = File(f.parentFile, if (on) f.name.removeSuffix(".disabled") else f.name + ".disabled")
                                    f.renameTo(targetFile)
                                    diskTick++
                                })
                                NaroButton("Remove", {
                                    f.delete()
                                    diskTick++
                                }, kind = ButtonKind.Danger)
                            }
                        }
                    }
                }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(query, { vm.query.value = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Search Modrinth (e.g. Sodium, Fabric API, Iris)") })
                            NaroButton("Search", { vm.runSearch(append = false) })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("downloads" to "Popular", "relevance" to "Relevance", "newest" to "Newest", "updated" to "Updated").forEach { (id, label) ->
                                FilterChip(
                                    selected = sortIndex == id,
                                    onClick = { vm.sortIndex.value = id; vm.runSearch(append = false) },
                                    label = { Text(label) },
                                )
                            }
                            listOf(null to "All", "optimization" to "Optimization", "library" to "Library", "utility" to "Utility", "worldgen" to "Worldgen").forEach { (cat, label) ->
                                FilterChip(
                                    selected = category == cat,
                                    onClick = { vm.category.value = cat; vm.runSearch(append = false) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
                when (val s = search) {
                    SearchUi.Idle -> Unit
                    SearchUi.Loading -> item { ProgressStrip(null) }
                    is SearchUi.Error -> item { Banner("Search failed", s.message, BannerTone.Error) { NaroButton("Retry", { vm.runSearch() }, kind = ButtonKind.Quiet) } }
                    is SearchUi.Results -> {
                        if (s.hits.isEmpty()) item { EmptyState("Nothing found", "No mods match for ${t.version.baseVersion} on ${t.version.loader}.") }
                        items(s.hits, key = { it.projectId }) { h ->
                            Panel(
                                Modifier.fillMaxWidth().clickable { vm.openModDetail(h, installedIds) },
                            ) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.size(48.dp).clip(Naro.CutSmall)) {
                                        AsyncImage(h.iconUrl, h.title, Modifier.size(48.dp), contentScale = ContentScale.Crop)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(h.title, color = Naro.Paper, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(h.description, color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text("${h.author} · ${compact(h.downloads)} downloads", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                    }
                                    when {
                                        h.projectId in installedIds -> Tag("Installed", Naro.Lichen)
                                        h.projectId in working -> Tag("Installing…", Naro.Ember)
                                        else -> NaroButton("Versions", { vm.openModDetail(h, installedIds) }, kind = ButtonKind.Primary)
                                    }
                                }
                            }
                        }
                        if (s.hits.size < s.totalHits) {
                            item {
                                NaroButton("Load More (${s.hits.size}/${s.totalHits})", { vm.runSearch(append = true) }, kind = ButtonKind.Quiet, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    // Zalith-style Version & Dependency Picker Dialog
    detail?.let { d ->
        var selectedOptional by remember(d.selectedVersion?.id) { mutableStateOf(emptySet<String>()) }
        AlertDialog(
            onDismissRequest = vm::closeModDetail,
            title = { Text(d.hit.title) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(d.hit.description, style = MaterialTheme.typography.bodyMedium, color = Naro.PaperDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (d.loading) {
                        ProgressStrip(null)
                    } else if (d.error != null) {
                        Text(d.error, color = Naro.Rust)
                    } else if (d.versions.isEmpty()) {
                        Text("No compatible versions found.", color = Naro.PaperDim)
                    } else {
                        Text("Select Version", style = MaterialTheme.typography.labelLarge, color = Naro.Paper)
                        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 150.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(d.versions.take(15), key = { it.id }) { v ->
                                val isSel = v.id == d.selectedVersion?.id
                                val size = ModCompat.primaryFile(v).size
                                Surface(
                                    shape = Naro.CutSmall,
                                    color = if (isSel) Naro.EmberContainer else Naro.PanelHigh,
                                    border = BorderStroke(0.75.dp, if (isSel) Naro.Ember else Naro.Line),
                                    modifier = Modifier.fillMaxWidth().clickable { vm.selectDetailVersion(v, installedIds) },
                                ) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(v.versionNumber.ifEmpty { v.name }, color = Naro.Paper, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Tag(v.versionType, if (v.versionType == "release") Naro.Lichen else Naro.Amber)
                                        if (size > 0) Text(formatBytes(size), color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        if (d.deps.isNotEmpty()) {
                            HorizontalDivider(color = Naro.Line)
                            Text("Dependencies", style = MaterialTheme.typography.labelLarge, color = Naro.Paper)
                            LazyColumn(Modifier.heightIn(max = 120.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(d.deps, key = { it.projectId }) { dep ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (!dep.required && !dep.alreadyInstalled) {
                                            Checkbox(
                                                checked = dep.projectId in selectedOptional,
                                                onCheckedChange = { checked ->
                                                    selectedOptional = if (checked) selectedOptional + dep.projectId else selectedOptional - dep.projectId
                                                },
                                            )
                                        }
                                        Text(dep.title, color = Naro.Paper, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Tag(
                                            when {
                                                dep.alreadyInstalled -> "Installed"
                                                dep.required -> "Required (Auto)"
                                                else -> "Optional"
                                            },
                                            if (dep.alreadyInstalled) Naro.Lichen else if (dep.required) Naro.Amber else Naro.PaperDim,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val sel = d.selectedVersion
                TextButton(
                    enabled = sel != null && !d.loading,
                    onClick = { if (sel != null) vm.installSelectedVersion(sel, selectedOptional) },
                ) {
                    val reqCount = d.deps.count { it.required && !it.alreadyInstalled } + selectedOptional.size
                    Text(if (reqCount > 0) "Install (+ $reqCount deps)" else "Install")
                }
            },
            dismissButton = { TextButton(onClick = vm::closeModDetail) { Text("Close") } },
        )
    }
}

private fun compact(n: Long) = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.1fK".format(n / 1_000.0)
    else -> n.toString()
}
