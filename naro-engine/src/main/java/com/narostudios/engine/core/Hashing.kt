package com.narostudios.engine.core

import java.io.File
import java.security.MessageDigest

/**
 * Cryptographic hashing helpers for artifact integrity verification.
 */
object Hashing {
    private val HEX = "0123456789abcdef".toCharArray()

    fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            append(HEX[(b.toInt() shr 4) and 0xF])
            append(HEX[b.toInt() and 0xF])
        }
    }

    fun bytes(data: ByteArray, algorithm: String): String =
        hex(MessageDigest.getInstance(algorithm).digest(data))

    private val IO_BUF = ThreadLocal.withInitial { ByteArray(64 * 1024) }

    fun file(file: File, algorithm: String): String {
        val md = MessageDigest.getInstance(algorithm)
        val buf = IO_BUF.get()!!
        file.inputStream().buffered().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    fun sha1(file: File): String = file(file, "SHA-1")
    fun sha256(file: File): String = file(file, "SHA-256")
    fun sha512(file: File): String = file(file, "SHA-512")
}
