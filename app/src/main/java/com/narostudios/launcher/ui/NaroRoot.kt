package com.narostudios.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.BuildConfig
import com.narostudios.launcher.MainRequest
import com.narostudios.launcher.data.db.DownloadEntity
import com.narostudios.launcher.launcher.downloads.DownloadState
import com.narostudios.launcher.launcher.downloads.InstallQueue
import com.narostudios.launcher.ui.about.AboutScreen
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.ScalingIconButton
import com.narostudios.launcher.ui.controls.ControlLayoutsScreen
import com.narostudios.launcher.ui.customize.CustomizeScreen
import com.narostudios.launcher.ui.diag.DiagnosticsScreen
import com.narostudios.launcher.ui.diag.SessionScreen
import com.narostudios.launcher.ui.downloads.DownloadsScreen
import com.narostudios.launcher.ui.files.FileManagerScreen
import com.narostudios.launcher.ui.home.DownloadRow
import com.narostudios.launcher.ui.home.HomeScreen
import com.narostudios.launcher.ui.logs.LogsScreen
import com.narostudios.launcher.ui.mods.ModsScreen
import com.narostudios.launcher.ui.renderers.RenderersScreen
import com.narostudios.launcher.ui.runtimes.JavaRuntimesScreen
import com.narostudios.launcher.ui.settings.SettingsScreen
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.theme.NaroTheme
import com.narostudios.launcher.ui.versions.VersionsScreen
import kotlinx.coroutines.launch

private enum class Dest(val label: String, val icon: ImageVector) {
    HOME("NARO Launcher", Icons.Rounded.Home),
    VERSIONS("Versions", Icons.Rounded.Layers),
    DOWNLOADS("Downloads", Icons.Rounded.Download),
    MODS("Mods", Icons.Rounded.Extension),
    ACCOUNTS("Accounts", Icons.Rounded.Person),
    CONTROLS("Control Layouts", Icons.Rounded.Gamepad),
    FILES("Main Directory", Icons.Rounded.FolderOpen),
    JAVA_RUNTIMES("Java", Icons.Rounded.Memory),
    RENDERERS("Renderers", Icons.Rounded.GraphicEq),
    LOGS("Logs", Icons.Rounded.Terminal),
    SETTINGS("Settings", Icons.Rounded.Tune),
    DIAGNOSTICS("Diagnostics", Icons.Rounded.BugReport),
    ABOUT("About", Icons.Rounded.Info),
}

/**
 * Zalith Launcher 2 landscape UI shell adapted for NARO Launcher:
 * - Compact 46dp TopBar with Back/Home, screen title, TaskDrawer toggle, and quick navigation icons.
 * - Full-screen content area (70/30 split on Home; NavigationRail on subscreens).
 * - Left-docked animated TaskDrawer for live downloads and installs.
 * - Full WindowInsets.safeDrawing support for Android 16 display cutouts and system bars.
 */
