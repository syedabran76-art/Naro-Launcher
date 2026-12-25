package com.narostudios.launcher.launcher.engine

import android.content.Context
import com.narostudios.engine.natives.NativeAuditReport
import com.narostudios.engine.natives.NativeLibraryManager
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.engine.storage.EnginePaths

sealed interface BackendStatus {
    data object Ready : BackendStatus
    data class Missing(val reason: String, val audit: NativeAuditReport? = null) : BackendStatus
}

/**
 * Probes the Pojav/Amethyst native bridge (`libpojavexec.so`, `libexithook.so`), selected Android ARM64 OpenGL renderer,
 * and Android-adapted LWJGL3 (both Java JARs and ARM64 native `.so` libraries).
 */
object NaroEngineBackend {
    fun audit(context: Context, preferredRenderer: RendererBackend? = null): NativeAuditReport {
        val paths = EnginePaths(context.filesDir, context.cacheDir)
        return NativeLibraryManager(context, paths).audit(preferredRenderer)
    }

    fun status(context: Context, preferredRenderer: RendererBackend? = null): BackendStatus =
        statusForId(context, preferredRenderer?.id ?: RendererBackend.DEFAULT.id)

    fun statusForId(context: Context, rendererId: String): BackendStatus {
        val paths = EnginePaths(context.filesDir, context.cacheDir)
        val natives = NativeLibraryManager(context, paths)
        val report = natives.audit(RendererBackend.fromId(rendererId))
        if (!report.engineBridgePresent) {
            val missing = report.missingBridgeLibs.joinToString().ifBlank { "libpojavexec.so" }
            return BackendStatus.Missing("Required Pojav/Amethyst native bridge libraries missing or invalid ABI: $missing.", report)
        }
        val rendererResolved = runCatching {
            com.narostudios.engine.rendering.RendererManager(paths).resolveForLaunch(rendererId, context, natives.appNativeDir())
        }
        if (rendererResolved.isFailure) {
            val msg = rendererResolved.exceptionOrNull()?.message
                ?: "Selected renderer ($rendererId) is not installed. Download or import a renderer in Settings > Graphics & LWJGL."
            return BackendStatus.Missing(msg, report)
        }
        if (!report.hasLwjglComplete) {
            val parts = buildList {
                if (report.missingLwjglJars.isNotEmpty()) add("missing JARs: ${report.missingLwjglJars.joinToString()}")
                if (report.missingLwjglNatives.isNotEmpty()) add("missing ARM64 .so libs: ${report.missingLwjglNatives.joinToString()}")
            }
            return BackendStatus.Missing("Android LWJGL 3.3.3 is incomplete (${parts.joinToString("; ")}). Download or import it in Settings > Graphics & LWJGL.", report)
        }
        return BackendStatus.Ready
    }
}
