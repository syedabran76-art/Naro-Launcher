package com.narostudios.launcher.launcher.downloads

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/**
 * Separates **completed progress** (bytes on disk) from **network throughput**.
 * When [unknownFiles] > 0, [Snapshot.indeterminate] is true even if known-size bytes are complete.
 */
class DownloadStats(
    private val windowNs: Long = 2_000_000_000L,
) {
    private val totalExpectedKnown = AtomicLong(0)
    private val progressBytes = AtomicLong(0)
    private val filesTotal = AtomicInteger(0)
    private val filesDone = AtomicInteger(0)
    private val filesActive = AtomicInteger(0)
    private val unknownFiles = AtomicInteger(0)
    private val samples = ArrayDeque<Sample>()
    private val lock = Any()
    @Volatile private var smoothedBps: Long = 0
    @Volatile private var lastLatencyMs: Long = 0

    private data class Sample(val atNs: Long, val networkBytes: Long)

    fun reset(expectedKnownBytes: Long, fileCount: Int, unknownFileCount: Int = 0) {
        totalExpectedKnown.set(expectedKnownBytes.coerceAtLeast(0))
        progressBytes.set(0)
        filesTotal.set(fileCount.coerceAtLeast(0))
        filesDone.set(0)
        filesActive.set(0)
        unknownFiles.set(unknownFileCount.coerceAtLeast(0))
        synchronized(lock) { samples.clear(); smoothedBps = 0; lastLatencyMs = 0 }
    }

    fun onProgressDelta(delta: Long) {
        progressBytes.updateAndGet { cur -> (cur + delta).coerceAtLeast(0L) }
    }

    fun onNetworkBytes(bytes: Long, latencyMs: Long = 0) {
        if (bytes <= 0) return
        val now = System.nanoTime()
        synchronized(lock) {
            samples.addLast(Sample(now, bytes))
            prune(now)
            smoothedBps = (smoothedBps * 7 + computeBps(now) * 3) / 10
            if (latencyMs > 0) lastLatencyMs = latencyMs
        }
    }

    fun onFileStarted() { filesActive.incrementAndGet() }
    fun onFileFinished(success: Boolean) {
        filesActive.updateAndGet { max(0, it - 1) }
        if (success) filesDone.incrementAndGet()
    }

    fun snapshot(): Snapshot {
        val now = System.nanoTime()
        val bps = synchronized(lock) {
            prune(now)
            smoothedBps = (smoothedBps * 7 + computeBps(now) * 3) / 10
            smoothedBps
        }
        val known = totalExpectedKnown.get()
        val done = progressBytes.get()
        val unk = unknownFiles.get()
        val allFilesDone = filesDone.get() >= filesTotal.get() && filesTotal.get() > 0
        // Never claim 100% while unknown-size files remain unfinished.
        val indeterminate = unk > 0 && !allFilesDone
        val percent = when {
            indeterminate -> -1
            known > 0 -> ((done * 100) / known).toInt().coerceIn(0, 100)
            allFilesDone -> 100
            else -> -1
        }
        return Snapshot(
            doneBytes = if (known > 0) done.coerceAtMost(known) else done,
            totalBytes = known,
            networkBytesPerSecond = bps.coerceAtLeast(0),
            filesDone = filesDone.get(),
            filesTotal = filesTotal.get(),
            filesActive = filesActive.get(),
            lastLatencyMs = lastLatencyMs,
            indeterminate = indeterminate || percent < 0,
            percent = percent.coerceAtLeast(0).let { if (indeterminate) 0 else it },
        )
    }

    private fun prune(now: Long) {
        while (samples.isNotEmpty() && now - samples.first().atNs > windowNs) samples.removeFirst()
    }

    private fun computeBps(now: Long): Long {
        if (samples.isEmpty()) return 0
        val first = samples.first().atNs
        val spanNs = (now - first).coerceAtLeast(200_000_000L)
        var sum = 0L
        for (s in samples) sum += s.networkBytes
        return (sum * 1_000_000_000L) / spanNs
    }

    data class Snapshot(
        val doneBytes: Long,
        val totalBytes: Long,
        val networkBytesPerSecond: Long,
        val filesDone: Int,
        val filesTotal: Int,
        val filesActive: Int,
        val lastLatencyMs: Long = 0,
        val indeterminate: Boolean = false,
        val percent: Int = 0,
    ) {
        fun formatSpeed(): String = formatRate(networkBytesPerSecond)
        fun formatProgress(): String = when {
            indeterminate -> "${formatBytes(doneBytes)} / ? · $filesDone/$filesTotal files"
            totalBytes > 0 -> "${formatBytes(doneBytes)} / ${formatBytes(totalBytes)}"
            else -> "${formatBytes(doneBytes)} · $filesDone/$filesTotal files"
        }
    }

    companion object {
        fun formatBytes(n: Long): String = when {
            n >= 1_000_000_000 -> "%.2f GB".format(n / 1e9)
            n >= 1_000_000 -> "%.1f MB".format(n / 1e6)
            n >= 1_000 -> "%.0f KB".format(n / 1e3)
            else -> "$n B"
        }
        fun formatRate(bps: Long): String = when {
            bps >= 1_000_000 -> "%.1f MB/s".format(bps / 1e6)
            bps >= 1_000 -> "%.0f KB/s".format(bps / 1e3)
            bps > 0 -> "$bps B/s"
            else -> "—"
        }
    }
}
