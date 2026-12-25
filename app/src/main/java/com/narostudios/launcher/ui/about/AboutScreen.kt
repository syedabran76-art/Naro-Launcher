package com.narostudios.launcher.ui.about

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.narostudios.engine.core.EngineBrand
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.BuildConfig
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.theme.Naro

@Composable
fun AboutScreen(container: AppContainer) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = Naro.Cut,
                color = Naro.Panel,
                border = BorderStroke(1.dp, Naro.Line),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tag(EngineBrand.NAME, Naro.Ember)
                        Tag("v${BuildConfig.VERSION_NAME}", Naro.Lichen)
                    }
                    Text("NARO Launcher", style = MaterialTheme.typography.headlineMedium, color = Naro.Paper)
                    Text(
                        text = "${EngineBrand.ATTRIBUTION} · ${EngineBrand.PRODUCT_LINE}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Naro.PaperDim,
                    )
                    Text(
                        text = "Landscape-first Android ARM64 launcher for Minecraft: Java Edition, powered by NARO ENGINE (Kotlin + C11/JNI) with Java 8/17/21/25 Bionic runtimes, bundled GL4ES & ANGLE, MobileGlues, Android LWJGL3, Microsoft & offline profiles, Modrinth mods, and Zalith-inspired touch/joystick controls.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Naro.PaperDim,
                    )
                }
            }
        }

        item { SectionLabel("Device & Environment") }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = Naro.Cut,
                color = Naro.Panel,
                border = BorderStroke(1.dp, Naro.Line),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoRow("Device", "${Build.MANUFACTURER} ${Build.MODEL}")
                    InfoRow("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    InfoRow("Supported ABIs", Build.SUPPORTED_ABIS.joinToString(", "))
                    InfoRow("Engine Module", "${EngineBrand.NAME} (${EngineBrand.VERSION})")
                    InfoRow("Data Root", container.naroEngine.paths.rootDir.absolutePath)
                }
            }
        }

        item { SectionLabel("Open Source & Legal") }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = Naro.Cut,
                color = Naro.Panel,
                border = BorderStroke(1.dp, Naro.Line),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "NARO Launcher (GPL-3.0) integrates the PojavLauncher / Amethyst-Android native execution engine (LGPL-3.0), Zalith Launcher 2 UI & control patterns (GPL-3.0), ByteHook (MIT), OpenJDK Bionic runtimes (GPL-2.0+CPE), LWJGL3 & GLFW (BSD-3-Clause), MobileGlues (LGPL-2.1), GL4ES (MIT), ANGLE (BSD-3-Clause), and OpenAL Soft (LGPL-2.1). See THIRD_PARTY_NOTICES.md in the repository for complete notices.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Naro.PaperDim,
                    )
                    Text(
                        text = "Not an official Minecraft product. Not approved by or associated with Mojang Studios or Microsoft Corporation.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Naro.Ember,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Naro.PaperDim)
        Text(value, style = MaterialTheme.typography.bodySmall, color = Naro.Paper)
    }
}
