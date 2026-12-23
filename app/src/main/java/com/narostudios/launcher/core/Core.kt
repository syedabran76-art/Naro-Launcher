package com.narostudios.launcher.core

import java.io.File
import java.security.MessageDigest

/** Hashing helpers used for every downloaded artifact. */
object Hashing {
    fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) append(HEX[(b.toInt() shr 4) and 0xF]).append(HEX[b.toInt() and 0xF])
    }

    fun file(file: File, algorithm: String): String {
        val md = MessageDigest.getInstance(algorithm)
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    fun sha1(file: File) = file(file, "SHA-1")
    fun sha512(file: File) = file(file, "SHA-512")
    fun sha256(file: File) = file(file, "SHA-256")

    private val HEX = "0123456789abcdef".toCharArray()
}

/** Prevents path traversal when joining remote-controlled names onto a base directory. */
object SafePath {
    fun resolve(base: File, relative: String): File {
        val root = base.canonicalFile
        val target = File(root, relative).canonicalFile
        require(target.path == root.path || target.path.startsWith(root.path + File.separator)) {
            "Path escapes base directory: $relative"
        }
        return target
    }

    /** Reduces an arbitrary remote string to a safe single file-name component. */
    fun fileName(name: String): String {
        val cleaned = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001f<>:\"|?*]"), "_").trim().trimStart('.')
        require(cleaned.isNotEmpty()) { "Unsafe file name: $name" }
        return cleaned
    }
}

/** Failure categories surfaced to the UI. Never swallowed silently. */
sealed class NaroException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(message: String, cause: Throwable? = null) : NaroException(message, cause)
    class Integrity(message: String) : NaroException(message)
    class Unsupported(message: String) : NaroException(message)
    /** A capability that cannot work until an external prerequisite exists (credentials, runtime, device). */
    class Blocked(val reason: BlockReason, message: String) : NaroException(message)
}

enum class BlockReason {
    NO_MS_CLIENT_ID,
    NO_JAVA_RUNTIME,
    INCOMPATIBLE_ARCHITECTURE,
    NO_NATIVE_BACKEND,
    MISSING_GL_TRANSLATION,
    MISSING_LWJGL_ANDROID,
    NO_ACCOUNT,
    NOT_INSTALLED,
    NOT_SIGNED_IN,
}
