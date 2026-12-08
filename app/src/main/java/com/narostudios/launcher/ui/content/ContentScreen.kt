package com.narostudios.launcher.ui.content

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.core.SafePath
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ContentFolder(val key: String, val title: String, val blurb: String, val engineNote: String? = null)

private val FOLDERS = listOf(
    ContentFolder("saves", "Worlds", "Minecraft world saves for this instance."),
    ContentFolder("resourcepacks", "Resource packs", "Texture and resource packs placed in the instance folder."),
    ContentFolder("shaderpacks", "Shader packs", "Shader packs. GL4ES may not run modern shaders.", "Many Iris/Oculus-style shaders will not work on mobile GL translation."),
    ContentFolder("config", "Config", "Mod and game configuration files."),
    ContentFolder("screenshots", "Screenshots", "In-game screenshots written by Minecraft."),
    ContentFolder("logs", "Game logs", "latest.log and crash reports under the instance."),
)

class ContentViewModel(private val c: AppContainer) : ViewModel() {
    val instance = combine(c.settings.settings, c.instances.instances) { s, list ->
        list.firstOrNull { it.id == s.selectedInstanceId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val notice = MutableStateFlow<Pair<BannerTone, String>?>(null)
    val listing = MutableStateFlow<Pair<String, List<File>>>( "" to emptyList())

    fun dir(instId: String) = c.paths.instanceDir(instId)

    fun list(instId: String, sub: String) = viewModelScope.launch(Dispatchers.IO) {
        val root = File(dir(instId), sub)
        val files = root.listFiles()?.sortedBy { it.name.lowercase() }?.toList().orEmpty()
        listing.value = sub to files
    }

    val settings = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.narostudios.launcher.data.settings.AppSettings())
    val pendingDelete = MutableStateFlow<Triple<String,String,String>?>(null)

    fun requestDelete(instId: String, sub: String, name: String) = viewModelScope.launch {
        val s = settings.value
        if (s.confirmDeleteInstall) pendingDelete.value = Triple(instId, sub, name)
        else delete(instId, sub, name)
    }

    fun confirmPendingDelete() = viewModelScope.launch {
        val p = pendingDelete.value ?: return@launch
        pendingDelete.value = null
        delete(p.first, p.second, p.third)
    }

    fun cancelPendingDelete() { pendingDelete.value = null }

    fun delete(instId: String, sub: String, name: String) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val root = File(dir(instId), sub)
            val target = SafePath.resolve(root, name)
            if (!target.absolutePath.startsWith(root.absolutePath)) {
                notice.value = BannerTone.Error to "Refused unsafe path."
                return@launch
            }
            if (target.isDirectory) target.deleteRecursively() else target.delete()
            list(instId, sub)
            notice.value = BannerTone.Info to "Deleted $name"
        } catch (e: Exception) {
            notice.value = BannerTone.Error to (e.message ?: "Delete failed")
        }
    }

    fun dismiss() { notice.value = null }
}

@Composable
fun ContentScreen(container: AppContainer) {
    val vm = naroViewModel(container) { ContentViewModel(it) }
    val inst by vm.instance.collectAsState()
    val notice by vm.notice.collectAsState()
    val listing by vm.listing.collectAsState()
    val colors = LocalNaroColors.current
    var selected by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader("Content", "Worlds, packs, and files for the selected instance") }
        val pending by vm.pendingDelete.collectAsState()
        pending?.let { (instId, sub, name) ->
            item {
                Banner("Confirm delete", "Delete $name from $sub?", BannerTone.Error) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NaroButton("Delete", onClick = { vm.confirmPendingDelete() }, kind = ButtonKind.Danger)
                        NaroButton("Cancel", onClick = { vm.cancelPendingDelete() }, kind = ButtonKind.Quiet)
                    }
                }
            }
        }
        notice?.let { (tone, msg) ->
            item { Banner(if (tone == BannerTone.Error) "Error" else "Done", msg, tone) { NaroButton("OK", vm::dismiss, kind = ButtonKind.Quiet) } }
        }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (inst == null) {
                        Text("No instance selected", style = MaterialTheme.typography.titleMedium, color = colors.text)
                        Text("Install a version from Versions first.", style = MaterialTheme.typography.bodyMedium, color = colors.textDim)
                    } else {
                        Text(inst!!.name, style = MaterialTheme.typography.titleMedium, color = colors.text)
                        Mono(vm.dir(inst!!.id).absolutePath)
                        Text(
                            "Engine-critical files stay in app-specific storage. Use Settings → Game management for ZIP backup/restore via SAF.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textDim,
                        )
                    }
                }
            }
        }
        if (inst != null) {
            item { SectionLabel("Folders") }
            items(FOLDERS, key = { it.key }) { folder ->
                val count = remember(inst!!.id, folder.key) {
                    File(vm.dir(inst!!.id), folder.key).listFiles()?.size ?: 0
                }
                Panel(
                    Modifier.fillMaxWidth(),
                    accent = if (selected == folder.key) colors.accent else null,
                    onClick = {
                        selected = folder.key
                        vm.list(inst!!.id, folder.key)
                    },
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(folder.title, style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.weight(1f))
                            Tag("$count", colors.textDim)
                        }
                        Text(folder.blurb, style = MaterialTheme.typography.bodyMedium, color = colors.textDim)
                        folder.engineNote?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.warning)
                        }
                    }
                }
            }
            if (selected != null && listing.first == selected) {
                item { SectionLabel("Contents of $selected") }
                if (listing.second.isEmpty()) {
                    item {
                        Text("Empty folder.", color = colors.textDim, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }
                items(listing.second, key = { it.absolutePath }) { f ->
                    Panel(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(f.name, color = colors.text, style = MaterialTheme.typography.bodyLarge)
                                Mono(if (f.isDirectory) "folder" else "${f.length()} bytes")
                            }
                            NaroButton("Delete", onClick = { vm.requestDelete(inst!!.id, selected!!, f.name) }, kind = ButtonKind.Danger)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
