package com.narostudios.launcher.diag

import java.io.File

/** Size-capped append-only file with numbered backups (base.log -> base.1.log -> ...). Not thread-safe; callers serialize. */
class RollingFile(private val file: File, private val maxBytes: Long, private val keep: Int) {
    fun append(text: String) {
        file.parentFile?.mkdirs()
        if (file.length() + text.length > maxBytes) rotate()
        file.appendText(text, Charsets.UTF_8)
    }

    private fun backup(i: Int) = File(file.parentFile, file.nameWithoutExtension + ".$i." + file.extension)

    fun rotate() {
        backup(keep).delete()
        for (i in keep - 1 downTo 1) backup(i).takeIf { it.exists() }?.renameTo(backup(i + 1))
        if (file.exists()) file.renameTo(backup(1))
    }

    fun allFiles(): List<File> = (listOf(file) + (1..keep).map(::backup)).filter { it.exists() }
}

object LogRotation {
    const val MAX_SESSION_LOG_BYTES = 4L * 1024 * 1024
    const val MAX_TOTAL_SESSION_BYTES = 40L * 1024 * 1024
    const val KEEP_SESSIONS = 25

    /** Deletes oldest session directories (names sort chronologically) until both limits hold. [protect] ids are never deleted. */
    fun pruneSessions(root: File, keep: Int = KEEP_SESSIONS, maxTotalBytes: Long = MAX_TOTAL_SESSION_BYTES, protect: Set<String> = emptySet()): List<String> {
        val dirs = root.listFiles { f -> f.isDirectory }?.sortedBy { it.name }.orEmpty().toMutableList()
        val deleted = ArrayList<String>()
        fun size(d: File) = d.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        while (dirs.isNotEmpty() && (dirs.size > keep || dirs.sumOf(::size) > maxTotalBytes)) {
            val victim = dirs.firstOrNull { it.name !in protect } ?: break
            victim.deleteRecursively(); deleted += victim.name; dirs.remove(victim)
        }
        return deleted
    }
}
