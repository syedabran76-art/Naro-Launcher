package com.narostudios.launcher.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.narostudios.engine.core.EngineBrand
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.data.db.DownloadEntity
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.launcher.diag.SessionStatus
import com.narostudios.launcher.diag.SessionSummary
import com.narostudios.launcher.launcher.downloads.DownloadState
import com.narostudios.launcher.launcher.downloads.InstallQueue
import com.narostudios.launcher.launcher.engine.BackendStatus
import com.narostudios.launcher.launcher.engine.LaunchState
import com.narostudios.launcher.launcher.engine.NaroEngineBackend
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.PlayerFaceAvatar
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.formatBytes
import com.narostudios.launcher.ui.diag.StageList
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUi(
    val instance: InstanceEntity? = null,
    val instances: List<InstanceEntity> = emptyList(),
    val version: InstalledVersionEntity? = null,
    val versions: List<InstalledVersionEntity> = emptyList(),
    val account: AccountEntity? = null,
    val renderer: RendererBackend = RendererBackend.MOBILEGLUES,
    val selectedRendererId: String = renderer.id,
    val downloads: List<DownloadEntity> = emptyList(),
    val launch: LaunchState = LaunchState.Idle,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val base = combine(
        c.settings.settings,
        c.instances.instances,
        c.db.versions().observeAll(),
        c.accounts.accounts,
        c.db.downloads().observeAll(),
    ) { s, insts, vers, accs, dls ->
        val inst = insts.firstOrNull { it.id == s.selectedInstanceId } ?: insts.firstOrNull()
        HomeUi(
            instance = inst,
            instances = insts,
            version = vers.firstOrNull { it.id == inst?.versionId },
            versions = vers,
            account = accs.firstOrNull { it.uuid == s.selectedAccountUuid } ?: accs.firstOrNull(),
            renderer = s.renderer,
            selectedRendererId = s.selectedRendererId,
            downloads = dls,
            launch = LaunchState.Idle,
        )
    }

    val ui: StateFlow<HomeUi> = combine(base, c.launchController.state) { b, l -> b.copy(launch = l) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi())

    fun play() {
        val id = ui.value.instance?.id ?: return
        viewModelScope.launch { c.launchController.launch(id) }
    }

    fun selectInstance(id: String) {
        viewModelScope.launch { c.instances.select(id) }
    }

    fun cancel(id: String) {
        viewModelScope.launch { InstallQueue.cancel(c, id) }
    }

    fun clearFinished() {
        viewModelScope.launch { c.db.downloads().clearFinished() }
    }

    fun dismissLaunch() = c.launchController.reset()
}

/**
 * Zalith Launcher 2-inspired Home Screen:
 * - Landscape: 70% ContentMenu (dashboard cards, engine status, last launch, downloads)
 *   + 30% docked ActionMenu card (Account avatar, Version selector, Launch button).
 * - Narrow Portrait fallback: ActionMenu card on top, ContentMenu below.
 */
