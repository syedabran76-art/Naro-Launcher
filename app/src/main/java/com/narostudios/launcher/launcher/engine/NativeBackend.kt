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
 * Probes NARO ENGINE's native bridge (`libnaroengine.so`), selected Android ARM64 OpenGL renderer,
 * and Android-adapted LWJGL3 (both Java JARs and ARM64 native `.so` libraries).
 */
object NaroEngineBackend {
    fun audit(context: Context, preferredRenderer: RendererBackend? = null): NativeAuditReport {
        val paths = EnginePaths(context.filesDir, context.cacheDir)
        return NativeLibraryManager(context, paths).audit(preferredRenderer)
    }

    fun status(context: Context, preferredRenderer: RendererBackend? = null): BackendStatus {
        val report = audit(context, preferredRenderer)
        return when {
            !report.engineBridgePresent ->
                BackendStatus.Missing("NARO ENGINE native bridge (libnaroengine.so) is not packaged in this APK.", report)
            report.glTranslationLib == null -> {
                val label = preferredRenderer?.displayName ?: "OpenGL-to-GLES renderer"
                BackendStatus.Missing(
                    "$label is not installed in runtimes/natives. Download MobileGlues or import a renderer library in Tune > Renderers (ARM64).",
                    report,
                )
            }
            report.lwjglAndroidJars.isEmpty() ->
                BackendStatus.Missing("Android-adapted LWJGL3 JARs are not installed in runtimes/lwjgl.", report)
            !report.hasLwjglCoreNative ->
                BackendStatus.Missing("Android ARM64 LWJGL3 native library (liblwjgl.so) is missing from runtimes/natives.", report)
            else -> BackendStatus.Ready
        }
    }
}
