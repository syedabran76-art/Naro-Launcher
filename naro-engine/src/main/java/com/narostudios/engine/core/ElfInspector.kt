package com.narostudios.engine.core

import java.io.File
import java.io.RandomAccessFile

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

    data class ElfInfo(
        val isElf: Boolean,
        val is64Bit: Boolean,
        val machine: Int,
        val archName: String,
    ) {
        val isAndroidArm64: Boolean get() = isElf && is64Bit && machine == EM_AARCH64
    }

    fun inspect(file: File): ElfInfo {
        if (!file.isFile || file.length() < 20) {
            return ElfInfo(isElf = false, is64Bit = false, machine = -1, archName = "not-elf")
        }
        val hdr = ByteArray(20)
        RandomAccessFile(file, "r").use { raf ->
            raf.readFully(hdr)
        }
        if (hdr[0] != 0x7F.toByte() || hdr[1] != 'E'.code.toByte() || hdr[2] != 'L'.code.toByte() || hdr[3] != 'F'.code.toByte()) {
            return ElfInfo(isElf = false, is64Bit = false, machine = -1, archName = "not-elf")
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
        return ElfInfo(isElf = true, is64Bit = elfClass == ELF_CLASS_64, machine = machine, archName = arch)
    }
}