@Composable
fun NaroRoot(container: AppContainer, request: MainRequest? = null, onRequestConsumed: () -> Unit = {}) {
    NaroTheme {
        var dest by rememberSaveable { mutableStateOf(Dest.HOME) }
        var overlay by rememberSaveable { mutableStateOf<String?>(null) } // "logs", "logs:<sessionId>", "session:<id>"
        var tasksExpanded by rememberSaveable { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        val downloads by container.db.downloads().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
        val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = com.narostudios.launcher.data.settings.AppSettings())
        val accounts by container.accounts.accounts.collectAsStateWithLifecycle(initialValue = emptyList())
        val activeAccount = accounts.firstOrNull { it.uuid == settings.selectedAccountUuid } ?: accounts.firstOrNull()
        val activeDownloads = downloads.filter { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED || it.state == DownloadState.FAILED }
        val taskRunning = downloads.any { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }

        LaunchedEffect(request) {
            when (request) {
                is MainRequest.OpenSession -> {
                    overlay = "session:${request.id}"
                    onRequestConsumed()
                }
                is MainRequest.Retry -> {
                    dest = Dest.HOME
                    overlay = null
                    onRequestConsumed()
                    scope.launch { container.launchController.launch(request.instanceId) }
                }
                null -> Unit
            }
        }

        val inHome = dest == Dest.HOME && overlay == null
        BackHandler(enabled = !inHome || tasksExpanded) {
            when {
                tasksExpanded -> tasksExpanded = false
                overlay != null -> overlay = null
                dest != Dest.HOME -> dest = Dest.HOME
            }
        }

        val title = when {
            overlay == "logs" || overlay?.startsWith("logs:") == true -> "Logs"
            overlay?.startsWith("session:") == true -> "Launch Session"
            else -> dest.label
        }

        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(Naro.Ink)
                .windowInsetsPadding(WindowInsets.safeDrawing),
            color = Naro.Ink,
            contentColor = Naro.Paper,
        ) {
            Column(Modifier.fillMaxSize()) {
                ZalithTopBar(
                    title = title,
                    inHome = inHome,
                    currentDest = if (overlay == null) dest else null,
                    activeTaskCount = activeDownloads.size,
                    taskRunning = taskRunning,
                    accountName = activeAccount?.name,
                    onBack = {
                        if (overlay != null) overlay = null
                        else if (dest != Dest.HOME) dest = Dest.HOME
                    },
                    onHome = { overlay = null; dest = Dest.HOME },
                    onSelectDest = { target ->
                        overlay = null
                        dest = if (dest == target && overlay == null) Dest.HOME else target
                    },
                    onToggleTasks = { tasksExpanded = !tasksExpanded },
                )

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    NaroMainContent(
                        container = container,
                        dest = dest,
                        overlay = overlay,
                        onNavigate = { target ->
                            overlay = null
                            dest = target
                        },
                        onOpenOverlay = { overlay = it },
                        onCloseOverlay = { overlay = null },
                        onLaunchInstance = { id ->
                            overlay = null
                            dest = Dest.HOME
                            scope.launch { container.launchController.launch(id) }
                        },
                    )

                    androidx.compose.animation.AnimatedVisibility(visible = tasksExpanded, enter = fadeIn(), exit = fadeOut()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f))
                                .clickable { tasksExpanded = false },
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = tasksExpanded,
                        enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
                        exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
                        modifier = Modifier.align(Alignment.CenterStart).padding(8.dp),
                    ) {
                        TaskDrawer(
                            downloads = activeDownloads,
                            onCancel = { id -> scope.launch { InstallQueue.cancel(container, id) } },
                            onClear = { scope.launch { container.db.downloads().clearFinished() } },
                            onClose = { tasksExpanded = false },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NaroMainContent(
    container: AppContainer,
    dest: Dest,
    overlay: String?,
    onNavigate: (Dest) -> Unit,
    onOpenOverlay: (String) -> Unit,
    onCloseOverlay: () -> Unit,
    onLaunchInstance: (String) -> Unit,
) {
    val key = overlay ?: dest.name
    Crossfade(targetState = key, label = "naro_content") { targetKey ->
        when {
            targetKey == "logs" -> LogsScreen(container, null, onCloseOverlay)
            targetKey.startsWith("logs:") -> LogsScreen(container, targetKey.removePrefix("logs:"), onCloseOverlay)
            targetKey.startsWith("session:") -> SessionScreen(
                container = container,
                sessionId = targetKey.removePrefix("session:"),
                onBack = onCloseOverlay,
                onOpenLogs = { onOpenOverlay("logs:$it") },
                onRetry = onLaunchInstance,
            )
            else -> when (dest) {
                Dest.HOME -> HomeScreen(
                    container = container,
                    onGoVersions = { onNavigate(Dest.VERSIONS) },
                    onGoProfiles = { onNavigate(Dest.ACCOUNTS) },
                    onGoSettings = { onNavigate(Dest.SETTINGS) },
                    onGoControls = { onNavigate(Dest.CONTROLS) },
                    onGoFiles = { onNavigate(Dest.FILES) },
                    onGoLogs = { onNavigate(Dest.LOGS) },
                    onOpenSession = { onOpenOverlay("session:$it") },
                )
                Dest.VERSIONS -> VersionsScreen(container)
                Dest.DOWNLOADS -> DownloadsScreen(container)
                Dest.MODS -> ModsScreen(container)
                Dest.ACCOUNTS -> CustomizeScreen(container)
                Dest.CONTROLS -> ControlLayoutsScreen(container)
                Dest.FILES -> FileManagerScreen(container)
                Dest.JAVA_RUNTIMES -> JavaRuntimesScreen(container)
                Dest.RENDERERS -> RenderersScreen(container)
                Dest.LOGS -> LogsScreen(container, null) { onNavigate(Dest.HOME) }
                Dest.SETTINGS -> SettingsScreen(
                    container = container,
                    onOpenLogs = { onNavigate(Dest.LOGS) },
                    onOpenDiagnostics = { onNavigate(Dest.DIAGNOSTICS) },
                )
                Dest.DIAGNOSTICS -> DiagnosticsScreen(container) { onNavigate(Dest.HOME) }
                Dest.ABOUT -> AboutScreen(container)
            }
        }
    }
}

@Composable
private fun ZalithTopBar(
    title: String,
    inHome: Boolean,
    currentDest: Dest?,
    activeTaskCount: Int,
    taskRunning: Boolean,
    accountName: String?,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onSelectDest: (Dest) -> Unit,
    onToggleTasks: () -> Unit,
) {
    val quickNav = listOf(
        Dest.VERSIONS,
        Dest.DOWNLOADS,
        Dest.MODS,
        Dest.ACCOUNTS,
        Dest.JAVA_RUNTIMES,
        Dest.RENDERERS,
        Dest.LOGS,
        Dest.SETTINGS,
        Dest.ABOUT,
    )

    Surface(
        modifier = Modifier.fillMaxWidth().height(54.dp),
        color = Naro.Panel,
        border = BorderStroke(0.75.dp, Naro.Line),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 560.dp
            var menuOpen by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!inHome) {
                    ScalingIconButton(onClick = onBack, size = 40.dp, containerColor = Naro.PanelHigh, contentColor = Naro.Paper) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Naro.Paper, modifier = Modifier.size(20.dp))
                    }
                    ScalingIconButton(onClick = onHome, size = 40.dp, containerColor = Naro.EmberContainer, contentColor = Naro.Ember) {
                        Icon(Icons.Rounded.Home, contentDescription = "Home", tint = Naro.Ember, modifier = Modifier.size(20.dp))
                    }
                } else {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(com.narostudios.launcher.R.drawable.naro_logo),
                        contentDescription = "NARO Logo",
                        modifier = Modifier.size(34.dp).clip(Naro.CutSmall),
                    )
                }

                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Naro.Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (inHome) {
                        Text(
                            text = "${accountName ?: "No profile"} · v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Naro.PaperDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                ScalingIconButton(
                    onClick = onToggleTasks,
                    size = 40.dp,
                    containerColor = if (activeTaskCount > 0) Naro.EmberContainer else Naro.PanelHigh,
                    contentColor = if (activeTaskCount > 0) Naro.Ember else Naro.PaperDim,
                ) {
                    if (taskRunning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Naro.Ember)
                    } else {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = "Tasks",
                            tint = if (activeTaskCount > 0) Naro.Ember else Naro.PaperDim,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                if (isWide) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        quickNav.forEach { d ->
                            val selected = d == currentDest
                            ScalingIconButton(
                                onClick = { onSelectDest(d) },
                                size = 40.dp,
                                containerColor = if (selected) Naro.EmberContainer else Color.Transparent,
                                contentColor = if (selected) Naro.Ember else Naro.PaperDim,
                            ) {
                                Icon(
                                    imageVector = d.icon,
                                    contentDescription = d.label,
                                    tint = if (selected) Naro.Ember else Naro.PaperDim,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                } else {
                    Box {
                        ScalingIconButton(
                            onClick = { menuOpen = true },
                            size = 40.dp,
                            containerColor = Naro.PanelHigh,
                            contentColor = Naro.Paper,
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = "Navigation Menu", tint = Naro.Ember, modifier = Modifier.size(20.dp))
                        }
                        androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            quickNav.forEach { d ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(d.label, color = if (d == currentDest) Naro.Ember else Naro.Paper) },
                                    leadingIcon = { Icon(d.icon, null, tint = if (d == currentDest) Naro.Ember else Naro.PaperDim) },
                                    onClick = { menuOpen = false; onSelectDest(d) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskDrawer(
    downloads: List<DownloadEntity>,
    onCancel: (String) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(min = 280.dp, max = 360.dp)
            .fillMaxWidth(0.35f),
        shape = Naro.Cut,
        color = Naro.Panel,
        border = BorderStroke(0.75.dp, Naro.Line),
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Tasks & Downloads", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
                    Text("${downloads.size} active or recent", style = MaterialTheme.typography.labelSmall, color = Naro.PaperDim)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (downloads.any { it.state == DownloadState.FAILED || it.state == DownloadState.DONE }) {
                        NaroButton("Clear", onClear, kind = ButtonKind.Quiet)
                    }
                    ScalingIconButton(onClick = onClose, size = 32.dp, containerColor = Naro.PanelHigh) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Naro.PaperDim, modifier = Modifier.size(16.dp))
                    }
                }
            }

            HorizontalDivider(color = Naro.Line.copy(alpha = 0.5f))

            if (downloads.isEmpty()) {
                EmptyState(
                    title = "No active tasks",
                    body = "Version installs and mod downloads appear here.",
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(downloads, key = { it.id }) { dl ->
                        DownloadRow(dl, onCancel = { onCancel(dl.id) }, onClear = onClear)
                    }
                }
            }
        }
    }
}
