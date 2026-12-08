package com.narostudios.launcher.launcher.downloads

import com.narostudios.launcher.core.NaroException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

data class DownloadTask(
    val id: String,
    val urls: List<String>,
    val dest: File,
    val checksums: Checksums = Checksums(),
    val expectedSize: Long? = null,
)

enum class ConcurrencyMode(val fixedWorkers: Int?, val label: String) {
    LOW(2, "Low"),
    BALANCED(4, "Balanced"),
    HIGH(8, "High"),
    MAXIMUM(12, "Maximum"),
    AUTO(null, "Automatic"),
}

/**
 * Bounded worker-pool batch downloader.
 *
 * Worker slots are reserved **before** launch so concurrent spawn paths cannot exceed [targetWorkers]
 * or [hardMaxWorkers]. Scale-down only stops idle workers after finishing their current task;
 * tasks are never dropped or processed twice (channel delivers each once).
 *
 * AUTO: start 2; after ≥4 outcomes + 4s cooldown, +1 if B/s ≥ prev×1.15 and err&lt;10%;
 * −1 if B/s ≤ prev×0.80 or err≥25%; hard max 16.
 */
class BatchDownloader(
    private val fileDownloader: FileDownloader,
    private val sourceFailover: SourceFailover = SourceFailover(),
    private val hardMaxWorkers: Int = 16,
) {
    val stats = DownloadStats()

    /** Peak concurrent body transfers observed (for tests). */
    val peakBodyTransfers = AtomicInteger(0)
    private val bodyTransfers = AtomicInteger(0)

    suspend fun downloadAll(
        tasks: List<DownloadTask>,
        mode: ConcurrencyMode = ConcurrencyMode.BALANCED,
        attempts: Int = 3,
        onProgress: suspend (DownloadStats.Snapshot) -> Unit = {},
    ) {
        if (tasks.isEmpty()) return
        val knownBytes = tasks.mapNotNull { it.expectedSize }.sum()
        val unknownFiles = tasks.count { it.expectedSize == null || it.expectedSize <= 0 }
        stats.reset(knownBytes, tasks.size, unknownFiles)

        val queue = Channel<DownloadTask>(Channel.UNLIMITED)
        for (t in tasks) queue.send(t)
        queue.close()

        val targetWorkers = AtomicInteger((mode.fixedWorkers ?: 2).coerceIn(1, hardMaxWorkers))
        // reservedSlots: workers launched or launching; never exceed target or hard max.
        val reservedSlots = AtomicInteger(0)
        val outcomesOk = AtomicInteger(0)
        val outcomesFail = AtomicInteger(0)
        val errorMutex = Mutex()
        var firstError: Exception? = null
        val adaptive = mode == ConcurrencyMode.AUTO
        val workerJobs = mutableListOf<Job>()
        val jobsMutex = Mutex()

        coroutineScope {
            /**
             * Atomically reserves one slot if under target, then launches.
             * Returns false if no slot available (already at target).
             */
            suspend fun trySpawnWorker(): Boolean {
                while (true) {
                    val target = targetWorkers.get().coerceIn(1, hardMaxWorkers)
                    val cur = reservedSlots.get()
                    if (cur >= target || cur >= hardMaxWorkers) return false
                    if (!reservedSlots.compareAndSet(cur, cur + 1)) continue
                    // Slot reserved — launch worker that releases slot on exit.
                    val job = launch(Dispatchers.IO) {
                        try {
                            while (isActive) {
                                // Scale-down: if over target, exit idle (don't take new work).
                                if (reservedSlots.get() > targetWorkers.get()) break
                                val task = queue.tryReceive().getOrNull()
                                if (task == null) {
                                    if (queue.isClosedForReceive) break
                                    delay(15)
                                    if (reservedSlots.get() > targetWorkers.get()) break
                                    continue
                                }
                                stats.onFileStarted()
                                val body = bodyTransfers.incrementAndGet()
                                peakBodyTransfers.updateAndGet { maxOf(it, body) }
                                try {
                                    coroutineContext.ensureActive()
                                    downloadOne(task, attempts)
                                    outcomesOk.incrementAndGet()
                                    stats.onFileFinished(true)
                                } catch (e: CancellationException) {
                                    stats.onFileFinished(false)
                                    throw e
                                } catch (e: Exception) {
                                    outcomesFail.incrementAndGet()
                                    stats.onFileFinished(false)
                                    errorMutex.withLock { if (firstError == null) firstError = e }
                                } finally {
                                    bodyTransfers.decrementAndGet()
                                }
                            }
                        } finally {
                            reservedSlots.decrementAndGet()
                        }
                    }
                    jobsMutex.withLock { workerJobs += job }
                    return true
                }
            }

            repeat(targetWorkers.get()) { trySpawnWorker() }

            val pump = launch(Dispatchers.Default) {
                var lastBps = 0L
                var lastChangeNs = 0L
                while (isActive) {
                    onProgress(stats.snapshot())
                    if (adaptive) {
                        val now = System.nanoTime()
                        val total = outcomesOk.get() + outcomesFail.get()
                        if (total >= 4 && now - lastChangeNs >= 4_000_000_000L) {
                            val errRate = outcomesFail.get().toDouble() / total
                            val bps = stats.snapshot().networkBytesPerSecond
                            val cur = targetWorkers.get()
                            when {
                                bps > 0 && (lastBps == 0L || bps >= (lastBps * 115) / 100) &&
                                    errRate < 0.10 && cur < hardMaxWorkers -> {
                                    targetWorkers.incrementAndGet()
                                    trySpawnWorker()
                                    lastChangeNs = now
                                }
                                (lastBps > 0 && bps <= (lastBps * 80) / 100) || errRate >= 0.25 -> {
                                    if (cur > 1) {
                                        targetWorkers.decrementAndGet()
                                        lastChangeNs = now
                                    }
                                }
                            }
                            if (bps > 0) lastBps = bps
                        }
                    }
                    delay(400)
                }
            }

            try {
                while (isActive) {
                    val drained = queue.isClosedForReceive && queue.isEmpty
                    val idle = reservedSlots.get() == 0
                    if (drained && idle) break
                    if (!queue.isEmpty && reservedSlots.get() < targetWorkers.get()) {
                        trySpawnWorker()
                    }
                    delay(30)
                }
                jobsMutex.withLock { workerJobs.toList() }.forEach { it.join() }
            } finally {
                pump.cancel()
                onProgress(stats.snapshot())
            }

            errorMutex.withLock { firstError?.let { throw it } }
        }
    }

    private suspend fun downloadOne(task: DownloadTask, attempts: Int) {
        val urls = sourceFailover.order(task.urls)
        if (urls.isEmpty()) throw NaroException.Network("No sources for ${task.id}")
        var last: Exception? = null
        for (url in urls) {
            coroutineContext.ensureActive()
            if (sourceFailover.isUrlBlocked(url)) continue
            try {
                fileDownloader.download(
                    url = url,
                    dest = task.dest,
                    checksums = task.checksums,
                    options = DownloadOptions(attempts = attempts.coerceIn(1, 8), expectedSize = task.expectedSize),
                    onProgressDelta = { stats.onProgressDelta(it) },
                    onNetworkBytes = { n, lat -> stats.onNetworkBytes(n, lat) },
                )
                sourceFailover.markOk(url)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (e is NaroException.Integrity) throw e
                when (val code = parseHttpCode(e.message)) {
                    404, 410 -> sourceFailover.markResourceMissing(url)
                    401, 403 -> Unit
                    else -> {
                        if (code != null && code >= 500) sourceFailover.markHostTransient(url)
                        else if (code == null) sourceFailover.markHostTransient(url)
                    }
                }
            }
        }
        throw last ?: NaroException.Network("Download failed: ${task.id}")
    }

    private fun parseHttpCode(msg: String?): Int? =
        msg?.let { Regex("""HTTP (\d{3})""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
}
