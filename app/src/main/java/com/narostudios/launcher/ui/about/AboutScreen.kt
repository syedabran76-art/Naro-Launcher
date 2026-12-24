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
import com.narostudios.engine.core.NaroEngineInfo
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.BuildConfig
import com.narostudios.launcher.ui.components.SectionHeading
import com.narostudios.launcher.ui.components.StatusBadge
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
                        StatusBadge("NARO ENGINE", Naro.Ember)
                        StatusBadge("v${BuildConfig.VERSION_NAME}", Naro.Lichen)
                    }
                    Text("NARO Launcher", style = MaterialTheme.typography.headlineMedium, color = Naro.Paper)
                    Text(
                        text = "${NaroEngineInfo.BRAND} · ${NaroEngineInfo.VENDOR} · ${NaroEngineInfo.TAGLINE}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Naro.PaperDim,
                    )
                    Text(
                        text = "Independent Android ARM64 Minecraft: Java Edition launcher built on Kotlin + C11/JNI NARO ENGINE with Java 8/17/21 Bionic runtimes, modular OpenGL ES renderers (MobileGlues, GL4ES, ANGLE), LWJGL3/GLFW Android surface integration, Microsoft & offline profiles, and Modrinth.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Naro.PaperDim,
                    )
                }
            }
        }

        item { SectionHeading("Device & Environment") }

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
                    InfoRow("Engine Module", "${NaroEngineInfo.NAME} (${NaroEngineInfo.VERSION})")
                    InfoRow("Data Root", container.naroEngine.paths.rootDir.absolutePath)
                }
            }
        }

        item { SectionHeading("Third-Party Open Source") }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = Naro.Cut,
                color = Naro.Panel,
                border = BorderStroke(1.dp, Naro.Line),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "NARO Launcher & NARO ENGINE integrate open-source components including Android-compatible OpenJDK Bionic runtimes (GPLv2+CPE), LWJGL3 & GLFW (BSD-3-Clause / Zlib), MobileGlues, GL4ES (MIT), ANGLE (BSD-3-Clause), and OpenAL Soft (LGPL-2.0+). See THIRD_PARTY_NOTICES.md in the repository for complete notices.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Naro.PaperDim,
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
