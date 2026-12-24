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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.narostudios.launcher.ui.customize.CustomizeScreen
import com.narostudios.launcher.ui.diag.DiagnosticsScreen
import com.narostudios.launcher.ui.diag.SessionScreen
import com.narostudios.launcher.ui.downloads.DownloadsScreen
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
    HOME("Home", Icons.Rounded.Home),
    VERSIONS("Versions", Icons.Rounded.Layers),
    DOWNLOADS("Downloads", Icons.Rounded.Download),
    MODS("Mods", Icons.Rounded.Extension),
    ACCOUNTS("Accounts", Icons.Rounded.Person),
    JAVA_RUNTIMES("Java Runtimes", Icons.Rounded.Memory),
    RENDERERS("Renderers", Icons.Rounded.GraphicEq),
    LOGS("Logs", Icons.Rounded.Terminal),
    SETTINGS("Settings", Icons.Rounded.Tune),
    DIAGNOSTICS("Diagnostics", Icons.Rounded.BugReport),
    ABOUT("About", Icons.Rounded.Info),
}

/**
 * Landscape-first NARO Launcher shell:
 * - On landscape/tablet (>= 600dp wide): persistent scrollable Left Sidebar with NARO branding,
 *   all 11 destinations, and compact status footer + full-height main content.
 * - On narrow portrait (< 600dp wide): compact TopBar with slide-out navigation drawer + task drawer.
 * - Full WindowInsets.safeDrawing support so nothing clips behind system bars or cutouts.
 */
