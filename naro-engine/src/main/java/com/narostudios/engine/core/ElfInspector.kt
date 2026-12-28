package com.narostudios.engine.core

import java.io.File
import java.io.FileInputStream
import java.util.Collections

/**
 * Verifies ELF binary headers on disk so desktop x86/x86_64 or 32-bit libraries
 * are rejected before attempting to load or execute them on Android ARM64.
 */
object ElfInspector {
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LSB = 1
    private const val EM_AARCH64 = 183
    private const val EM_X86_64 = 62
    private const val EM_386 = 3
    private const val EM_ARM = 40
    private const val MAX_CACHE_ENTRIES = 512

    private data class CacheKey(val path: String, val length: Long, val mtime: Long)
    private val cache: MutableMap<CacheKey, ElfInfo> = Collections.synchronizedMap(
        object : LinkedHashMap<CacheKey, ElfInfo>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, ElfInfo>): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )
    private val NOT_ELF = ElfInfo(isElf = false, is64Bit = false, machine = -1, archName = "not-elf")

    data class ElfInfo(
        val isElf: Boolean,
        val is64Bit: Boolean,
        val machine: Int,
        val archName: String,
    ) {
        val isAndroidArm64: Boolean get() = isElf && is64Bit && machine == EM_AARCH64
    }

    fun inspect(file: File): ElfInfo {
        if (!file.isFile) return NOT_ELF
        val len = file.length()
        if (len < 20) return NOT_ELF
        val key = CacheKey(file.absolutePath, len, file.lastModified())
        cache[key]?.let { return it }

        val hdr = ByteArray(20)
        FileInputStream(file).use { fis ->
            var off = 0
            while (off < 20) {
                val n = fis.read(hdr, off, 20 - off)
                if (n <= 0) return NOT_ELF
                off += n
            }
        }
        if (hdr[0] != 0x7F.toByte() || hdr[1] != 'E'.code.toByte() || hdr[2] != 'L'.code.toByte() || hdr[3] != 'F'.code.toByte()) {
            return NOT_ELF
        }
        val elfClass = hdr[4].toInt() and 0xFF
        val dataEnc = hdr[5].toInt() and 0xFF
        val machine = if (dataEnc == ELF_DATA_LSB) {
            (hdr[18].toInt() and 0xFF) or ((hdr[19].toInt() and 0xFF) shl 8)
        } else {
            ((hdr[18].toInt() and 0xFF) shl 8) or (hdr[19].toInt() and 0xFF)
        }
        val arch = when (machine) {
            EM_AARCH64 -> "arm64-v8a"
            EM_ARM -> "armeabi-v7a"
            EM_X86_64 -> "x86_64"
            EM_386 -> "x86"
            else -> "machine-$machine"
        }
        return ElfInfo(isElf = true, is64Bit = elfClass == ELF_CLASS_64, machine = machine, archName = arch).also {
            cache[key] = it
        }
    }
}