@Composable
fun HomeScreen(
    container: AppContainer,
    onGoVersions: () -> Unit,
    onGoProfiles: () -> Unit,
    onGoSettings: () -> Unit = {},
    onGoControls: () -> Unit = {},
    onGoFiles: () -> Unit = {},
    onGoLogs: () -> Unit = {},
    onOpenSession: (String) -> Unit = {},
) {
    val vm = naroViewModel(container) { HomeViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.LaunchedEffect(lifecycleOwner, ui.launch) {
        val handed = ui.launch as? LaunchState.HandedOff ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val res = withContext(Dispatchers.IO) { container.sessions.result(handed.sessionId) }
                if (res != null) {
                    vm.dismissLaunch()
                    break
                }
                delay(1000)
            }
        }
    }
    val active = ui.downloads.filter {
        it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED || it.state == DownloadState.FAILED
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 560.dp
        if (isWide) {
            Row(Modifier.fillMaxSize()) {
                ContentMenu(
                    container = container,
                    ui = ui,
                    activeDownloads = active,
                    onGoVersions = onGoVersions,
                    onGoSettings = onGoSettings,
                    onGoControls = onGoControls,
                    onGoFiles = onGoFiles,
                    onGoLogs = onGoLogs,
                    onOpenSession = onOpenSession,
                    onSelectInstance = vm::selectInstance,
                    onCancelDownload = vm::cancel,
                    onClearDownloads = vm::clearFinished,
                    modifier = Modifier.weight(0.68f).fillMaxHeight(),
                )
                ActionMenu(
                    ui = ui,
                    onPlay = vm::play,
                    onDismissLaunch = vm::dismissLaunch,
                    onGoProfiles = onGoProfiles,
                    onGoVersions = onGoVersions,
                    onGoSettings = onGoSettings,
                    onSelectInstance = vm::selectInstance,
                    modifier = Modifier
                        .weight(0.32f)
                        .fillMaxHeight()
                        .padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    ActionMenu(
                        ui = ui,
                        onPlay = vm::play,
                        onDismissLaunch = vm::dismissLaunch,
                        onGoProfiles = onGoProfiles,
                        onGoVersions = onGoVersions,
                        onGoSettings = onGoSettings,
                        onSelectInstance = vm::selectInstance,
                        modifier = Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
                item {
                    SharedStorageBanner(container)
                }
                item {
                    ZalithQuickActionsCard(container, onGoControls, onGoFiles, onGoLogs)
                }
                item {
                    EngineStatusCard(container, ui, onGoSettings)
                }
                if (active.isNotEmpty()) {
                    item { SectionLabel("Active tasks") }
                    items(active, key = { it.id }) { d ->
                        DownloadRow(d, onCancel = { vm.cancel(d.id) }, onClear = vm::clearFinished)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContentMenu(
    container: AppContainer,
    ui: HomeUi,
    activeDownloads: List<DownloadEntity>,
    onGoVersions: () -> Unit,
    onGoSettings: () -> Unit,
    onGoControls: () -> Unit,
    onGoFiles: () -> Unit,
    onGoLogs: () -> Unit,
    onOpenSession: (String) -> Unit,
    onSelectInstance: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onClearDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SharedStorageBanner(container) }
        item {
            if (ui.instance == null) {
                Panel(Modifier.fillMaxWidth(), accent = Naro.Ember.copy(alpha = 0.5f)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Welcome to NARO Launcher", style = MaterialTheme.typography.titleLarge, color = Naro.Paper)
                        Text(
                            "Install a Minecraft Java Edition version to create your first instance. Powered by ${EngineBrand.NAME}.",
                            color = Naro.PaperDim,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            NaroButton("Download Minecraft", onGoVersions, icon = Icons.Rounded.Layers)
                            NaroButton("Engine Settings", onGoSettings, kind = ButtonKind.Quiet, icon = Icons.Rounded.Tune)
                        }
                    }
                }
            } else {
                InstanceHeroCard(ui, onGoVersions, onGoSettings)
            }
        }

        if (ui.instances.size > 1) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Installed Instances", style = MaterialTheme.typography.titleSmall, color = Naro.PaperDim)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ui.instances.take(4).forEach { inst ->
                                val selected = inst.id == ui.instance?.id
                                Surface(
                                    onClick = { onSelectInstance(inst.id) },
                                    shape = Naro.CutSmall,
                                    color = if (selected) Naro.EmberContainer else Naro.PanelHigh,
                                    border = androidx.compose.foundation.BorderStroke(
                                        0.75.dp,
                                        if (selected) Naro.Ember.copy(alpha = 0.6f) else Naro.Line,
                                    ),
                                ) {
                                    Text(
                                        inst.name,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) Naro.Paper else Naro.PaperDim,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item { ZalithQuickActionsCard(container, onGoControls, onGoFiles, onGoLogs) }
        item { EngineStatusCard(container, ui, onGoSettings) }

        if (activeDownloads.isNotEmpty()) {
            item { SectionLabel("Active tasks") }
            items(activeDownloads, key = { it.id }) { d ->
                DownloadRow(d, onCancel = { onCancelDownload(d.id) }, onClear = onClearDownloads)
            }
        }
    }
}

@Composable
private fun SharedStorageBanner(container: AppContainer) {
    val hasAccess by produceState(initialValue = com.narostudios.launcher.core.LauncherPaths.hasAllFilesAccess(container.app)) {
        while (true) {
            val granted = com.narostudios.launcher.core.LauncherPaths.hasAllFilesAccess(container.app)
            if (granted && !value) {
                withContext(Dispatchers.IO) {
                    com.narostudios.launcher.core.LauncherPaths.migrateLegacyToSharedIfNeeded(container.app)
                }
            }
            value = granted
            delay(1500)
        }
    }
    if (!hasAccess) {
        Banner(
            title = "Shared Storage",
            body = "Grant All Files Access to store Minecraft in /storage/emulated/0/NaroLauncher (no root needed, survives APK uninstalls).",
            tone = BannerTone.Info,
        ) {
            NaroButton("Grant Access", {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    runCatching {
                        container.app.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                android.net.Uri.parse("package:${container.app.packageName}"),
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }, kind = ButtonKind.Quiet)
        }
    }
}

@Composable
private fun ZalithQuickActionsCard(
    container: AppContainer,
    onGoControls: () -> Unit,
    onGoFiles: () -> Unit,
    onGoLogs: () -> Unit,
) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickActionRow(
                icon = Icons.Rounded.Gamepad,
                title = "Manage Control Layouts",
                subtitle = "Customize touch HUD buttons and profiles",
                onClick = onGoControls,
            )
            HorizontalDivider(color = Naro.Line.copy(alpha = 0.5f))
            QuickActionRow(
                icon = Icons.Rounded.FolderOpen,
                title = "Open main directory",
                subtitle = container.paths.gameRoot.absolutePath,
                onClick = {
                    val opened = runCatching {
                        container.app.startActivity(com.narostudios.launcher.core.NaroDocumentsProvider.openMainDirectoryIntent(container.app))
                    }.isSuccess
                    if (!opened) onGoFiles()
                },
                trailing = {
                    NaroButton("Browse", onGoFiles, kind = ButtonKind.Quiet)
                },
            )
            HorizontalDivider(color = Naro.Line.copy(alpha = 0.5f))
            QuickActionRow(
                icon = Icons.Rounded.Share,
                title = "Share log files",
                subtitle = "Inspect or export launch and crash logs",
                onClick = onGoLogs,
            )
        }
    }
}

@Composable
private fun QuickActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(Naro.CutSmall).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(Naro.CutSmall)
                .background(Naro.EmberContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Naro.Ember, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Naro.Paper)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@Composable
private fun InstanceHeroCard(
    ui: HomeUi,
    onGoVersions: () -> Unit,
    onGoSettings: () -> Unit,
) {
    val inst = ui.instance ?: return
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(inst.name, style = MaterialTheme.typography.titleLarge, color = Naro.Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ui.version?.let {
                        Tag(it.baseVersion, Naro.Ember)
                        Tag(it.loader, if (it.loader == "vanilla") Naro.PaperDim else Naro.Lichen)
                        Tag("Java ${it.javaMajor}", Naro.PaperDim)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NaroButton("Versions", onGoVersions, kind = ButtonKind.Quiet, icon = Icons.Rounded.Layers)
                NaroButton("Tune", onGoSettings, kind = ButtonKind.Quiet, icon = Icons.Rounded.Tune)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column {
                    Text("MEMORY", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim)
                    Mono("${inst.ramMb} MB")
                }
                Column {
                    Text("RENDERER", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim)
                    Mono(ui.selectedRendererId.removePrefix("custom:").removePrefix("apk:"))
                }
                Column {
                    Text("PROFILE", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim)
                    Mono(ui.account?.name ?: "None")
                }
            }
        }
    }
}

@Composable
private fun EngineStatusCard(
    container: AppContainer,
    ui: HomeUi,
    onGoSettings: () -> Unit,
) {
    val audit = remember(ui.selectedRendererId) { NaroEngineBackend.audit(container.app, ui.renderer) }
    val backendStatus = remember(ui.selectedRendererId) { NaroEngineBackend.statusForId(container.app, ui.selectedRendererId) }
    val ready = backendStatus == BackendStatus.Ready

    Panel(
        modifier = Modifier.fillMaxWidth(),
        accent = if (ready) Naro.Line else Naro.Amber.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(EngineBrand.NAME, style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
                    Tag(if (ready) "Ready" else "Setup needed", if (ready) Naro.Lichen else Naro.Amber)
                }
                Text(
                    if (ready) {
                        "${ui.selectedRendererId.removePrefix("apk:").removePrefix("custom:")} · LWJGL3 (${audit.lwjglNativeLibs.size} ARM64 libs) · Optimized"
                    } else {
                        (backendStatus as? BackendStatus.Missing)?.reason ?: "Check renderer, LWJGL3, or Java runtime in Settings."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Naro.PaperDim,
                )
            }
            if (!ready) {
                NaroButton("Setup", onGoSettings, kind = ButtonKind.Quiet)
            }
        }
    }
}

/**
 * Zalith Launcher 2-style ActionMenu card (right 30%):
 * 1. Account Avatar Row (skin head + username + account type badge)
 * 2. Selected Version / Instance selector with dropdown
 * 3. Launch status + prominent Play button anchored at bottom
 */
@Composable
private fun ActionMenu(
    ui: HomeUi,
    onPlay: () -> Unit,
    onDismissLaunch: () -> Unit,
    onGoProfiles: () -> Unit,
    onGoVersions: () -> Unit,
    onGoSettings: () -> Unit,
    onSelectInstance: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    var versionMenuOpen by remember { mutableStateOf(false) }

    Panel(modifier = modifier, containerColor = Naro.Panel) {
        Column(
            modifier = Modifier
                .then(if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1. Account Avatar Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Naro.CutSmall)
                    .background(Naro.PanelHigh.copy(alpha = 0.7f))
                    .clickable(onClick = onGoProfiles)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PlayerFaceAvatar(
                    name = ui.account?.name,
                    skinPath = ui.account?.skinPath,
                    size = 38.dp,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = ui.account?.name ?: "Add Account",
                        style = MaterialTheme.typography.titleSmall,
                        color = Naro.Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when (ui.account?.type) {
                            "microsoft" -> "Microsoft Account"
                            "offline" -> "Offline Profile"
                            else -> "Tap to sign in or create profile"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ui.account?.type == "microsoft") Naro.Lichen else Naro.PaperDim,
                    )
                }
            }

            HorizontalDivider(color = Naro.Line.copy(alpha = 0.55f))

            // 2. Version / Instance Selector
            Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(Naro.CutSmall)
                        .background(Naro.PanelHigh.copy(alpha = 0.5f))
                        .clickable {
                            if (ui.instances.size > 1) versionMenuOpen = true else onGoVersions()
                        }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = ui.instance?.name ?: "No Version Selected",
                            style = MaterialTheme.typography.titleSmall,
                            color = Naro.Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = ui.version?.let { "${it.baseVersion} · ${it.loader}" } ?: "Tap to install Minecraft",
                            style = MaterialTheme.typography.labelSmall,
                            color = Naro.PaperDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (ui.instances.size > 1) {
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Switch version", tint = Naro.PaperDim)
                    }
                    IconButton(onClick = onGoSettings, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Settings", tint = Naro.Ember, modifier = Modifier.size(20.dp))
                    }
                }

                DropdownMenu(
                    expanded = versionMenuOpen,
                    onDismissRequest = { versionMenuOpen = false },
                ) {
                    ui.instances.forEach { inst ->
                        DropdownMenuItem(
                            text = { Text(inst.name, color = Naro.Paper) },
                            onClick = {
                                onSelectInstance(inst.id)
                                versionMenuOpen = false
                            },
                        )
                    }
                }
            }

            // Launch error / state banner inside ActionMenu
            when (val st = ui.launch) {
                is LaunchState.Preparing -> Text(st.step, color = Naro.Ember, style = MaterialTheme.typography.labelSmall)
                is LaunchState.Blocked -> Banner(blockedTitle(st.reason), st.message, BannerTone.Warning) {
                    NaroButton("Dismiss", onDismissLaunch, kind = ButtonKind.Quiet)
                }
                is LaunchState.Failed -> Banner("Launch failed", st.message, BannerTone.Error) {
                    NaroButton("Dismiss", onDismissLaunch, kind = ButtonKind.Quiet)
                }
                is LaunchState.HandedOff -> Unit
                LaunchState.Idle -> Unit
            }

            if (!compact) Spacer(Modifier.weight(1f, fill = true))

            // 3. Big Zalith-style Launch Button
            val canLaunch = ui.instance != null && ui.account != null && ui.launch !is LaunchState.Preparing
            val buttonLabel = when {
                ui.launch is LaunchState.Preparing -> "Preparing…"
                ui.account == null -> "Create Profile First"
                ui.instance == null -> "Install Version First"
                else -> "Launch Game"
            }
            com.narostudios.launcher.ui.components.ScalingActionButton(
                onClick = {
                    when {
                        ui.account == null -> onGoProfiles()
                        ui.instance == null -> onGoVersions()
                        else -> onPlay()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                enabled = ui.launch !is LaunchState.Preparing,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = if (canLaunch) Naro.EmberDeep else Naro.EmberContainer,
                    contentColor = if (canLaunch) androidx.compose.ui.graphics.Color.White else Naro.Ember,
                ),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(buttonLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun blockedTitle(r: BlockReason) = when (r) {
    BlockReason.NO_NATIVE_BACKEND -> "Pojav/Amethyst native bridge missing"
    BlockReason.MISSING_GL_TRANSLATION -> "Renderer library missing"
    BlockReason.MISSING_LWJGL_ANDROID -> "Android LWJGL3 missing"
    BlockReason.NO_JAVA_RUNTIME -> "Java runtime needed"
    BlockReason.INCOMPATIBLE_ARCHITECTURE -> "Incompatible architecture"
    BlockReason.NOT_INSTALLED -> "Files missing"
    BlockReason.NO_ACCOUNT -> "Profile needed"
    BlockReason.NOT_SIGNED_IN -> "Sign-in expired"
    BlockReason.NO_MS_CLIENT_ID -> "Microsoft sign-in not configured"
}

@Composable
fun DownloadRow(d: DownloadEntity, onCancel: () -> Unit, onClear: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), containerColor = Naro.PanelHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.label, color = Naro.Paper, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                when (d.state) {
                    DownloadState.FAILED -> NaroButton("Clear", onClear, kind = ButtonKind.Quiet)
                    else -> NaroButton("Cancel", onCancel, kind = ButtonKind.Quiet)
                }
            }
            when (d.state) {
                DownloadState.FAILED -> Text(d.error ?: "Failed", color = Naro.Rust, style = MaterialTheme.typography.bodyMedium)
                DownloadState.QUEUED -> {
                    ProgressStrip(null)
                    Text("Queued", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                }
                else -> {
                    val p = if (d.bytesTotal > 0) d.bytesDone.toFloat() / d.bytesTotal else null
                    ProgressStrip(p)
                    Row {
                        Mono(
                            if (d.bytesTotal > 0) "${formatBytes(d.bytesDone)} / ${formatBytes(d.bytesTotal)}" else "Preparing",
                            Naro.PaperDim,
                            Modifier.weight(1f),
                        )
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
    val lifecycleOwner = LocalLifecycleOwner.current
    val s by produceState<SessionSummary?>(null, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val latest = withContext(Dispatchers.IO) { container.sessions.list().firstOrNull() }
                value = latest
                delay(if (latest?.status == SessionStatus.RUNNING) 1500L else 5000L)
            }
        }
    }
    val cur = s ?: return
    val status = cur.status
    val accent = when (status) {
        SessionStatus.SUCCESS -> Naro.Lichen
        SessionStatus.RUNNING -> Naro.Ember
        else -> Naro.Rust
    }
    Panel(Modifier.fillMaxWidth(), accent = accent.copy(alpha = 0.45f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (status == SessionStatus.RUNNING) "Launch in progress" else "Last launch",
                    style = MaterialTheme.typography.titleMedium,
                    color = Naro.Paper,
                    modifier = Modifier.weight(1f),
                )
                Tag(status.name, accent)
            }
            val m = cur.meta
            Text(
                "${m?.baseVersion ?: "?"} · ${m?.loader ?: ""} · ${m?.profileType ?: ""} profile",
                color = Naro.PaperDim,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (status == SessionStatus.RUNNING) {
                StageList(cur)
            } else {
                cur.result?.let { r ->
                    Text(
                        r.reason ?: if (status == SessionStatus.SUCCESS) "Exited normally." else "No reason recorded.",
                        color = Naro.Paper,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (status != SessionStatus.SUCCESS) {
                        Text(
                            "Cause: ${r.causeLabel ?: "Unknown"}${if (r.causeIdentified) "" else " (not identified)"} · last completed stage: ${r.lastStage ?: "none"}",
                            color = Naro.PaperDim,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            NaroButton("Session Details", { onOpen(cur.id) }, kind = ButtonKind.Quiet)
        }
    }
}
