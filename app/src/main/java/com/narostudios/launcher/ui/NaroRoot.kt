package com.narostudios.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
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
import com.narostudios.launcher.MainRequest
import com.narostudios.launcher.data.db.DownloadEntity
import com.narostudios.launcher.launcher.downloads.DownloadState
import com.narostudios.launcher.launcher.downloads.InstallQueue
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.customize.CustomizeScreen
import com.narostudios.launcher.ui.diag.DiagnosticsScreen
import com.narostudios.launcher.ui.diag.SessionScreen
import com.narostudios.launcher.ui.home.DownloadRow
import com.narostudios.launcher.ui.home.HomeScreen
import com.narostudios.launcher.ui.logs.LogsScreen
import com.narostudios.launcher.ui.mods.ModsScreen
import com.narostudios.launcher.ui.settings.SettingsScreen
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.theme.NaroTheme
import com.narostudios.launcher.ui.versions.VersionsScreen
import kotlinx.coroutines.launch

private enum class Dest(val label: String, val icon: ImageVector) {
    HOME("NARO Launcher", Icons.Rounded.Home),
    VERSIONS("Versions", Icons.Rounded.Layers),
    MODS("Mods", Icons.Rounded.Extension),
    STYLE("Accounts & Style", Icons.Rounded.Person),
    SETTINGS("Settings", Icons.Rounded.Tune),
}

/**
 * Zalith-style launcher shell:
 * - Compact 48dp TopBar with Back/Home, screen title, Task Drawer toggle, and quick navigation icons.
 * - Slide-out Task Drawer for live downloads/installs.
 * - Full-screen content area for Launcher Home (70/30 split) or Rail-based subscreens.
 */
