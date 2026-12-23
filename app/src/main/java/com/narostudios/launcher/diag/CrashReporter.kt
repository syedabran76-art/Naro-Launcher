package com.narostudios.launcher.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File

/** Builds and stores crash/failure reports from real evidence, and recovers sessions whose game process died silently. */
class CrashReporter(private val context: Context, private val store: SessionStore, private val gameDirOf: (instanceId: String) -> File?) {

    fun deviceInfo(): DeviceInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val gl = GlProbe.cached(context)
        return DeviceInfo(Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList(),
            (mi.totalMem / 1_048_576).toInt(), (mi.availMem / 1_048_576).toInt(),
            am.deviceConfigurationInfo.glEsVersion, gl?.renderer)
    }

    /** True if a process named `<package>:game` is currently alive. */
    fun isGameProcessAlive(): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.runningAppProcesses.orEmpty().any { it.processName == context.packageName + ":game" }
    }

    /** Describes why Android says the game process ended (API 30+). Returns null when the platform cannot tell. */
    fun exitInfo(afterMillis: Long): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val infos = am.getHistoricalProcessExitReasons(context.packageName, 0, 10)
                .filter { it.processName.endsWith(":game") && it.timestamp >= afterMillis - 5_000 }
            if (infos.isEmpty()) "No Android exit record for the game process after this session started." else
                infos.joinToString("\n") { i ->
                    "reason=${reasonName(i.reason)} status=${i.status}${if (i.reason == ApplicationExitInfo.REASON_SIGNALED) " (signal ${i.status})" else ""} " +
                        "importance=${i.importance} pss=${i.pss}KB rss=${i.rss}KB description=${i.description ?: "-"}"
                }
        } catch (t: Throwable) { "Exit info could not be read: ${t.message}" }
    }

    private fun reasonName(r: Int) = when (r) {
        ApplicationExitInfo.REASON_ANR -> "ANR"; ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"; ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"; ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"; ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"; ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"; ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        else -> "OTHER($r)"
    }

    /** Last native-engine lines from logcat belonging to [pid] (own-process logs are readable without READ_LOGS). */
    fun nativeLog(pid: Int, max: Int = 300): List<String> {
        if (pid <= 0) return emptyList()
        return try {
            val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "4000").redirectErrorStream(true).start()
            val lines = p.inputStream.bufferedReader().useLines { seq -> seq.filter { Regex("\\s$pid\\s+\\d+\\s").containsMatchIn(it) }.toList() }
            p.destroy(); lines.takeLast(max)
        } catch (t: Throwable) { listOf("(logcat could not be read: ${t.message})") }
    }

    private fun hsErrHead(meta: SessionMeta?): List<String> {
        val dir = meta?.let { gameDirOf(it.instanceId) } ?: return emptyList()
        val f = dir.listFiles { x -> x.name.startsWith("hs_err_pid") }?.filter { it.lastModified() >= (meta.startedAt - 5_000) }?.maxByOrNull { it.lastModified() } ?: return emptyList()
        return try { f.useLines { it.take(80).toList() } } catch (_: Exception) { emptyList() }
    }

    private fun tail(file: File, n: Int): List<String> = try { if (file.isFile) file.readLines().takeLast(n) else emptyList() } catch (_: Exception) { emptyList() }

    /**
     * Writes crash-report.txt and result.json (first writer wins). Returns the analysis. Safe to call from either
     * process; does blocking I/O, so call it off the main thread unless the process is about to die.
     */
    fun finalize(sessionId: String, status: SessionStatus, exitCode: Int?, reason: String?, exception: Throwable?, exitInfoText: String?): CauseAnalysis {
        val meta = store.meta(sessionId)
        val state = store.state(sessionId)
        val gameOut = tail(store.gameOutput(sessionId), 200)
        val nativeLog = nativeLog(meta?.gamePid ?: 0)
        val hs = hsErrHead(meta)
        val exText = exception?.let { LogFormat.stackTraceOf(it) }
        val failedDetail = state.failed?.detail
        val cause = CrashAnalyzer.analyze(listOfNotNull(gameOut.joinToString("\n"), hs.joinToString("\n"), nativeLog.joinToString("\n"), exitInfoText, exText, failedDetail, reason))
        val report = CrashReportBuilder.build(CrashReportInput(
            meta, state, status.name.lowercase().replaceFirstChar { it.uppercase() }, exitCode, reason, cause, deviceInfo(), exitInfoText,
            gameOut, tail(store.sessionLog(sessionId), 150), nativeLog, hs, exText, System.currentTimeMillis()))
        try { store.crashReport(sessionId).writeText(report) } catch (t: Throwable) { NaroLog.e("Crash", "Could not write crash report", t) }
        val last = state.lastCompleted?.label
        val wrote = store.writeResult(sessionId, SessionResult(System.currentTimeMillis(), status.name, exitCode, reason, last, cause.label, cause.identified))
        NaroLog.log(if (status == SessionStatus.SUCCESS) Severity.INFO else Severity.ERROR, "Crash",
            "Session $sessionId finished: ${status.name} (cause: ${cause.label}${if (cause.identified) "" else ", not identified"}; last completed stage: ${last ?: "none"}; result ${if (wrote) "recorded" else "already recorded"})")
        return cause
    }

    /** Finds sessions whose game process was started (INIT_NARO_ENGINE reached) but ended without ever reporting a result, and finalises them. */
    fun recoverDeadSessions(): Int {
        if (isGameProcessAlive()) return 0
        var n = 0
        for (s in store.list()) {
            if (s.result != null) continue
            val started = s.state.stages.first { it.stage == Stage.INIT_NARO_ENGINE }.status != null
            val old = s.meta != null && System.currentTimeMillis() - s.meta.startedAt > 20 * 60_000
            if (!started && !old) continue
            val info = exitInfo(s.meta?.startedAt ?: 0L)
            val sig = info?.contains("SIGNALED") == true || info?.contains("CRASH_NATIVE") == true
            finalize(s.id, SessionStatus.CRASHED, null,
                if (started) "The game process ended without reporting a result (${if (sig) "killed by a signal / native crash" else "cause unknown"})." else "The launch never reached the game process.",
                null, info)
            n++
        }
        return n
    }
}
