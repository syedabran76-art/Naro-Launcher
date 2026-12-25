package com.narostudios.launcher.launcher.runtimes

import android.content.Context
import com.narostudios.engine.runtime.JavaRuntimeManager
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.launcher.diag.NaroLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Extracts bundled Android ARM64 Java runtimes (`jre-8`, `jre-17`, `jre-21`) from APK assets
 * on first app open so users never have to download Java runtimes separately.
 */
object BundledRuntimeExtractor {
    private val BUNDLED_MAJORS = listOf(21, 17, 8)

    suspend fun extractMissing(context: Context, runtimes: JavaRuntimeManager) = withContext(Dispatchers.IO) {
        for (major in BUNDLED_MAJORS) {
            val status = runtimes.inspectRuntime(major)
            if (status is JavaRuntimeStatus.Ready) continue

            val assetDir = "runtimes/jre-$major"
            val files = runCatching { context.assets.list(assetDir)?.toSet().orEmpty() }.getOrDefault(emptySet())
            if ("universal.tar.xz" !in files || "bin-arm64.tar.xz" !in files) continue

            runCatching {
                NaroLog.i("Runtime", "Extracting bundled Java $major ARM64 runtime from APK assets...")
                context.assets.open("$assetDir/universal.tar.xz").use { u ->
                    context.assets.open("$assetDir/bin-arm64.tar.xz").use { b ->
                        runtimes.installFromSplitTarXz(
                            major = major,
                            streams = listOf(u, b),
                            source = "bundled-apk-assets",
                        )
                    }
                }
                NaroLog.i("Runtime", "Bundled Java $major ARM64 runtime ready")
            }.onFailure { e ->
                NaroLog.w("Runtime", "Failed to extract bundled Java $major runtime: ${e.message}")
            }
        }
    }
}
