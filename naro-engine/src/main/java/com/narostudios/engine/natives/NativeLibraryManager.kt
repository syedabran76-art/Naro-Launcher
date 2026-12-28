package com.narostudios.engine.natives

import android.content.Context
import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.engine.storage.EnginePaths
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

data class NativeAuditReport(
    val engineBridgePresent: Boolean,
    val glTranslationLib: File?,
    val openAlLib: File?,
    val lwjglAndroidJars: List<File>,
    val lwjglNativeLibs: List<File> = emptyList(),
    val rejectedNonArm64: List<String> = emptyList(),
    val selectedRenderer: RendererBackend? = null,
    val missingLwjglJars: List<String> = emptyList(),
    val missingLwjglNatives: List<String> = emptyList(),
    val missingBridgeLibs: List<String> = emptyList(),
) {
    val canStartEngineBridge: Boolean get() = engineBridgePresent
    val hasLwjglCoreNative: Boolean get() = lwjglNativeLibs.any { it.name == "liblwjgl.so" }
    val hasLwjglComplete: Boolean
        get() = lwjglAndroidJars.isNotEmpty() && missingLwjglJars.isEmpty() && missingLwjglNatives.isEmpty()
    val canLaunchMinecraftGraphics: Boolean
        get() = engineBridgePresent && glTranslationLib != null && hasLwjglComplete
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

    fun audit(preferredRenderer: RendererBackend? = null): NativeAuditReport =
        auditDirs(
            searchDirs = listOf(appNativeDir(), paths.nativesDir),
            userNatives = paths.nativesDir,
            lwjglDir = paths.lwjglDir,
            preferredRenderer = preferredRenderer,
        )

    /**
     * Imports an Android ARM64 LWJGL3 bundle (`.zip`) or OpenAL `.so`/`.zip`:
     * - `.jar` entries -> `paths.lwjglDir`
     * - ELF64 AArch64 `.so` entries -> `paths.nativesDir`
     * Rejects path traversal, excessive entries/sizes, and non-ARM64 binaries.
     */
    fun importLwjglBundle(input: InputStream): LwjglImportResult {
        paths.lwjglDir.mkdirs()
        paths.nativesDir.mkdirs()
        val jars = mutableListOf<String>()
        val natives = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        var entries = 0
        var totalBytes = 0L

        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries++
                require(entries <= MAX_ENTRIES) { "LWJGL bundle has too many entries (>$MAX_ENTRIES)." }
                val normalized = entry.name.replace('\\', '/').removePrefix("./")
                if (!entry.isDirectory && normalized.isNotEmpty()) {
                    val lower = normalized.lowercase()
                    when {
                        lower.endsWith(".jar") -> {
                            val name = SafePath.fileName(normalized)
                            val dest = SafePath.resolve(paths.lwjglDir, name)
                            val tmp = File(paths.lwjglDir, ".$name.tmp")
                            try {
                                tmp.outputStream().buffered().use { out ->
                                    totalBytes += copyBounded(zip, out, MAX_BYTES - totalBytes)
                                }
                                if (dest.exists()) dest.delete()
                                if (!tmp.renameTo(dest)) {
                                    tmp.copyTo(dest, overwrite = true)
                                    tmp.delete()
                                }
                                jars += name
                            } finally {
                                if (tmp.exists()) tmp.delete()
                            }
                        }
                        lower.endsWith(".so") -> {
                            val isWrongAbiDir = lower.contains("armeabi") || lower.contains("x86_64") || lower.contains("/x86/")
                            val name = SafePath.fileName(normalized)
                            if (isWrongAbiDir) {
                                skipped += "$name (non-arm64 path)"
                            } else {
                                val tmp = File(paths.nativesDir, ".$name.tmp")
                                try {
                                    tmp.outputStream().buffered().use { out ->
                                        totalBytes += copyBounded(zip, out, MAX_BYTES - totalBytes)
                                    }
                                    val info = ElfInspector.inspect(tmp)
                                    if (info.isAndroidArm64) {
                                        val dest = SafePath.resolve(paths.nativesDir, name)
                                        if (dest.exists()) dest.delete()
                                        if (!tmp.renameTo(dest)) {
                                            tmp.copyTo(dest, overwrite = true)
                                            tmp.delete()
                                        }
                                        natives += name
                                    } else {
                                        skipped += "$name (${info.archName})"
                                    }
                                } finally {
                                    if (tmp.exists()) tmp.delete()
                                }
                            }
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return LwjglImportResult(jars = jars, arm64Natives = natives, skippedNonArm64 = skipped)
    }

    fun removeLwjglBundle(): Boolean {
        var removed = false
        if (paths.lwjglDir.isDirectory) {
            paths.lwjglDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".jar") && f.delete()) removed = true
            }
        }
        if (paths.nativesDir.isDirectory) {
            val bundleNatives = setOf("libfreetype.so", "libopenal.so", "libpojavexec.so")
            paths.nativesDir.listFiles()?.forEach { f ->
                val isBundleSo = f.name.startsWith("liblwjgl") || f.name in bundleNatives
                if (isBundleSo && f.name.endsWith(".so") && f.delete()) {
                    removed = true
                }
            }
        }
        return removed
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

    private fun copyBounded(input: InputStream, out: java.io.OutputStream, remaining: Long): Long {
        val buf = ByteArray(32 * 1024)
        var written = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            written += n
            require(written <= remaining) { "Archive exceeds maximum extracted size limit." }
            out.write(buf, 0, n)
        }
        return written
    }

    companion object {
        private const val MAX_ENTRIES = 2_000
        private const val MAX_BYTES = 256L * 1024L * 1024L
        private val ANY_GL_NAMES = listOf(
            "libmobileglues.so",
            "libgl4es.so",
            "libgl4es_114.so",
            "libGL.so",
            "libGLESv2_angle.so",
        )

        /** Pure filesystem audit (unit-testable without Android Context). */
        fun auditDirs(
            searchDirs: List<File>,
            userNatives: File,
            lwjglDir: File,
            preferredRenderer: RendererBackend? = null,
        ): NativeAuditReport {
            fun findArm64(names: List<String>): File? {
                for (dir in searchDirs) {
                    if (!dir.isDirectory) continue
                    for (name in names) {
                        val f = File(dir, name)
                        if (f.isFile && ElfInspector.inspect(f).isAndroidArm64) return f
                    }
                }
                return null
            }

            val requiredBridgeLibs = listOf(
                "libpojavexec.so",
                "libexithook.so",
                "libpojavexec_awt.so",
                "libbytehook.so",
            )
            val missingBridgeLibs = requiredBridgeLibs.filter { libName ->
                findArm64(listOf(libName)) == null
            }
            val glNames = preferredRenderer?.candidateLibNames ?: ANY_GL_NAMES
            val glLib = findArm64(glNames)
            val openAl = findArm64(listOf("libopenal.so"))

            val lwjglJars = if (lwjglDir.isDirectory) {
                lwjglDir.walkTopDown()
                    .filter { it.isFile && it.name.endsWith(".jar") }
                    .sortedBy { it.name }
                    .toList()
            } else {
                emptyList()
            }
            val lwjglJarNames = lwjglJars.map { it.name }.toSet()
            val lwjglNatives = mutableListOf<File>()
            val rejected = mutableListOf<String>()
            val seenNames = mutableSetOf<String>()
            val userNativesCanon = userNatives.absolutePath
            for (dir in searchDirs) {
                if (!dir.isDirectory) continue
                val isUserDir = dir.absolutePath == userNativesCanon
                dir.listFiles()?.forEach { f ->
                    if (!f.isFile || !f.name.endsWith(".so")) return@forEach
                    val isRequiredNative = f.name.startsWith("liblwjgl") || f.name == "libfreetype.so"
                    if (isRequiredNative && seenNames.add(f.name)) {
                        val info = ElfInspector.inspect(f)
                        if (info.isAndroidArm64) {
                            lwjglNatives += f
                        } else if (isUserDir) {
                            rejected += "${f.name} (${info.archName})"
                        }
                    } else if (isUserDir) {
                        val info = ElfInspector.inspect(f)
                        if (!info.isAndroidArm64) {
                            rejected += "${f.name} (${info.archName})"
                        }
                    }
                }
            }
            val lwjglNativeNames = lwjglNatives.map { it.name }.toSet()
            val missingLwjglJars = LwjglCatalog.requiredMc121Jars.filter { it !in lwjglJarNames }
            val missingLwjglNatives = LwjglCatalog.requiredMc121Natives.filter { it !in lwjglNativeNames }

            return NativeAuditReport(
                engineBridgePresent = missingBridgeLibs.isEmpty(),
                glTranslationLib = glLib,
                openAlLib = openAl,
                lwjglAndroidJars = lwjglJars,
                lwjglNativeLibs = lwjglNatives.sortedBy { it.name },
                rejectedNonArm64 = rejected,
                selectedRenderer = preferredRenderer,
                missingLwjglJars = missingLwjglJars,
                missingLwjglNatives = missingLwjglNatives,
                missingBridgeLibs = missingBridgeLibs,
            )
        }
    }
}

data class LwjglImportResult(
    val jars: List<String>,
    val arm64Natives: List<String>,
    val skippedNonArm64: List<String>,
)
