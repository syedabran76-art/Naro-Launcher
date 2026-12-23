package com.narostudios.launcher.launcher.engine

import android.content.Context
import com.narostudios.engine.natives.NativeAuditReport
import com.narostudios.engine.natives.NativeLibraryManager
import com.narostudios.engine.storage.EnginePaths

sealed interface BackendStatus {
    data object Ready : BackendStatus
    data class Missing(val reason: String, val audit: NativeAuditReport? = null) : BackendStatus
}

/**
 * Probes NARO ENGINE's native bridge (`libnaroengine.so`), Android ARM64 OpenGL translation,
 * and Android-adapted LWJGL3 JARs without loading them into the launcher UI process.
 */
object NaroEngineBackend {
    fun audit(context: Context): NativeAuditReport {
        val paths = EnginePaths(context.filesDir, context.cacheDir)
        return NativeLibraryManager(context, paths).audit()
    }

    fun status(context: Context): BackendStatus {
        val report = audit(context)
        return when {
            !report.engineBridgePresent ->
                BackendStatus.Missing("NARO ENGINE native bridge (libnaroengine.so) is not packaged in this APK.", report)
            report.glTranslationLib == null ->
                BackendStatus.Missing("No Android ARM64 OpenGL-to-GLES translation library (e.g. libgl4es.so) is installed in runtimes/natives.", report)
            report.lwjglAndroidJars.isEmpty() ->
                BackendStatus.Missing("Android-adapted LWJGL3 JARs are not installed in runtimes/lwjgl.", report)
            else -> BackendStatus.Ready
        }
    }
}
