package com.narostudios.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.MainRequest
import com.narostudios.launcher.ui.accounts.AccountsScreen
import com.narostudios.launcher.ui.content.ContentScreen
import com.narostudios.launcher.ui.customize.CustomizeScreen
import com.narostudios.launcher.ui.diag.DiagnosticsScreen
import com.narostudios.launcher.ui.diag.SessionScreen
import com.narostudios.launcher.ui.downloads.DownloadsScreen
import com.narostudios.launcher.ui.home.HomeScreen
import com.narostudios.launcher.ui.logs.LogsScreen
import com.narostudios.launcher.ui.mods.ModsScreen
import com.narostudios.launcher.ui.settings.SettingsScreen
import com.narostudios.launcher.ui.theme.LocalNaroColors
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.theme.NaroTheme
import com.narostudios.launcher.ui.versions.VersionsScreen
import kotlinx.coroutines.launch

private enum class Dest(val label: String, val shortLabel: String, val icon: ImageVector) {
    HOME("Home", "Home", Icons.Rounded.Home),
    VERSIONS("Versions", "Vers", Icons.Rounded.Layers),
    DOWNLOADS("Downloads", "Down", Icons.Rounded.Download),
    MODS("Mods", "Mods", Icons.Rounded.Extension),
    CONTENT("Content", "Files", Icons.Rounded.Inventory2),
    ACCOUNTS("Accounts", "Acct", Icons.Rounded.AccountCircle),
    STYLE("Style", "Style", Icons.Rounded.Checkroom),
    SETTINGS("Settings", "Setup", Icons.Rounded.Settings),
    LOGS("Logs", "Logs", Icons.Rounded.Terminal),
}

/**
 * Landscape-first root: navigation rail on wide layouts, bottom bar on narrow.
 * Overlays (session detail, diagnostics) stack above the selected destination.
 */
@Composable
fun NaroRoot(container: AppContainer, request: MainRequest? = null, onRequestConsumed: () -> Unit = {}) {
    val settings by container.settings.settings.collectAsState(
        initial = com.narostudios.launcher.data.settings.AppSettings()
    )
    NaroTheme(themeMode = settings.themeMode, density = settings.uiDensity) {
        val colors = LocalNaroColors.current
        var dest by rememberSaveable { mutableStateOf(Dest.HOME) }
        var overlay by rememberSaveable { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val config = LocalConfiguration.current
        val landscape = config.screenWidthDp >= 600

        LaunchedEffect(request) {
            when (request) {
                is MainRequest.OpenSession -> {
                    dest = Dest.LOGS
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
        BackHandler(enabled = overlay != null) { overlay = null }

        Row(Modifier.fillMaxSize().background(colors.bg)) {
            if (landscape) {
                NaroNavRail(current = dest, onSelect = { dest = it; overlay = null })
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .then(if (!landscape) Modifier.padding(bottom = 0.dp) else Modifier)
                ) {
                    val o = overlay
                    when {
                        o == "logs" -> LogsScreen(container, null) { overlay = null }
                        o != null && o.startsWith("logs:") ->
                            LogsScreen(container, o.removePrefix("logs:")) { overlay = null }
                        o == "diag" -> DiagnosticsScreen(container) { overlay = null }
                        o != null && o.startsWith("session:") ->
                            SessionScreen(
                                container, o.removePrefix("session:"),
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
                                container,
                                onGoVersions = { dest = Dest.VERSIONS },
                                onGoProfiles = { dest = Dest.ACCOUNTS },
                                onGoDownloads = { dest = Dest.DOWNLOADS },
                                onOpenSession = { overlay = "session:$it" },
                            )
                            Dest.VERSIONS -> VersionsScreen(container)
                            Dest.DOWNLOADS -> DownloadsScreen(container)
                            Dest.MODS -> ModsScreen(container)
                            Dest.CONTENT -> ContentScreen(container)
                            Dest.ACCOUNTS -> AccountsScreen(container)
                            Dest.STYLE -> CustomizeScreen(container)
                            Dest.SETTINGS -> SettingsScreen(
                                container,
                                onOpenLogs = { dest = Dest.LOGS },
                                onOpenDiagnostics = { overlay = "diag" },
                            )
                            Dest.LOGS -> LogsScreen(container, null) { dest = Dest.SETTINGS }
                        }
                    }
                }
                if (!landscape) {
                    NaroNavBar(current = dest, onSelect = { dest = it; overlay = null })
                }
            }
        }
    }
}

@Composable
private fun NaroNavRail(current: Dest, onSelect: (Dest) -> Unit) {
    val colors = LocalNaroColors.current
    Column(
        Modifier
            .width(Naro.RailWidth)
            .fillMaxHeight()
            .background(colors.panel)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "NARO",
            style = MaterialTheme.typography.labelSmall,
            color = colors.accent,
            modifier = Modifier.padding(bottom = 16.dp),
        )
        Dest.entries.forEach { d ->
            val on = d == current
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Tab) { onSelect(d) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(if (on) colors.accent else colors.panel),
                )
                Spacer(Modifier.height(6.dp))
                Icon(
                    d.icon, d.label,
                    tint = if (on) colors.accent else colors.textDim,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    d.shortLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (on) colors.text else colors.textDim,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Icon(Icons.Rounded.PlayArrow, null, tint = colors.accent.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun NaroNavBar(current: Dest, onSelect: (Dest) -> Unit) {
    val colors = LocalNaroColors.current
    // All destinations reachable on narrow screens via horizontal scroll — none hidden.
    Column(Modifier.fillMaxWidth().background(colors.panel).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
        Row(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Dest.entries.forEach { d ->
                val on = d == current
                Column(
                    Modifier
                        .padding(horizontal = 10.dp)
                        .clickable(role = Role.Tab) { onSelect(d) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.height(3.dp).fillMaxWidth(if (on) 1f else 0f).background(colors.accent))
                    Icon(d.icon, d.label, tint = if (on) colors.accent else colors.textDim, modifier = Modifier.padding(top = 4.dp).size(22.dp))
                    Text(
                        d.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (on) colors.text else colors.textDim,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
