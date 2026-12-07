package com.narostudios.launcher.diag

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class Severity(val tag: String) {
    DEBUG("DEBUG"), INFO("INFO "), WARNING("WARN "), ERROR("ERROR"), FATAL("FATAL");

    companion object {
        fun fromTag(t: String) = entries.firstOrNull { it.tag.trim() == t.trim() }
    }
}

data class LogEntry(
    val timeMillis: Long,
    val severity: Severity,
    val component: String,
    val message: String,
    /** Full stack trace text, or null. */
    val stack: String? = null,
)

/** One-line-per-entry text format; stack traces follow as tab-indented continuation lines. Pure and reversible. */
object LogFormat {
    private val tz = TimeZone.getTimeZone("UTC")
    private fun fmt() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = tz }

    private val HEAD = Regex("^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3})Z \\[(DEBUG|INFO |WARN |ERROR|FATAL)] ([^:]+): (.*)$")

    private fun parseTime(s: String): Long? = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US).apply { timeZone = tz }.parse(s)?.time

    fun format(e: LogEntry): String {
        val sb = StringBuilder()
        sb.append(fmt().format(Date(e.timeMillis))).append(" [").append(e.severity.tag).append("] ")
            .append(e.component.replace(':', '_').replace('\n', ' ')).append(": ")
            .append(e.message.replace("\r", "").replace("\n", "\n\t"))
        e.stack?.let { st -> st.trimEnd().lines().forEach { sb.append("\n\t").append(it) } }
        return sb.toString()
    }

    /** Parses text produced by [format]. Continuation lines are folded back into message/stack. Unparseable lines become INFO "raw". */
    fun parse(text: String): List<LogEntry> {
        val out = ArrayList<LogEntry>()
        var head: MatchResult? = null
        val msg = StringBuilder(); val stack = StringBuilder()
        fun flush() {
            val h = head ?: return
            val t = try { parseTime(h.groupValues[1]) } catch (e: Exception) { null }
            out += LogEntry(t ?: 0L, Severity.fromTag(h.groupValues[2]) ?: Severity.INFO, h.groupValues[3],
                (h.groupValues[4] + msg).trimEnd(), stack.toString().trimEnd().ifEmpty { null })
            msg.setLength(0); stack.setLength(0); head = null
        }
        for (line in text.lines()) {
            val m = HEAD.matchEntire(line)
            when {
                m != null -> { flush(); head = m }
                line.startsWith("\t") && head != null -> {
                    val body = line.substring(1)
                    // Stack frames look like "at ..." / "Caused by" / "..."; other continuation text belongs to the message.
                    if (body.startsWith("at ") || body.startsWith("Caused by") || body.startsWith("Suppressed") || body.startsWith("...") ||
                        Regex("^[\\w.$]+(Exception|Error|Throwable)\\b.*").matches(body) || stack.isNotEmpty()) stack.append(body).append('\n')
                    else msg.append('\n').append(body)
                }
                line.isBlank() -> Unit
                else -> { flush(); out += LogEntry(0L, Severity.INFO, "raw", line) }
            }
        }
        flush()
        return out
    }

    fun stackTraceOf(t: Throwable): String {
        val sw = java.io.StringWriter(); t.printStackTrace(java.io.PrintWriter(sw)); return sw.toString()
    }
}

/** Removes credentials from any text before it is logged, shown, exported or shared. */
object Redactor {
    private val rules: List<Pair<Regex, String>> = listOf(
        // First: the XBL token contains a space, so it must be consumed whole before the generic key rules run.
        Regex("XBL3\\.0 x=[^\\s]+") to "XBL3.0 [REDACTED]",
        Regex("(?i)(--accessToken|--session)\\s+\\S+") to "$1 [REDACTED]",
        Regex("(?i)(authorization\\s*[:=]\\s*)(bearer\\s+)?\\S+") to "$1[REDACTED]",
        Regex("(?i)\\bbearer\\s+[A-Za-z0-9._\\-]{8,}") to "Bearer [REDACTED]",
        Regex("(?i)\"?(access_token|refresh_token|id_token|device_code|identityToken|password|client_secret)\"?\\s*[:=]\\s*\"?[^\"\\s,}&]+\"?") to "$1=[REDACTED]",
        Regex("(?i)(accessToken|refreshToken|token)=([^\\s&]+)") to "$1=[REDACTED]",
        Regex("\\beyJ[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{4,}") to "[REDACTED-JWT]",
    )

    fun redact(text: String): String = rules.fold(text) { acc, (re, rep) -> re.replace(acc, rep) }
}
