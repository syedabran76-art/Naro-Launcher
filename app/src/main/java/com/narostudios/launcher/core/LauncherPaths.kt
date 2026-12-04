package com.narostudios.launcher.core

import android.content.Context
import java.io.File

/** All on-disk locations. Game data may be large so it lives in app-scoped external storage when present. */
class LauncherPaths(context: Context) {
    val gameRoot: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "game").apply { mkdirs() }
    val versionsDir = File(gameRoot, "versions").apply { mkdirs() }
    val librariesDir = File(gameRoot, "libraries").apply { mkdirs() }
    val assetsDir = File(gameRoot, "assets").apply { mkdirs() }
    val instancesDir = File(gameRoot, "instances").apply { mkdirs() }
    /** Runtimes must be loadable (dlopen), so they stay in internal storage. */
    val runtimesDir = File(context.filesDir, "runtimes").apply { mkdirs() }
    val skinsDir = File(context.filesDir, "skins").apply { mkdirs() }
    val capesDir = File(context.filesDir, "capes").apply { mkdirs() }
    val cacheDir: File = context.cacheDir

    fun versionDir(id: String) = SafePath.resolve(versionsDir, id)
    fun versionJson(id: String) = File(versionDir(id), "$id.json")
    fun versionJar(id: String) = File(versionDir(id), "$id.jar")
    fun instanceDir(id: String) = SafePath.resolve(instancesDir, id)
    fun modsDir(instanceId: String) = File(instanceDir(instanceId), "mods")
}
