package com.narostudios.launcher.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import java.io.File

/**
 * All on-disk locations for NARO Launcher.
 * When All Files Access is granted, game data lives in `/storage/emulated/0/NaroLauncher`
 * so users can access it in any file manager without root and keep Minecraft files across uninstalls.
 */
class LauncherPaths(private val context: Context) {
    val legacyAppGameDir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "game")
    val sharedMainDir: File = File(Environment.getExternalStorageDirectory(), "NaroLauncher")
    val usingSharedStorage: Boolean get() = hasAllFilesAccess(context)

    val gameRoot: File get() = (if (usingSharedStorage) sharedMainDir else legacyAppGameDir).apply { mkdirs() }
    val versionsDir: File get() = File(gameRoot, "versions").apply { mkdirs() }
    val librariesDir: File get() = File(gameRoot, "libraries").apply { mkdirs() }
    val assetsDir: File get() = File(gameRoot, "assets").apply { mkdirs() }
    val instancesDir: File get() = File(gameRoot, "instances").apply { mkdirs() }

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

    companion object {
        fun hasAllFilesAccess(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }

        /**
         * Moves existing game files from `Android/data/.../files/game` into `/storage/emulated/0/NaroLauncher`
         * once All Files Access is granted so users don't have to re-download Minecraft.
         */
        fun migrateLegacyToSharedIfNeeded(context: Context): Int {
            if (!hasAllFilesAccess(context)) return 0
            val legacy = File(context.getExternalFilesDir(null) ?: context.filesDir, "game")
            val shared = File(Environment.getExternalStorageDirectory(), "NaroLauncher")
            if (!legacy.isDirectory) return 0
            shared.mkdirs()
            var moved = 0
            val subdirs = listOf("versions", "libraries", "assets", "instances", "controls")
            for (name in subdirs) {
                val src = File(legacy, name)
                if (!src.isDirectory) continue
                val dst = File(shared, name)
                moved += mergeMoveDir(src, dst)
            }
            return moved
        }

        private fun mergeMoveDir(src: File, dst: File): Int {
            var count = 0
            dst.mkdirs()
            src.listFiles()?.forEach { child ->
                val target = File(dst, child.name)
                if (child.isDirectory) {
                    count += mergeMoveDir(child, target)
                    child.delete()
                } else {
                    if (!target.exists()) {
                        if (child.renameTo(target)) {
                            count++
                        } else {
                            child.copyTo(target, overwrite = false)
                            child.delete()
                            count++
                        }
                    }
                }
            }
            return count
        }
    }
}
