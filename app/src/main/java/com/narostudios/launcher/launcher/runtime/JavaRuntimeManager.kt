package com.narostudios.launcher.launcher.runtime

import com.narostudios.engine.EngineRuntime
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.NaroException
import java.io.File

sealed interface RuntimeStatus {
    data class Installed(val major: Int, val dir: File) : RuntimeStatus
    /** Bundled in the APK but not unpacked to app storage yet. */
    data class NeedsUnpack(val major: Int) : RuntimeStatus
    /** No bundled runtime satisfies the requirement. Never silently substituted with an older Java. */
    data class Unavailable(val requiredMajor: Int) : RuntimeStatus
}

/**
 * Java runtimes are the arm64 builds bundled with the pinned FoldCraftLauncher engine (see docs/ENGINE.md);
 * this class selects and unpacks them. A game that needs a newer Java than is bundled is reported as unavailable.
 */
class JavaRuntimeManager(private val engine: EngineRuntime) {
    val bundled: List<Int> get() = engine.bundledJava

    fun status(requiredMajor: Int): RuntimeStatus {
        val major = engine.resolveJava(requiredMajor) ?: return RuntimeStatus.Unavailable(requiredMajor)
        return if (engine.isJavaInstalled(major) && engine.isSupportInstalled()) RuntimeStatus.Installed(major, engine.javaHome(major))
        else RuntimeStatus.NeedsUnpack(major)
    }

    suspend fun ensureInstalled(requiredMajor: Int, progress: (String) -> Unit = {}): File = when (val s = status(requiredMajor)) {
        is RuntimeStatus.Installed -> s.dir
        is RuntimeStatus.NeedsUnpack -> {
            if (!engine.isSupportInstalled()) engine.installSupport(progress)
            if (!engine.isJavaInstalled(s.major)) engine.installJava(s.major, progress)
            engine.javaHome(s.major)
        }
        is RuntimeStatus.Unavailable -> throw NaroException.Blocked(BlockReason.NO_JAVA_RUNTIME,
            "This game needs Java $requiredMajor, which is not bundled in this build (bundled: ${bundled.joinToString()}).")
    }
}
