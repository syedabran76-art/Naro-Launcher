package com.narostudios.launcher.launcher.downloads

import com.narostudios.launcher.data.db.DownloadDao
import com.narostudios.launcher.data.db.DownloadEntity

object DownloadState { const val QUEUED = "QUEUED"; const val RUNNING = "RUNNING"; const val DONE = "DONE"; const val FAILED = "FAILED"; const val CANCELLED = "CANCELLED" }

/** Persists download progress to Room (throttled) and measures real throughput. */
class DownloadTracker(private val dao: DownloadDao) {
    private class Sample(var lastWrite: Long = 0, var lastBytes: Long = 0, var lastTime: Long = 0, var speed: Long = 0)
    private val samples = HashMap<String, Sample>()

    suspend fun queued(id: String, label: String) =
        dao.upsert(DownloadEntity(id, label, DownloadState.QUEUED))

    suspend fun start(id: String, label: String) {
        samples[id] = Sample()
        dao.upsert(DownloadEntity(id, label, DownloadState.RUNNING))
    }

    suspend fun progress(id: String, label: String, done: Long, total: Long, force: Boolean = false) {
        val s = samples.getOrPut(id) { Sample() }
        val now = System.currentTimeMillis()
        if (!force && now - s.lastWrite < 400) return
        if (s.lastTime != 0L && now > s.lastTime) {
            val inst = ((done - s.lastBytes).coerceAtLeast(0) * 1000) / (now - s.lastTime)
            s.speed = if (s.speed == 0L) inst else (s.speed * 6 + inst * 4) / 10   // smoothed
        }
        s.lastWrite = now; s.lastTime = now; s.lastBytes = done
        dao.upsert(DownloadEntity(id, label, DownloadState.RUNNING, done, total, s.speed))
    }

    suspend fun done(id: String, label: String, total: Long) {
        samples.remove(id)
        dao.upsert(DownloadEntity(id, label, DownloadState.DONE, total, total))
    }

    suspend fun failed(id: String, label: String, message: String) {
        samples.remove(id)
        dao.upsert(DownloadEntity(id, label, DownloadState.FAILED, error = message))
    }

    suspend fun cancelled(id: String, label: String) {
        samples.remove(id)
        dao.upsert(DownloadEntity(id, label, DownloadState.CANCELLED))
    }
}
