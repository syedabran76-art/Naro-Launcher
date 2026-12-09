package com.narostudios.launcher.launcher.downloads

import java.util.concurrent.ConcurrentHashMap

/**
 * Distinguishes **resource-level** failures (404 for one URL) from **host-level**
 * transient failures. Does not blacklist an entire origin for a single missing asset.
 */
class SourceFailover(
    private val resourceTtlMs: Long = 15 * 60_000L,
    private val hostSoftTtlMs: Long = 2 * 60_000L,
) {
    private data class Entry(val untilMs: Long)
    private val badUrls = ConcurrentHashMap<String, Entry>()
    private val softHosts = ConcurrentHashMap<String, Entry>()

    fun originOf(url: String): String = try {
        val u = java.net.URI(url)
        "${u.scheme}://${u.host}${if (u.port > 0) ":${u.port}" else ""}"
    } catch (_: Exception) {
        url
    }

    fun isUrlBlocked(url: String, now: Long = System.currentTimeMillis()): Boolean {
        val e = badUrls[url] ?: return false
        if (now > e.untilMs) { badUrls.remove(url, e); return false }
        return true
    }

    fun isHostSoftBlocked(url: String, now: Long = System.currentTimeMillis()): Boolean {
        val o = originOf(url)
        val e = softHosts[o] ?: return false
        if (now > e.untilMs) { softHosts.remove(o, e); return false }
        return true
    }

    fun markResourceMissing(url: String, now: Long = System.currentTimeMillis()) {
        badUrls[url] = Entry(now + resourceTtlMs)
    }

    fun markHostTransient(url: String, now: Long = System.currentTimeMillis()) {
        softHosts[originOf(url)] = Entry(now + hostSoftTtlMs)
    }

    fun markOk(url: String) {
        badUrls.remove(url)
        softHosts.remove(originOf(url))
    }

    /**
     * Prefer non-blocked URLs. Resource-blocked URLs are dropped.
     * Soft-blocked hosts are deprioritized but still available if no alternative.
     */
    fun order(candidates: List<String>, now: Long = System.currentTimeMillis()): List<String> {
        if (candidates.isEmpty()) return candidates
        val primary = mutableListOf<String>()
        val secondary = mutableListOf<String>()
        for (c in candidates) {
            if (isUrlBlocked(c, now)) continue
            if (isHostSoftBlocked(c, now)) secondary += c else primary += c
        }
        val ordered = primary + secondary
        return ordered.ifEmpty { candidates.filter { !isUrlBlocked(it, now) }.ifEmpty { candidates } }
    }
}
