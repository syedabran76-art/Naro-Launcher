package com.narostudios.launcher.ui.home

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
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
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.data.db.DownloadEntity
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.launcher.launcher.downloads.DownloadState
import com.narostudios.launcher.launcher.downloads.InstallQueue
import com.narostudios.launcher.launcher.engine.LaunchState
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.formatBytes
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUi(
    val instance: InstanceEntity? = null, val version: InstalledVersionEntity? = null, val account: AccountEntity? = null,
    val downloads: List<DownloadEntity> = emptyList(), val launch: LaunchState = LaunchState.Idle, val hasInstances: Boolean = false,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val base = combine(c.settings.settings, c.instances.instances, c.db.versions().observeAll(), c.accounts.accounts, c.db.downloads().observeAll()) { s, insts, vers, accs, dls ->
        val inst = insts.firstOrNull { it.id == s.selectedInstanceId } ?: insts.firstOrNull()
        HomeUi(inst, vers.firstOrNull { it.id == inst?.versionId }, accs.firstOrNull { it.uuid == s.selectedAccountUuid } ?: accs.firstOrNull(),
            dls, LaunchState.Idle, insts.isNotEmpty())
    }
    val ui: StateFlow<HomeUi> = combine(base, c.launchController.state) { b, l -> b.copy(launch = l) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi())

    fun play() { val id = ui.value.instance?.id ?: return; viewModelScope.launch { c.launchController.launch(id) } }
    fun cancel(id: String) { viewModelScope.launch { InstallQueue.cancel(c, id) } }
    fun clearFinished() { viewModelScope.launch { c.db.downloads().clearFinished() } }
    fun dismissLaunch() = c.launchController.reset()
}

@Composable
fun HomeScreen(container: AppContainer, onGoVersions: () -> Unit, onGoProfiles: () -> Unit, onOpenSession: (String) -> Unit = {}) {
    val vm = naroViewModel(container) { HomeViewModel(it) }
    val ui by vm.ui.collectAsState()
    val active = ui.downloads.filter { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED || it.state == DownloadState.FAILED }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Launch deck", "NARO") }

        item {
            if (ui.instance == null) {
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Nothing to launch yet", style = MaterialTheme.typography.titleLarge, color = Naro.Paper)
                        Text("Install a Minecraft version and an instance will be created for it.", color = Naro.PaperDim)
                        NaroButton("Browse versions", onGoVersions)
                    }
                }
            } else {
                InstancePanel(ui)
            }
        }

        item {
            when {
                ui.account == null -> Banner("No profile", "Create an offline profile or sign in with Microsoft before playing.", BannerTone.Warning) {
                    NaroButton("Open profiles", onGoProfiles, kind = ButtonKind.Quiet)
                }
                ui.instance != null -> LaunchBlock(ui.launch, onPlay = vm::play, onDismiss = vm::dismissLaunch)
            }
        }

        item { LastLaunchCard(container, onOpenSession) }

        if (active.isNotEmpty()) {
            item { SectionLabel("Activity") }
            items(active, key = { it.id }) { d -> DownloadRow(d, onCancel = { vm.cancel(d.id) }, onClear = vm::clearFinished) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun InstancePanel(ui: HomeUi) {
    val inst = ui.instance!!
    Panel(Modifier.fillMaxWidth(), accent = Naro.Ember.copy(alpha = 0.6f)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(inst.name, style = MaterialTheme.typography.titleLarge, color = Naro.Paper)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.version?.let { Tag(it.baseVersion, Naro.Paper); Tag(it.loader, if (it.loader == "vanilla") Naro.PaperDim else Naro.Lichen); Tag("java ${it.javaMajor}", Naro.PaperDim) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column { Text("MEMORY", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono("${inst.ramMb} MB") }
                Column { Text("PROFILE", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim); Mono(ui.account?.name ?: "none") }
            }
        }
    }
}

@Composable
private fun LaunchBlock(state: LaunchState, onPlay: () -> Unit, onDismiss: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val busy = state is LaunchState.Preparing
        NaroButton(if (busy) "Preparing…" else "Play", onPlay, Modifier.fillMaxWidth().height(64.dp), enabled = !busy, icon = Icons.Rounded.PlayArrow)
        when (state) {
            is LaunchState.Preparing -> Text(state.step, color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
            is LaunchState.Blocked -> Banner(blockedTitle(state.reason), state.message, BannerTone.Warning) {
                NaroButton("Dismiss", onDismiss, kind = ButtonKind.Quiet)
            }
            is LaunchState.Failed -> Banner("Launch failed", state.message, BannerTone.Error) { NaroButton("Dismiss", onDismiss, kind = ButtonKind.Quiet) }
            is LaunchState.HandedOff -> Text("Handed off to the game process. Stages are tracked below.", color = Naro.PaperDim)
            LaunchState.Idle -> Unit
        }
    }
}

private fun blockedTitle(r: BlockReason) = when (r) {
    BlockReason.NO_NATIVE_BACKEND -> "NARO ENGINE native bridge missing"
    BlockReason.MISSING_GL_TRANSLATION -> "OpenGL translation library missing"
    BlockReason.MISSING_LWJGL_ANDROID -> "Android LWJGL3 JARs missing"
    BlockReason.NO_JAVA_RUNTIME -> "Java runtime needed"
    BlockReason.INCOMPATIBLE_ARCHITECTURE -> "Incompatible architecture"
    BlockReason.NOT_INSTALLED -> "Files missing"
    BlockReason.NO_ACCOUNT -> "Profile needed"
    BlockReason.NOT_SIGNED_IN -> "Sign-in expired"
    BlockReason.NO_MS_CLIENT_ID -> "Microsoft sign-in not configured"
}

@Composable
fun DownloadRow(d: DownloadEntity, onCancel: () -> Unit, onClear: () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.label, color = Naro.Paper, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                when (d.state) {
                    DownloadState.FAILED -> NaroButton("Clear", onClear, kind = ButtonKind.Quiet)
                    else -> NaroButton("Cancel", onCancel, kind = ButtonKind.Quiet)
                }
            }
            when (d.state) {
                DownloadState.FAILED -> Text(d.error ?: "Failed", color = Naro.Rust, style = MaterialTheme.typography.bodyMedium)
                DownloadState.QUEUED -> { ProgressStrip(null); Text("Queued", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium) }
                else -> {
                    val p = if (d.bytesTotal > 0) d.bytesDone.toFloat() / d.bytesTotal else null
                    ProgressStrip(p)
                    Row {
                        Mono(if (d.bytesTotal > 0) "${formatBytes(d.bytesDone)} / ${formatBytes(d.bytesTotal)}" else "Preparing", Naro.PaperDim, Modifier.weight(1f))
                        if (d.speedBps > 0) Mono("${formatBytes(d.speedBps)}/s", Naro.PaperDim)
                    }
                }
            }
        }
    }
}

