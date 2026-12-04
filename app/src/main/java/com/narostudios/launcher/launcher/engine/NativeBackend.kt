package com.narostudios.launcher.launcher.engine

import android.content.Context
import java.io.File

sealed interface BackendStatus {
    data object Ready : BackendStatus
    data class Missing(val reason: String) : BackendStatus
}

/**
 * Reports whether the vendored FoldCraftLauncher native bridge (libpojavexec.so, built from fclengine/src/main/cpp
 * by the NDK) and the renderer library are actually packaged in this APK. Probes files only; it never loads the
 * library into the launcher process (the game process loads it).
 */
object FclBackend {
    private val required = listOf("libpojavexec.so", "libgl4es_114.so", "libopenal.so", "libbytehook.so")

    fun status(context: Context): BackendStatus {
        val dir = File(context.applicationInfo.nativeLibraryDir)
        val missing = required.filter { !File(dir, it).isFile }
        return if (missing.isEmpty()) BackendStatus.Ready
        else BackendStatus.Missing("Native engine libraries are missing from this build: ${missing.joinToString()}.")
    }
}
