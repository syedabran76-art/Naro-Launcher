package com.narostudios.launcher.diag

import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Central logger, usable from both the launcher and the `:game` process (each writes its own rolling file; session
 * logs are appended by both). Writes happen on a dedicated daemon thread through a bounded queue, so logging never
 * blocks the UI; if the queue overflows, entries are dropped and the drop count is itself logged. Everything is
 * redacted (see [Redactor]) before it reaches disk.
 */
object NaroLog {
    private const val QUEUE_CAP = 5000
    private const val RING_CAP = 1000

    private val queue = LinkedBlockingQueue<Any>(QUEUE_CAP)
    private val dropped = AtomicInteger(0)
    private val ring = ArrayDeque<LogEntry>(RING_CAP)
    @Volatile private var started = false
    @Volatile private var rolling: RollingFile? = null
    @Volatile private var sessionLog: File? = null
    @Volatile private var sessionBytes = 0L
    @Volatile var mirror: ((LogEntry) -> Unit)? = null

    private class Flush(val latch: CountDownLatch)

    /** Safe to call more than once; the first call wins. [processTag] distinguishes "main" and "game". */
    @Synchronized
    fun init(logsDir: File, processTag: String) {
        if (started) return
        logsDir.mkdirs()
        rolling = RollingFile(File(logsDir, "launcher-$processTag.log"), 1024 * 1024, 3)
        started = true
        Thread({ loop() }, "naro-log-writer").apply { isDaemon = true; start() }
    }

    fun attachSession(file: File?) { sessionLog = file; sessionBytes = file?.takeIf { it.exists() }?.length() ?: 0L }

    fun log(severity: Severity, component: String, message: String, t: Throwable? = null) {
        val e = LogEntry(System.currentTimeMillis(), severity, component, message, t?.let { LogFormat.stackTraceOf(it) })
        synchronized(ring) { if (ring.size >= RING_CAP) ring.removeFirst(); ring.addLast(e) }
        try { mirror?.invoke(e) } catch (_: Throwable) {}
        if (!queue.offer(e)) dropped.incrementAndGet()
    }

    fun d(c: String, m: String, t: Throwable? = null) = log(Severity.DEBUG, c, m, t)
    fun i(c: String, m: String, t: Throwable? = null) = log(Severity.INFO, c, m, t)
    fun w(c: String, m: String, t: Throwable? = null) = log(Severity.WARNING, c, m, t)
    fun e(c: String, m: String, t: Throwable? = null) = log(Severity.ERROR, c, m, t)
    fun f(c: String, m: String, t: Throwable? = null) = log(Severity.FATAL, c, m, t)

    fun recent(n: Int = RING_CAP): List<LogEntry> = synchronized(ring) { ring.toList().takeLast(n) }

    /** Waits until everything queued so far is on disk (used before a crash handler returns). */
    fun flush(timeoutMs: Long = 1500) {
        if (!started) return
        val latch = CountDownLatch(1)
        if (queue.offer(Flush(latch))) latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    private fun loop() {
        while (true) {
            try {
                when (val item = queue.take()) {
                    is Flush -> item.latch.countDown()
                    is LogEntry -> write(item)
                }
                val d = dropped.getAndSet(0)
                if (d > 0) write(LogEntry(System.currentTimeMillis(), Severity.WARNING, "Log", "$d log entries were dropped (queue full)"))
            } catch (_: InterruptedException) { return } catch (_: Throwable) { /* never let logging kill the app */ }
        }
    }

    private fun write(e: LogEntry) {
        val line = Redactor.redact(LogFormat.format(e)) + "\n"
        rolling?.append(line)
        val sf = sessionLog ?: return
        if (sessionBytes + line.length > LogRotation.MAX_SESSION_LOG_BYTES) {
            if (sessionBytes <= LogRotation.MAX_SESSION_LOG_BYTES) {   // write the notice once
                sessionBytes = LogRotation.MAX_SESSION_LOG_BYTES + 1
                FileOutputStream(sf, true).use { it.write("${LogFormat.format(LogEntry(System.currentTimeMillis(), Severity.WARNING, "Log", "Session log size limit reached; later entries are only in the launcher log"))}\n".toByteArray()) }
            }
            return
        }
        FileOutputStream(sf, true).use { it.write(line.toByteArray(Charsets.UTF_8)) }
        sessionBytes += line.length
    }
}