/** Live tracker for the newest launch attempt (polls the real stage log) and its final result. */
@Composable
private fun LastLaunchCard(container: AppContainer, onOpen: (String) -> Unit) {
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val s by androidx.compose.runtime.produceState<com.narostudios.launcher.diag.SessionSummary?>(null, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val latest = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { container.sessions.list().firstOrNull() }
                value = latest
                kotlinx.coroutines.delay(if (latest?.status == com.narostudios.launcher.diag.SessionStatus.RUNNING) 1500L else 5000L)
            }
        }
    }
    val cur = s ?: return
    val status = cur.status
    val accent = when (status) {
        com.narostudios.launcher.diag.SessionStatus.SUCCESS -> Naro.Lichen
        com.narostudios.launcher.diag.SessionStatus.RUNNING -> Naro.Ember
        else -> Naro.Rust
    }
    Panel(Modifier.fillMaxWidth(), accent = accent.copy(alpha = 0.6f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (status == com.narostudios.launcher.diag.SessionStatus.RUNNING) "Launch in progress" else "Last launch", style = MaterialTheme.typography.titleMedium, color = Naro.Paper, modifier = Modifier.weight(1f))
                Tag(status.name, accent)
            }
            val m = cur.meta
            Text("${m?.baseVersion ?: "?"} · ${m?.loader ?: ""} · ${m?.profileType ?: ""} profile", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
            if (status == com.narostudios.launcher.diag.SessionStatus.RUNNING) com.narostudios.launcher.ui.diag.StageList(cur)
            else {
                cur.result?.let { r ->
                    Text(r.reason ?: if (status == com.narostudios.launcher.diag.SessionStatus.SUCCESS) "Exited normally." else "No reason recorded.", color = Naro.Paper, style = MaterialTheme.typography.bodyMedium)
                    if (status != com.narostudios.launcher.diag.SessionStatus.SUCCESS) Text("Cause: ${r.causeLabel ?: "Unknown"}${if (r.causeIdentified) "" else " (not identified)"} · last completed stage: ${r.lastStage ?: "none"}", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
                }
            }
            NaroButton("Details", { onOpen(cur.id) }, kind = ButtonKind.Quiet)
        }
    }
}
