package com.narostudios.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.ui.customize.CustomizeScreen
import com.narostudios.launcher.ui.home.HomeScreen
import com.narostudios.launcher.ui.mods.ModsScreen
import com.narostudios.launcher.ui.settings.SettingsScreen
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.theme.NaroTheme
import com.narostudios.launcher.ui.versions.VersionsScreen

private enum class Dest(val label: String, val icon: ImageVector) {
    HOME("Play", Icons.Rounded.PlayArrow), VERSIONS("Versions", Icons.Rounded.Layers), MODS("Mods", Icons.Rounded.Extension),
    STYLE("Style", Icons.Rounded.Checkroom), SETTINGS("Tune", Icons.Rounded.Tune),
}

@Composable
fun NaroRoot(container: AppContainer) {
    NaroTheme {
        var dest by rememberSaveable { mutableStateOf(Dest.HOME) }
        Scaffold(containerColor = Naro.Ink, bottomBar = { NaroNavBar(dest) { dest = it } }) { pad ->
            Box(Modifier.fillMaxSize().padding(pad).statusBarsPadding()) {
                when (dest) {
                    Dest.HOME -> HomeScreen(container, onGoVersions = { dest = Dest.VERSIONS }, onGoProfiles = { dest = Dest.STYLE })
                    Dest.VERSIONS -> VersionsScreen(container)
                    Dest.MODS -> ModsScreen(container)
                    Dest.STYLE -> CustomizeScreen(container)
                    Dest.SETTINGS -> SettingsScreen(container)
                }
            }
        }
    }
}

@Composable
private fun NaroNavBar(current: Dest, onSelect: (Dest) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Naro.Panel).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Naro.Line))
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Dest.entries.forEach { d ->
                val on = d == current
                Column(
                    Modifier.weight(1f).fillMaxSize().clickable(role = Role.Tab) { onSelect(d) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.height(3.dp).fillMaxWidth(if (on) 0.5f else 0f).background(Naro.Ember))
                    Icon(d.icon, d.label, tint = if (on) Naro.Ember else Naro.PaperDim, modifier = Modifier.padding(top = 6.dp).size(24.dp))
                    Text(d.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = if (on) Naro.Paper else Naro.PaperDim)
                }
            }
        }
    }
}