@Composable
fun NaroRoot(container: AppContainer, request: MainRequest? = null, onRequestConsumed: () -> Unit = {}) {
    NaroTheme {
        var dest by rememberSaveable { mutableStateOf(Dest.HOME) }
        var overlay by rememberSaveable { mutableStateOf<String?>(null) } // "logs", "logs:<sessionId>", "session:<id>"
        var tasksExpanded by rememberSaveable { mutableStateOf(false) }
        var portraitMenuOpen by rememberSaveable { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        val downloads by container.db.downloads().observeAll().collectAsState(initial = emptyList())
        val settings by container.settings.settings.collectAsState(initial = com.narostudios.launcher.data.settings.AppSettings())
        val accounts by container.accounts.accounts.collectAsState(initial = emptyList())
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
        BackHandler(enabled = !inHome || tasksExpanded || portraitMenuOpen) {
            when {
                portraitMenuOpen -> portraitMenuOpen = false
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

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Naro.Ink)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val isLandscape = maxWidth >= 600.dp

            if (isLandscape) {
                Row(Modifier.fillMaxSize()) {
                    NaroSidebar(
                        currentDest = if (overlay == null) dest else null,
                        activeDownloadsCount = activeDownloads.size,
                        taskRunning = taskRunning,
                        selectedAccountName = activeAccount?.name ?: "No account",
                        rendererName = settings.selectedRendererId,
                        onSelect = { target ->
                            overlay = null
                            dest = target
                        },
                        onToggleTasks = { tasksExpanded = !tasksExpanded },
                    )
                    Box(Modifier.weight(1f).fillMaxHeight()) {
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
                    }
                }
            } else {
                Scaffold(
                    containerColor = Naro.Ink,
                    contentWindowInsets = WindowInsets(0),
                    topBar = {
                        PortraitTopBar(
                            title = title,
                            inHome = inHome,
                            activeTaskCount = activeDownloads.size,
                            taskRunning = taskRunning,
                            onMenu = { portraitMenuOpen = !portraitMenuOpen },
                            onBack = {
                                if (overlay != null) overlay = null
                                else if (dest != Dest.HOME) dest = Dest.HOME
                            },
                            onHome = { overlay = null; dest = Dest.HOME },
                            onToggleTasks = { tasksExpanded = !tasksExpanded },
                        )
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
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
                    }
                }
            }

            // Portrait navigation drawer overlay
            AnimatedVisibility(visible = !isLandscape && portraitMenuOpen, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { portraitMenuOpen = false },
                )
            }
            AnimatedVisibility(
                visible = !isLandscape && portraitMenuOpen,
                enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                NaroSidebar(
                    currentDest = if (overlay == null) dest else null,
                    activeDownloadsCount = activeDownloads.size,
                    taskRunning = taskRunning,
                    selectedAccountName = activeAccount?.name ?: "No account",
                    rendererName = settings.selectedRendererId,
                    onSelect = { target ->
                        overlay = null
                        dest = target
                        portraitMenuOpen = false
                    },
                    onToggleTasks = {
                        portraitMenuOpen = false
                        tasksExpanded = !tasksExpanded
                    },
                )
            }

            // Task Drawer overlay
            AnimatedVisibility(visible = tasksExpanded, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { tasksExpanded = false },
                )
            }
            AnimatedVisibility(
                visible = tasksExpanded,
                enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd),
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
                    onOpenSession = { onOpenOverlay("session:$it") },
                )
                Dest.VERSIONS -> VersionsScreen(container)
                Dest.DOWNLOADS -> DownloadsScreen(container)
                Dest.MODS -> ModsScreen(container)
                Dest.ACCOUNTS -> CustomizeScreen(container)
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
private fun NaroSidebar(
    currentDest: Dest?,
    activeDownloadsCount: Int,
    taskRunning: Boolean,
    selectedAccountName: String,
    rendererName: String,
    onSelect: (Dest) -> Unit,
    onToggleTasks: () -> Unit,
) {
    Surface(
        modifier = Modifier.width(214.dp).fillMaxHeight(),
        color = Naro.Panel,
        border = BorderStroke(1.dp, Naro.Line),
    ) {
        Column(Modifier.fillMaxSize()) {
            // Branding header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(Naro.CutSmall)
                        .background(Naro.Ember),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("N", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = Naro.Ink)
                }
                Column(Modifier.weight(1f)) {
                    Text("NARO", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Naro.Paper)
                    Text("LAUNCHER", style = MaterialTheme.typography.labelSmall, color = Naro.Ember)
                }
                IconButton(onClick = onToggleTasks, modifier = Modifier.size(32.dp)) {
                    if (taskRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Naro.Ember,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Tasks",
                            tint = if (activeDownloadsCount > 0) Naro.Ember else Naro.PaperDim,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = Naro.Line)

            // Scrollable navigation list so all 11 items fit on any phone height
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(Dest.entries) { d ->
                    val selected = d == currentDest
                    val bg = if (selected) Naro.EmberContainer else Color.Transparent
                    val fg = if (selected) Naro.Ember else Naro.Paper
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(Naro.CutSmall)
                            .background(bg)
                            .border(
                                width = if (selected) 0.75.dp else 0.dp,
                                color = if (selected) Naro.Ember.copy(alpha = 0.45f) else Color.Transparent,
                                shape = Naro.CutSmall,
                            )
                            .clickable { onSelect(d) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(d.icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                        Text(
                            text = d.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (d == Dest.DOWNLOADS && activeDownloadsCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(Naro.Pill)
                                    .background(Naro.Ember)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            ) {
                                Text("$activeDownloadsCount", style = MaterialTheme.typography.labelSmall, color = Naro.Ink)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = Naro.Line)

            // Bottom secondary telemetry strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Naro.Ink.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = selectedAccountName,
                    style = MaterialTheme.typography.labelMedium,
                    color = Naro.Paper,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$rendererName · v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Naro.PaperDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PortraitTopBar(
    title: String,
    inHome: Boolean,
    activeTaskCount: Int,
    taskRunning: Boolean,
    onMenu: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onToggleTasks: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().height(52.dp),
        color = Naro.Panel,
        border = BorderStroke(0.5.dp, Naro.Line),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = if (inHome) onMenu else onBack) {
                Icon(
                    imageVector = if (inHome) Icons.Rounded.Menu else Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = if (inHome) "Menu" else "Back",
                    tint = Naro.Paper,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Naro.Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!inHome) {
                IconButton(onClick = onHome) {
                    Icon(Icons.Rounded.Home, contentDescription = "Home", tint = Naro.PaperDim)
                }
            }
            IconButton(onClick = onToggleTasks) {
                if (taskRunning) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Naro.Ember)
                } else {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = "Tasks",
                        tint = if (activeTaskCount > 0) Naro.Ember else Naro.PaperDim,
                    )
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
            .widthIn(min = 280.dp, max = 380.dp)
            .fillMaxWidth(0.75f),
        color = Naro.Panel,
        border = BorderStroke(1.dp, Naro.Line),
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
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Naro.PaperDim)
                    }
                }
            }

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
