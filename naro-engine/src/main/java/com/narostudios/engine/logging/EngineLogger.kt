package com.narostudios.engine.logging

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

data class EngineLogEntry(
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
)

/**
 * Thread-safe logger for NARO ENGINE with automatic secret/token redaction.
 */
class EngineLogger(private val logFile: File? = null, private val maxEntries: Int = 2000) {
    private val entries = ArrayDeque<EngineLogEntry>(maxEntries)
    private val listeners = CopyOnWriteArrayList<(EngineLogEntry) -> Unit>()
    private val dateFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun addListener(listener: (EngineLogEntry) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (EngineLogEntry) -> Unit) {
        listeners -= listener
    }

    fun log(level: LogLevel, tag: String, message: String, throwable: Throwable? = null) {
        val full = if (throwable != null) "$message\n${throwable.stackTraceToString()}" else message
        val redacted = redact(full)
        val entry = EngineLogEntry(System.currentTimeMillis(), level, tag, redacted)
        synchronized(entries) {
            if (entries.size >= maxEntries) entries.removeFirst()
            entries.addLast(entry)
        }
        logFile?.let { f ->
            try {
                f.parentFile?.mkdirs()
                val ts = synchronized(dateFormat) { dateFormat.format(Date(entry.timestampMs)) }
                f.appendText("$ts [${level.name}/$tag] $redacted\n")
            } catch (_: Throwable) {
            }
        }
        listeners.forEach { it(entry) }
    }

    fun d(tag: String, msg: String) = log(LogLevel.DEBUG, tag, msg)
    fun i(tag: String, msg: String) = log(LogLevel.INFO, tag, msg)
    fun w(tag: String, msg: String, t: Throwable? = null) = log(LogLevel.WARN, tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = log(LogLevel.ERROR, tag, msg, t)

    fun snapshot(): List<EngineLogEntry> = synchronized(entries) { entries.toList() }

    companion object {
        private val TOKEN_JSON = Regex("""("(?:access_token|refresh_token|identityToken|Token|RpsTicket)"\s*:\s*")([^"]+)(")""")
        private val BEARER = Regex("""(Bearer\s+)[A-Za-z0-9._-]+""")
        private val ARG_TOKEN = Regex("""(--accessToken\s+)\S+""")
        private val XBOX_TOKEN = Regex("""(XBL3\.0\s+x=[^;]+;)[^\s"]+""")

        fun redact(text: String): String = text
            .replace(TOKEN_JSON, "$1[REDACTED]$3")
            .replace(BEARER, "$1[REDACTED]")
            .replace(ARG_TOKEN, "$1[REDACTED]")
            .replace(XBOX_TOKEN, "$1[REDACTED]")
    }
}
