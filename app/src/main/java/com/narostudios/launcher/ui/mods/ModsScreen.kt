package com.narostudios.launcher.ui.mods

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.narostudios.launcher.data.db.InstalledModEntity
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.launcher.launcher.mods.ProjectHit
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.narostudios.launcher.ui.components.RailTab
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.ZalithRailScaffold
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModTarget(val instance: InstanceEntity, val version: InstalledVersionEntity)

sealed interface SearchUi {
    data object Idle : SearchUi
    data object Loading : SearchUi
    data class Error(val message: String) : SearchUi
    data class Results(val hits: List<ProjectHit>) : SearchUi
}

@OptIn(ExperimentalCoroutinesApi::class)
class ModsViewModel(private val c: AppContainer) : ViewModel() {
    val target = combine(c.settings.settings, c.instances.instances, c.db.versions().observeAll()) { s, insts, vers ->
        val inst = insts.firstOrNull { it.id == s.selectedInstanceId } ?: insts.firstOrNull()
        inst?.let { i -> vers.firstOrNull { it.id == i.versionId }?.let { ModTarget(i, it) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val installedMods = target.flatMapLatest { t -> if (t == null) flowOf(emptyList()) else c.db.mods().observe(t.instance.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val query = MutableStateFlow("")
    val search = MutableStateFlow<SearchUi>(SearchUi.Idle)
    val working = MutableStateFlow<Set<String>>(emptySet())
    val notice = MutableStateFlow<Pair<BannerTone, String>?>(null)

    fun runSearch() {
        val t = target.value ?: return
        search.value = SearchUi.Loading
        viewModelScope.launch {
            search.value = try { SearchUi.Results(c.modrinth.search(query.value.trim(), t.version.baseVersion, t.version.loader.takeIf { it != "vanilla" }).hits) }
            catch (e: Exception) { SearchUi.Error(e.userMessage()) }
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
                BannerTone.Info to if (u.isEmpty()) "Everything is up to date." else "${u.size} update(s) available: ${u.keys.joinToString { it.title }}. Remove and reinstall to update."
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
    val working by vm.working.collectAsState()
    val notice by vm.notice.collectAsState()
    val installedIds = installed.map { it.projectId }.toSet()
    var section by rememberSaveable { mutableStateOf(ModsSection.BROWSE) }

    LaunchedEffect(target?.version?.id) { if (target != null && target?.version?.loader != "vanilla" && search is SearchUi.Idle) vm.runSearch() }

    val tabs = listOf(
        RailTab(ModsSection.BROWSE, "Modrinth Browse", Icons.Rounded.Search),
        RailTab(ModsSection.INSTALLED, "Installed (${installed.size})", Icons.Rounded.Extension),
    )

    ZalithRailScaffold(tabs = tabs, selected = section, onSelect = { section = it }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { ScreenHeader("Modrinth", if (section == ModsSection.BROWSE) "Download Mods" else "Installed Mods") }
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
                if (installed.isEmpty()) {
                    item {
                        EmptyState("No mods installed", "Browse Modrinth to install mods for ${t.instance.name}.") {
                            NaroButton("Browse Modrinth", { section = ModsSection.BROWSE })
                        }
                    }
                } else {
                    items(installed, key = { "m:" + it.projectId }) { m ->
                        Panel(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.title, color = Naro.Paper, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (m.isDependency) Text("dependency", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                                }
                                Switch(m.enabled, { vm.toggle(m, it) })
                                NaroButton("Remove", { vm.remove(m) }, kind = ButtonKind.Danger)
                            }
                        }
                    }
                    item { NaroButton("Check for updates", vm::checkUpdates, kind = ButtonKind.Quiet) }
                }
            } else {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(query, { vm.query.value = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Search Modrinth mods") })
                        NaroButton("Search", vm::runSearch)
                    }
                }
                when (val s = search) {
                    SearchUi.Idle -> Unit
                    SearchUi.Loading -> item { ProgressStrip(null) }
                    is SearchUi.Error -> item { Banner("Search failed", s.message, BannerTone.Error) { NaroButton("Retry", vm::runSearch, kind = ButtonKind.Quiet) } }
                    is SearchUi.Results -> {
                        if (s.hits.isEmpty()) item { EmptyState("Nothing found", "No mods match for ${t.version.baseVersion} on ${t.version.loader}.") }
                        items(s.hits, key = { it.projectId }) { h ->
                            Panel(Modifier.fillMaxWidth()) {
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
                                        h.projectId in working -> Tag("Working", Naro.Ember)
                                        else -> NaroButton("Get", { vm.install(h.projectId) }, kind = ButtonKind.Primary)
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
}

private fun compact(n: Long) = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.1fK".format(n / 1_000.0)
    else -> n.toString()
}
