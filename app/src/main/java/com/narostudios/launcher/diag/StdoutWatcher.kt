package com.narostudios.launcher.diag

import java.io.File
import java.io.RandomAccessFile
import java.util.ArrayDeque

/**
 * Tails the JVM's redirected stdout/stderr file (written natively by the engine) and forwards each line. The
 * first byte seen proves the JVM is really running. Runs on its own daemon thread; never touches the UI.
 */
class StdoutWatcher(private val file: File, private val onLine: (String) -> Unit, private val onFirstOutput: () -> Unit) {
    private val tail = ArrayDeque<String>()
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        running = true
        thread = Thread({ loop() }, "naro-stdout-tail").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        var guard = 0
        while (guard < 20 && file.exists() && file.length() > offset) {
            drain()
            guard++
        }
        drain()
    }

    fun lastLines(n: Int = 200): List<String> = synchronized(tail) { tail.toList().takeLast(n) }

    private var offset = 0L
    private val partial = StringBuilder()
    private var first = true

    private fun loop() {
        while (running) {
            try { drain(); Thread.sleep(100) } catch (_: InterruptedException) { return } catch (_: Throwable) { }
        }
    }

    @Synchronized
    private fun drain() {
        if (!file.exists() || file.length() <= offset) return
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            val buf = ByteArray((file.length() - offset).coerceAtMost(256 * 1024).toInt())
            val n = raf.read(buf); if (n <= 0) return
            offset += n
            if (first) { first = false; onFirstOutput() }
            partial.append(String(buf, 0, n, Charsets.UTF_8))
        }
        var idx = partial.indexOf("\n")
        while (idx >= 0) {
            val line = partial.substring(0, idx).trimEnd('\r').take(2000)
            partial.delete(0, idx + 1)
            if (line.isNotEmpty()) emit(line)
            idx = partial.indexOf("\n")
        }
        if (partial.length > 8000) { emit(partial.substring(0, 2000)); partial.setLength(0) }   // runaway line without newline
    }

    private fun emit(line: String) {
        synchronized(tail) { if (tail.size >= 400) tail.removeFirst(); tail.addLast(line) }
        onLine(line)
    }
}
