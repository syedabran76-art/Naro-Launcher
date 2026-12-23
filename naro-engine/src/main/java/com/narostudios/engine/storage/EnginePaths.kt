package com.narostudios.engine.storage

import com.narostudios.engine.core.SafePath
import java.io.File

/**
 * Canonical directory layout owned by NARO ENGINE.
 * All relative paths are validated with [SafePath] to prevent directory traversal.
 */
class EnginePaths(val rootDir: File, val cacheDir: File) {
    val gameRoot: File get() = File(rootDir, "minecraft")
    val versionsDir: File get() = File(gameRoot, "versions")
    val librariesDir: File get() = File(gameRoot, "libraries")
    val assetsDir: File get() = File(gameRoot, "assets")
    val instancesDir: File get() = File(rootDir, "instances")
    val runtimesDir: File get() = File(rootDir, "runtimes")
    val javaRuntimesDir: File get() = File(runtimesDir, "java")
    val lwjglDir: File get() = File(runtimesDir, "lwjgl")
    val nativesDir: File get() = File(runtimesDir, "natives")
    val accountsDir: File get() = File(rootDir, "accounts")
    val skinsDir: File get() = File(rootDir, "skins")
    val capesDir: File get() = File(rootDir, "capes")
    val logsDir: File get() = File(rootDir, "logs")
    val controlsDir: File get() = File(rootDir, "controls")
    val downloadCacheDir: File get() = File(cacheDir, "downloads")

    fun versionDir(versionId: String): File = SafePath.resolve(versionsDir, SafePath.fileName(versionId))
    fun versionJson(versionId: String): File = File(versionDir(versionId), "${SafePath.fileName(versionId)}.json")
    fun versionJar(versionId: String): File = File(versionDir(versionId), "${SafePath.fileName(versionId)}.jar")
    fun instanceDir(instanceId: String): File = SafePath.resolve(instancesDir, SafePath.fileName(instanceId))
    fun javaHome(major: Int): File = SafePath.resolve(javaRuntimesDir, "jre$major")
    fun controlProfileFile(profileName: String): File = SafePath.resolve(controlsDir, "${SafePath.fileName(profileName)}.json")

    fun ensureBaseDirs() {
        listOf(
            gameRoot, versionsDir, librariesDir, assetsDir, instancesDir,
            runtimesDir, javaRuntimesDir, lwjglDir, nativesDir,
            accountsDir, skinsDir, capesDir, logsDir, controlsDir, downloadCacheDir,
        ).forEach { it.mkdirs() }
    }
}
