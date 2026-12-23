package com.narostudios.launcher.launcher.runtime

import com.narostudios.engine.core.EngineProgress
import com.narostudios.engine.runtime.JavaRuntimeCatalog
import com.narostudios.engine.runtime.JavaRuntimeDistribution
import com.narostudios.engine.runtime.JavaRuntimeManager as EngineJavaManager
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.NaroException
import java.io.File
import java.io.InputStream

sealed interface RuntimeStatus {
    data class Installed(
        val major: Int,
        val dir: File,
        val detectedVersion: String? = null,
        val source: String? = null,
        val sizeBytes: Long = 0L,
    ) : RuntimeStatus

    data class IncompatibleArch(val major: Int, val arch: String) : RuntimeStatus
    data class Corrupted(val major: Int, val reason: String) : RuntimeStatus
    data class Unavailable(val requiredMajor: Int) : RuntimeStatus
}

/**
 * Delegates Java 8/17/21 ARM64 runtime detection, automatic download, SHA-256 verification,
 * manual `.tar.xz`/`.zip` import, per-instance selection, and removal to NARO ENGINE.
 */
class JavaRuntimeManager(private val engine: EngineJavaManager) {
    val installed: List<Int> get() = engine.installedMajors()
    val supportedMajors: List<Int> get() = JavaRuntimeCatalog.supportedMajors

    fun distributionFor(major: Int): JavaRuntimeDistribution? = JavaRuntimeCatalog.forMajor(major)

    /** Checks one exact runtime slot (never substitutes a higher major). */
    fun exactStatus(major: Int): RuntimeStatus = mapStatus(major, engine.inspectExact(major))

    /** Checks the best runtime satisfying [requiredMajor] (honoring [preferredMajor] override when set). */
    fun status(requiredMajor: Int, preferredMajor: Int? = null): RuntimeStatus =
        mapStatus(requiredMajor, engine.inspect(requiredMajor, preferredMajor))

    private fun mapStatus(major: Int, s: JavaRuntimeStatus): RuntimeStatus = when (s) {
        is JavaRuntimeStatus.Ready -> RuntimeStatus.Installed(s.major, s.home, s.detectedVersion, s.source, s.sizeBytes)
        is JavaRuntimeStatus.IncompatibleArch -> RuntimeStatus.IncompatibleArch(s.major, s.detectedArch)
        is JavaRuntimeStatus.Corrupted -> RuntimeStatus.Corrupted(s.major, s.reason)
        is JavaRuntimeStatus.Missing -> RuntimeStatus.Unavailable(major)
    }

    fun requireInstalled(requiredMajor: Int, preferredMajor: Int? = null): File =
        when (val s = status(requiredMajor, preferredMajor)) {
            is RuntimeStatus.Installed -> s.dir
            is RuntimeStatus.IncompatibleArch -> throw NaroException.Blocked(
                BlockReason.INCOMPATIBLE_ARCHITECTURE,
                "Java ${s.major} is ${s.arch}; Android ARM64 (arm64-v8a) is required.",
            )
            is RuntimeStatus.Corrupted -> throw NaroException.Blocked(
                BlockReason.NO_JAVA_RUNTIME,
                "Java ${s.major} runtime is corrupted (${s.reason}). Reinstall or repair it in Tune > Java runtimes.",
            )
            is RuntimeStatus.Unavailable -> {
                val prefHint = if (preferredMajor != null && preferredMajor > 0) {
                    " Selected override Java $preferredMajor is missing or older than required Java $requiredMajor."
                } else ""
                throw NaroException.Blocked(
                    BlockReason.NO_JAVA_RUNTIME,
                    "Minecraft requires Java $requiredMajor (installed ARM64 runtimes: ${
                        if (installed.isEmpty()) "none" else installed.joinToString()
                    }).$prefHint Download or import an Android ARM64 JRE in Tune > Java runtimes.",
                )
            }
        }

    suspend fun downloadAndInstall(major: Int, onProgress: suspend (EngineProgress) -> Unit = {}): File =
        engine.downloadAndInstall(major, onProgress).home

    suspend fun installFromArchive(major: Int, input: InputStream, isZip: Boolean? = null, onProgress: (String) -> Unit = {}): File =
        engine.installFromArchive(major, input, isZip, onProgress = onProgress).home

    fun remove(major: Int): Boolean = engine.remove(major)
}