@Composable
fun NaroRoot(container: AppContainer, request: MainRequest? = null, onRequestConsumed: () -> Unit = {}) {
    NaroTheme {
        var dest by rememberSaveable { mutableStateOf(Dest.HOME) }
        var overlay by rememberSaveable { mutableStateOf<String?>(null) }   // "logs", "logs:<sessionId>", "diag", "session:<id>"
        var tasksExpanded by rememberSaveable { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val downloads by container.db.downloads().observeAll().collectAsState(initial = emptyList())
        val activeDownloads = downloads.filter { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED || it.state == DownloadState.FAILED }
        val taskRunning = downloads.any { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }

        LaunchedEffect(request) {
            when (request) {
                is MainRequest.OpenSession -> {
                    dest = Dest.SETTINGS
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
            overlay == "diag" -> "Diagnostics"
            overlay?.startsWith("session:") == true -> "Launch Session"
            else -> dest.label
        }

        Scaffold(
            containerColor = Naro.Ink,
            topBar = {
                ZalithTopBar(
                    title = title,
                    inHome = inHome,
                    currentDest = if (overlay == null) dest else null,
                    activeTaskCount = activeDownloads.size,
                    taskRunning = taskRunning,
                    tasksExpanded = tasksExpanded,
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
            },
        ) { pad ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
            ) {
                val o = overlay
                when {
                    o == "logs" -> LogsScreen(container, null) { overlay = null }
                    o != null && o.startsWith("logs:") -> LogsScreen(container, o.removePrefix("logs:")) { overlay = null }
                    o == "diag" -> DiagnosticsScreen(container) { overlay = null }
                    o != null && o.startsWith("session:") -> SessionScreen(
                        container,
                        o.removePrefix("session:"),
                        onBack = { overlay = null },
                        onOpenLogs = { overlay = "logs:$it" },
                        onRetry = { id ->
                            overlay = null
                            dest = Dest.HOME
                            scope.launch { container.launchController.launch(id) }
                        },
                    )
                    else -> when (dest) {
                        Dest.HOME -> HomeScreen(
                            container = container,
                            onGoVersions = { dest = Dest.VERSIONS },
                            onGoProfiles = { dest = Dest.STYLE },
                            onGoSettings = { dest = Dest.SETTINGS },
                            onOpenSession = { overlay = "session:$it" },
                        )
                        Dest.VERSIONS -> VersionsScreen(container)
                        Dest.MODS -> ModsScreen(container)
                        Dest.STYLE -> CustomizeScreen(container)
                        Dest.SETTINGS -> SettingsScreen(
                            container = container,
                            onOpenLogs = { overlay = "logs" },
                            onOpenDiagnostics = { overlay = "diag" },
                        )
                    }
                }

                // Scrim + Zalith-style slide-out Task Drawer
                AnimatedVisibility(
                    visible = tasksExpanded,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable { tasksExpanded = false },
                    )
                }

                AnimatedVisibility(
                    visible = tasksExpanded,
                    enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
                    modifier = Modifier.align(Alignment.CenterStart),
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

@Composable
private fun ZalithTopBar(
    title: String,
    inHome: Boolean,
    currentDest: Dest?,
    activeTaskCount: Int,
    taskRunning: Boolean,
    tasksExpanded: Boolean,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onSelectDest: (Dest) -> Unit,
    onToggleTasks: () -> Unit,
) {
    Surface(
        color = Naro.Panel.copy(alpha = 0.94f),
        contentColor = Naro.Paper,
        tonalElevation = 3.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(visible = !inHome) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Naro.Paper, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onHome, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.Home, contentDescription = "Home", tint = Naro.PaperDim, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                }

                Crossfade(targetState = title, modifier = Modifier.weight(1f).padding(start = 8.dp), label = "TopBarTitle") { t ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (inHome) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(Naro.Pill)
                                    .background(Naro.Ember),
                            )
                        }
                        Text(
                            text = t,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Naro.Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Task / Download Drawer pill
                Row(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(Naro.Pill)
                        .background(
                            when {
                                tasksExpanded -> Naro.EmberContainer
                                taskRunning -> Naro.Ember.copy(alpha = 0.16f)
                                else -> Naro.PanelHigh
                            },
                        )
                        .border(
                            0.75.dp,
                            if (tasksExpanded || taskRunning) Naro.Ember.copy(alpha = 0.5f) else Naro.Line,
                            Naro.Pill,
                        )
                        .clickable(onClick = onToggleTasks)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (taskRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Naro.Ember,
                        )
                    } else {
                        Icon(Icons.Rounded.Download, contentDescription = "Tasks", tint = Naro.PaperDim, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = if (activeTaskCount > 0) "Tasks ($activeTaskCount)" else "Tasks",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (taskRunning || tasksExpanded) Naro.Ember else Naro.PaperDim,
                    )
                }

                // Quick navigation icons matching Zalith Launcher 2 top bar
                listOf(Dest.VERSIONS, Dest.MODS, Dest.STYLE, Dest.SETTINGS).forEach { d ->
                    val active = currentDest == d
                    IconButton(
                        onClick = { onSelectDest(d) },
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .size(38.dp)
                            .clip(Naro.CutSmall)
                            .background(if (active) Naro.EmberContainer else Color.Transparent),
                    ) {
                        Icon(
                            d.icon,
                            contentDescription = d.label,
                            tint = if (active) Naro.Ember else Naro.PaperDim,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Naro.Line.copy(alpha = 0.55f)))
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
            .widthIn(max = 320.dp)
            .fillMaxWidth(0.85f)
            .padding(10.dp),
        shape = Naro.Cut,
        color = Naro.Panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, Naro.Line),
        tonalElevation = 6.dp,
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tasks & Downloads", style = MaterialTheme.typography.titleMedium, color = Naro.Paper, modifier = Modifier.weight(1f))
                if (downloads.any { it.state == DownloadState.FAILED }) {
                    NaroButton("Clear", onClear, kind = ButtonKind.Quiet)
                    Spacer(Modifier.width(6.dp))
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Naro.PaperDim)
                }
            }
            if (downloads.isEmpty()) {
                EmptyState("No active tasks", "Version installs and asset downloads will appear here.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(downloads, key = { it.id }) { d ->
                        DownloadRow(d, onCancel = { onCancel(d.id) }, onClear = onClear)
                    }
                }
            }
        }
    }
}
