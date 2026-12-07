package com.narostudios.launcher.diag

import com.narostudios.launcher.launcher.versions.NaroJson
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SessionSummary(val id: String, val meta: SessionMeta?, val result: SessionResult?, val state: SessionState) {
    val status: SessionStatus get() = result?.status?.let { s -> SessionStatus.entries.firstOrNull { it.name == s } } ?: SessionStatus.RUNNING
}

/** One directory per launch attempt: meta.json, stages.log, session.log, game-output.log, result.json, crash-report.txt. */
class SessionStore(val root: File) {
    init { root.mkdirs() }

    fun dir(id: String) = File(root, id)
    fun sessionLog(id: String) = File(dir(id), "session.log")
    fun gameOutput(id: String) = File(dir(id), "game-output.log")
    fun crashReport(id: String) = File(dir(id), "crash-report.txt")

    fun create(meta: (id: String) -> SessionMeta): SessionMeta {
        val id = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
        dir(id).mkdirs()
        val m = meta(id)
        File(dir(id), "meta.json").writeText(NaroJson.encodeToString(SessionMeta.serializer(), m))
        LogRotation.pruneSessions(root, protect = setOf(id))
        return m
    }

    fun updateMeta(m: SessionMeta) { File(dir(m.id), "meta.json").writeText(NaroJson.encodeToString(SessionMeta.serializer(), m)) }

    fun meta(id: String): SessionMeta? = try { NaroJson.decodeFromString(SessionMeta.serializer(), File(dir(id), "meta.json").readText()) } catch (_: Exception) { null }

    fun result(id: String): SessionResult? = try { NaroJson.decodeFromString(SessionResult.serializer(), File(dir(id), "result.json").readText()) } catch (_: Exception) { null }

    /** First writer wins: a clean exit report is never overwritten by a later "crashed" guess. */
    @Synchronized
    fun writeResult(id: String, r: SessionResult): Boolean {
        val f = File(dir(id), "result.json")
        if (f.exists()) return false
        f.writeText(NaroJson.encodeToString(SessionResult.serializer(), r)); return true
    }

    /** Appends one stage event (both processes may call this) and mirrors it to the log. */
    fun appendStage(id: String, stage: Stage, status: StageStatus, detail: String? = null) {
        val e = StageEvent(System.currentTimeMillis(), stage, status, detail?.let { Redactor.redact(it) })
        FileOutputStream(File(dir(id), "stages.log"), true).use { it.write((e.encode() + "\n").toByteArray()) }
        val sev = if (status == StageStatus.FAILED) Severity.ERROR else Severity.INFO
        NaroLog.log(sev, "Stage", "${stage.label}: ${status.name}${detail?.let { " - $it" } ?: ""}")
    }

    fun events(id: String): List<StageEvent> = try {
        File(dir(id), "stages.log").readLines().mapNotNull { StageEvent.decode(it) }
    } catch (_: Exception) { emptyList() }

    fun state(id: String) = SessionTracker.derive(events(id))

    fun list(): List<SessionSummary> = root.listFiles { f -> f.isDirectory }?.sortedByDescending { it.name }.orEmpty()
        .map { SessionSummary(it.name, meta(it.name), result(it.name), state(it.name)) }

    fun clearAll(protect: Set<String> = emptySet()) {
        root.listFiles { f -> f.isDirectory && f.name !in protect }?.forEach { it.deleteRecursively() }
    }
}
