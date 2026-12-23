package com.narostudios.engine.natives

import android.content.Context
import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.storage.EnginePaths
import java.io.File
import java.util.zip.ZipInputStream

data class NativeAuditReport(
    val engineBridgePresent: Boolean,
    val glTranslationLib: File?,
    val openAlLib: File?,
    val lwjglAndroidJars: List<File>,
    val rejectedNonArm64: List<String>,
) {
    val canStartEngineBridge: Boolean get() = engineBridgePresent
    val canLaunchMinecraftGraphics: Boolean
        get() = engineBridgePresent && glTranslationLib != null && lwjglAndroidJars.isNotEmpty()
}

/**
 * Resolves, verifies, and safely extracts Android ARM64 native libraries for NARO ENGINE.
 * Never assumes desktop Linux `.so` files are compatible with Android.
 */
class NativeLibraryManager(
    private val context: Context,
    private val paths: EnginePaths,
) {
    fun appNativeDir(): File = File(context.applicationInfo.nativeLibraryDir)

    fun audit(): NativeAuditReport {
        val appDir = appNativeDir()
        val userNatives = paths.nativesDir
        val searchDirs = listOf(appDir, userNatives)

        fun findArm64(vararg names: String): File? {
            for (dir in searchDirs) {
                if (!dir.isDirectory) continue
                for (name in names) {
                    val f = File(dir, name)
                    if (f.isFile && ElfInspector.inspect(f).isAndroidArm64) return f
                }
            }
            return null
        }

        val bridge = findArm64("libnaroengine.so")
        val glLib = findArm64("libgl4es.so", "libgl4es_114.so", "libmobileglues.so", "libGL.so", "libGLESv2_angle.so")
        val openAl = findArm64("libopenal.so")

        val lwjglJars = paths.lwjglDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".jar") }
            .sortedBy { it.name }
            .toList()

        val rejected = mutableListOf<String>()
        userNatives.listFiles()?.filter { it.isFile && it.name.endsWith(".so") }?.forEach { f ->
            val info = ElfInspector.inspect(f)
            if (!info.isAndroidArm64) {
                rejected += "${f.name} (${info.archName})"
            }
        }

        return NativeAuditReport(
            engineBridgePresent = bridge != null,
            glTranslationLib = glLib,
            openAlLib = openAl,
            lwjglAndroidJars = lwjglJars,
            rejectedNonArm64 = rejected,
        )
    }

    /**
     * Extracts only valid Android ARM64 `.so` libraries from a JAR/ZIP into `paths.nativesDir`.
     * Desktop x86_64/x86/armeabi-v7a binaries are skipped and reported.
     */
    fun extractArm64NativesFromArchive(archive: File): Pair<List<File>, List<String>> {
        val extracted = mutableListOf<File>()
        val skipped = mutableListOf<String>()
        paths.nativesDir.mkdirs()

        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".so")) {
                    val name = SafePath.fileName(entry.name)
                    val temp = File(paths.nativesDir, "$name.tmp")
                    temp.outputStream().buffered().use { zip.copyTo(it) }
                    val info = ElfInspector.inspect(temp)
                    if (info.isAndroidArm64) {
                        val dest = File(paths.nativesDir, name)
                        if (dest.exists()) dest.delete()
                        temp.renameTo(dest)
                        extracted += dest
                    } else {
                        temp.delete()
                        skipped += "$name (${info.archName})"
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return extracted to skipped
    }
}
