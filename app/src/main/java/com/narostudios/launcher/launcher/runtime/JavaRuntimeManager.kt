package com.narostudios.launcher.launcher.runtime

import com.narostudios.engine.runtime.JavaRuntimeManager as EngineJavaManager
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.NaroException
import java.io.File
import java.io.InputStream

sealed interface RuntimeStatus {
    data class Installed(val major: Int, val dir: File) : RuntimeStatus
    data class IncompatibleArch(val major: Int, val arch: String) : RuntimeStatus
    data class Unavailable(val requiredMajor: Int) : RuntimeStatus
}

/**
 * Delegates Java runtime detection, ELF64 ARM64 verification, and archive installation
 * to NARO ENGINE's [EngineJavaManager].
 */
class JavaRuntimeManager(private val engine: EngineJavaManager) {
    val installed: List<Int> get() = engine.installedMajors()

    fun status(requiredMajor: Int): RuntimeStatus = when (val s = engine.inspect(requiredMajor)) {
        is JavaRuntimeStatus.Ready -> RuntimeStatus.Installed(s.major, s.home)
        is JavaRuntimeStatus.IncompatibleArch -> RuntimeStatus.IncompatibleArch(s.major, s.detectedArch)
        is JavaRuntimeStatus.Missing -> RuntimeStatus.Unavailable(requiredMajor)
    }

    fun requireInstalled(requiredMajor: Int): File = when (val s = status(requiredMajor)) {
        is RuntimeStatus.Installed -> s.dir
        is RuntimeStatus.IncompatibleArch -> throw NaroException.Blocked(
            BlockReason.INCOMPATIBLE_ARCHITECTURE,
            "Java ${s.major} is ${s.arch}; Android ARM64 (arm64-v8a) is required.",
        )
        is RuntimeStatus.Unavailable -> throw NaroException.Blocked(
            BlockReason.NO_JAVA_RUNTIME,
            "Minecraft requires Java $requiredMajor (installed ARM64 runtimes: ${
                if (installed.isEmpty()) "none" else installed.joinToString()
            }). Import an Android ARM64 JRE in Tune > Java runtimes.",
        )
    }

    suspend fun installFromArchive(major: Int, input: InputStream, isZip: Boolean, onProgress: (String) -> Unit = {}): File =
        engine.installFromArchive(major, input, isZip, onProgress).home
}
