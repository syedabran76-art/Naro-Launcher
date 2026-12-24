package com.narostudios.launcher.diag

import kotlinx.serialization.Serializable

/** Real launch stages. Each is advanced only by an actual backend event (see LaunchController / GameActivity / StageDetector). */
enum class Stage(val label: String, val timeoutSec: Int) {
    PREPARING_LAUNCH("Preparing launch", 30),
    PREPARE_DIR("Preparing game directory", 30),
    CHECK_JAVA("Checking Java runtime", 240),      // may include unpacking a bundled runtime
    CHECK_FILES("Checking Minecraft files", 180),
    RESOLVE_LIBS("Resolving libraries", 60),
    PREPARE_NATIVES("Preparing native libraries", 60),
    INIT_NARO_ENGINE("Initializing NARO ENGINE", 30),
    START_JVM("Starting JVM", 90),
    INIT_MINECRAFT("Initializing Minecraft", 180),
    INIT_GRAPHICS("Initializing graphics", 180),
    INIT_GLFW("Initializing GLFW", 90),
    INIT_RENDERER("Initializing renderer", 90),
    LOADING_MAIN_MENU("Loading main menu", 180),
    GAME_STARTED("Game started", 300),
    WORLD_LOADED("World loaded", 300),
}

enum class StageStatus { STARTED, COMPLETED, FAILED }

data class StageEvent(val timeMillis: Long, val stage: Stage, val status: StageStatus, val detail: String? = null) {
    /** `epochMillis|STAGE|STATUS|detail` (detail single-line, '|' escaped). Appended by either process. */
    fun encode(): String = "$timeMillis|${stage.name}|${status.name}|" + (detail ?: "").replace("\\", "\\\\").replace("|", "\\p").replace("\n", "\\n")

    companion object {
        fun decode(line: String): StageEvent? {
            val p = line.split('|', limit = 4)
            if (p.size < 3) return null
            val t = p[0].toLongOrNull() ?: return null
            val stage = Stage.entries.firstOrNull { it.name == p[1] } ?: return null
            val status = StageStatus.entries.firstOrNull { it.name == p[2] } ?: return null
            val d = p.getOrNull(3)?.replace("\\n", "\n")?.replace("\\p", "|")?.replace("\\\\", "\\")?.ifEmpty { null }
            return StageEvent(t, stage, status, d)
        }
    }
}

/** Per-stage view; `status == null` means the stage has not been reached. */
data class StageView(val stage: Stage, val status: StageStatus?, val startedAt: Long?, val endedAt: Long?, val detail: String?, val implied: Boolean = false)

data class SessionState(val stages: List<StageView>, val current: Stage?, val lastCompleted: Stage?, val failed: StageView?) {
    val started get() = stages.any { it.status != null }
    val launched get() = stages.any { (it.stage == Stage.GAME_STARTED || it.stage == Stage.WORLD_LOADED) && it.status == StageStatus.COMPLETED }
}

object SessionTracker {
    /** Folds the event log into a state. Starting/completing stage N implicitly completes still-open earlier stages (marked implied). */
    fun derive(events: List<StageEvent>): SessionState {
        val st = Stage.entries.associateWith { StageView(it, null, null, null, null) }.toMutableMap()
        var lastCompleted: Stage? = null
        for (e in events.sortedBy { it.timeMillis }) {
            for (earlier in Stage.entries.filter { it.ordinal < e.stage.ordinal }) {
                val v = st.getValue(earlier)
                if (v.status == StageStatus.STARTED) { st[earlier] = v.copy(status = StageStatus.COMPLETED, endedAt = e.timeMillis, implied = true); lastCompleted = earlier }
            }
            val v = st.getValue(e.stage)
            st[e.stage] = when (e.status) {
                StageStatus.STARTED -> v.copy(status = StageStatus.STARTED, startedAt = v.startedAt ?: e.timeMillis, detail = e.detail ?: v.detail)
                StageStatus.COMPLETED -> v.copy(status = StageStatus.COMPLETED, startedAt = v.startedAt ?: e.timeMillis, endedAt = e.timeMillis, detail = e.detail ?: v.detail, implied = false)
                StageStatus.FAILED -> v.copy(status = StageStatus.FAILED, startedAt = v.startedAt ?: e.timeMillis, endedAt = e.timeMillis, detail = e.detail ?: v.detail)
            }
            if (e.status == StageStatus.COMPLETED) lastCompleted = e.stage
        }
        val list = Stage.entries.map { st.getValue(it) }
        return SessionState(list, list.lastOrNull { it.status == StageStatus.STARTED }?.stage, lastCompleted, list.firstOrNull { it.status == StageStatus.FAILED })
    }

    /** The stage that has made no progress for longer than its timeout, or null. Never reports stages that finished or failed. */
    fun stalled(state: SessionState, nowMillis: Long): Stage? {
        if (state.failed != null) return null
        val cur = state.stages.firstOrNull { it.stage == state.current } ?: return null
        val started = cur.startedAt ?: return null
        return if (nowMillis - started > cur.stage.timeoutSec * 1000L) cur.stage else null
    }
}

enum class SessionStatus { RUNNING, SUCCESS, FAILED, CRASHED, UNKNOWN }

@Serializable
data class SessionMeta(
    val id: String, val startedAt: Long,
    val instanceId: String, val instanceName: String,
    val versionId: String, val baseVersion: String, val loader: String, val loaderVersion: String?,
    val profileType: String, val profileName: String,
    val javaMajor: Int, val appVersion: String,
    val gamePid: Int = 0,
)

@Serializable
data class SessionResult(
    val endedAt: Long, val status: String, val exitCode: Int?, val reason: String?,
    val lastStage: String?, val causeLabel: String?, val causeIdentified: Boolean = false,
)
