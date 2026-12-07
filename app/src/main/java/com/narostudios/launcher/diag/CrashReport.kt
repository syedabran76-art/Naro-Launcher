package com.narostudios.launcher.diag

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DeviceInfo(
    val manufacturer: String, val model: String, val androidRelease: String, val sdk: Int, val abis: List<String>,
    val totalRamMb: Int, val availRamMb: Int, val glEsVersion: String?, val glRenderer: String?,
)

data class CrashReportInput(
    val meta: SessionMeta?, val state: SessionState?, val statusLabel: String, val exitCode: Int?, val reason: String?,
    val cause: CauseAnalysis, val device: DeviceInfo?, val exitInfo: String?,
    val gameOutputTail: List<String>, val launcherLogTail: List<String>, val nativeLogTail: List<String>, val hsErrHead: List<String>,
    val javaException: String?, val timeMillis: Long,
)

object CrashReportBuilder {
    private fun ts(t: Long?) = t?.let { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS 'UTC'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(it)) } ?: "-"

    /** Plain-text report. Redacted as a whole so no credential can slip in from any section. */
    fun build(i: CrashReportInput): String {
        val sb = StringBuilder()
        fun h(t: String) { sb.append("\n==== ").append(t).append(" ====\n") }
        sb.append("NARO LAUNCHER CRASH REPORT\nGenerated: ").append(ts(i.timeMillis)).append('\n')
        h("Summary")
        sb.append("Result: ${i.statusLabel}\n")
        sb.append("Cause: ${i.cause.label}${if (i.cause.identified) "" else " (not identified)"}\n${i.cause.explanation}\n")
        i.cause.evidence?.let { sb.append("Evidence: $it\n") }
        i.reason?.let { sb.append("Reason reported: $it\n") }
        sb.append("Exit code: ${i.exitCode ?: "unknown"}\n")
        i.state?.let { st ->
            sb.append("Last completed stage: ${st.lastCompleted?.label ?: "none"}\n")
            sb.append("Stage at end: ${st.current?.label ?: st.failed?.stage?.label ?: "none"}\n")
            h("Launch stages")
            st.stages.forEach { v -> sb.append(String.format(Locale.US, "%-28s %-10s %s%s\n", v.stage.label, v.status?.name ?: "NOT REACHED", ts(v.startedAt).takeIf { v.startedAt != null } ?: "", v.detail?.let { "  -  $it" } ?: "")) }
        }
        i.meta?.let { m ->
            h("Launch configuration")
            sb.append("Session: ${m.id}\nStarted: ${ts(m.startedAt)}\nInstance: ${m.instanceName}\nMinecraft: ${m.baseVersion}\nVersion profile: ${m.versionId}\n")
            sb.append("Loader: ${m.loader}${m.loaderVersion?.let { " $it" } ?: ""}\nProfile type: ${m.profileType}\nJava required: ${m.javaMajor}\nLauncher: ${m.appVersion}\n")
        }
        i.device?.let { d ->
            h("Device")
            sb.append("${d.manufacturer} ${d.model}\nAndroid ${d.androidRelease} (SDK ${d.sdk})\nABIs: ${d.abis.joinToString()}\nRAM: ${d.totalRamMb} MB total, ${d.availRamMb} MB available\n")
            sb.append("OpenGL ES: ${d.glEsVersion ?: "unknown"}\nGL renderer: ${d.glRenderer ?: "unknown"}\n")
        }
        i.exitInfo?.let { h("Android process exit info"); sb.append(it).append('\n') }
        i.javaException?.let { h("Launcher/engine exception"); sb.append(it).append('\n') }
        fun section(title: String, lines: List<String>) { if (lines.isNotEmpty()) { h(title); lines.forEach { sb.append(it).append('\n') } } }
        section("JVM fatal error log (hs_err, first lines)", i.hsErrHead)
        section("Game output (last ${i.gameOutputTail.size} lines)", i.gameOutputTail)
        section("Native engine log (logcat, last ${i.nativeLogTail.size} lines)", i.nativeLogTail)
        section("Launcher log (last ${i.launcherLogTail.size} lines)", i.launcherLogTail)
        return Redactor.redact(sb.toString())
    }
}
