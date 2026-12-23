package com.narostudios.engine.core

import java.io.File

/**
 * Prevents path traversal when resolving remote-supplied paths or archive entries.
 */
object SafePath {
    fun resolve(base: File, relative: String): File {
        val root = base.canonicalFile
        val target = File(root, relative).canonicalFile
        require(target.path == root.path || target.path.startsWith(root.path + File.separator)) {
            "Path escapes base directory: $relative"
        }
        return target
    }

    fun fileName(name: String): String {
        val cleaned = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001f<>:\"|?*]"), "_")
            .trim()
            .trimStart('.')
        require(cleaned.isNotEmpty()) { "Unsafe file name: $name" }
        return cleaned
    }
}
