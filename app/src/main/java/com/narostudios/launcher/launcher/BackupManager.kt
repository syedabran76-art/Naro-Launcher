package com.narostudios.launcher.launcher

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupResult(val files: Int, val skippedExisting: Int, val rejected: Int)

/** Zip backup/restore of selected instance folders. Restore is path-safe and never overwrites existing files. */
object BackupManager {
    const val WORLDS = "saves"
    val SETTINGS = listOf("options.txt", "config", "resourcepacks", "shaderpacks")
    private const val MAX_ENTRIES = 300_000
    private const val MAX_BYTES = 12L * 1024 * 1024 * 1024

    /** Writes [roots] (paths relative to [base]) into a zip. Missing roots are skipped. Returns the number of files written. */
    fun backup(base: File, roots: List<String>, out: OutputStream): Int {
        var n = 0
        ZipOutputStream(out.buffered()).use { zip ->
            for (r in roots) {
                val f = File(base, r)
                if (!f.exists()) continue
                f.walkTopDown().filter { it.isFile }.forEach { file ->
                    val rel = file.relativeTo(base).path.replace(File.separatorChar, '/')
                    zip.putNextEntry(ZipEntry(rel)); file.inputStream().use { it.copyTo(zip) }; zip.closeEntry(); n++
                }
            }
        }
        return n
    }

    /**
     * Restores entries whose top-level folder/file is in [allowedRoots]. Entries escaping [base], outside the allowed
     * roots, or colliding with an existing file are not written (counted instead). Bounded against zip bombs.
     */
    fun restore(base: File, allowedRoots: List<String>, input: InputStream): BackupResult {
        val root = base.canonicalFile
        var files = 0; var skipped = 0; var rejected = 0; var total = 0L; var entries = 0
        ZipInputStream(input.buffered()).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (++entries > MAX_ENTRIES) throw IllegalStateException("Backup has too many entries")
                val name = e.name.replace('\\', '/')
                val top = name.substringBefore('/')
                val target = File(root, name).canonicalFile
                val safe = !name.startsWith("/") && (target.path == root.path || target.path.startsWith(root.path + File.separator)) && top in allowedRoots
                when {
                    e.isDirectory -> if (safe) target.mkdirs() else rejected++
                    !safe -> rejected++
                    target.exists() -> skipped++
                    else -> {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) { val r = zip.read(buf); if (r < 0) break; total += r; if (total > MAX_BYTES) throw IllegalStateException("Backup is larger than the allowed size"); o.write(buf, 0, r) }
                        }
                        files++
                    }
                }
                e = zip.nextEntry
            }
        }
        return BackupResult(files, skipped, rejected)
    }
}
