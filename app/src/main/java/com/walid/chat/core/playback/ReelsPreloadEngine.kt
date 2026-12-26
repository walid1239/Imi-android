package com.walid.chat.core.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.media.ReelsVideoCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Logical Preload Engine for IMI Reels (Phase 2.4).
 *
 * Uses Media3 CacheWriter directly into the single unified SimpleCache instance so:
 * - Only the opening bytes (512 KB–2 MB per policy) are prefetched, never entire videos.
 * - Zero extra ExoPlayer / decoder instances are created.
 * - Fast scrolling cancels stale preload requests immediately via CacheWriter.cancel().
 * - Respects Wi-Fi-only preference, metered networks, low RAM, and power-save mode.
 */
data class ReelsPreloadStats(
    val startedCount: Int,
    val completedCount: Int,
    val cancelledCount: Int,
    val errorCount: Int,
    val bytesPrefetched: Long
)

@OptIn(UnstableApi::class)
class ReelsPreloadEngine(
    private val context: Context,
    private val maxConcurrentPreloads: Int = 1
) {
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeWriters = ConcurrentHashMap<String, CacheWriter>()
    private val startedCount = AtomicInteger(0)
    private val completedCount = AtomicInteger(0)
    private val cancelledCount = AtomicInteger(0)
    private val errorCount = AtomicInteger(0)
    private val bytesPrefetched = AtomicLong(0L)

    /**
     * Pure planner (unit-testable): picks prioritized reel IDs to preload around currentIndex.
     * - Next reel (+1): high priority when preloadAheadCount >= 1.
     * - Previous reel (-1): low priority only when preloadPreviousEnabled is true.
     * - Distant reels: never preloaded.
     */
    fun planPreloadTargets(
        reelIds: List<String>,
        currentIndex: Int,
        policy: ReelsAdaptivePlaybackPolicy
    ): List<String> {
        if (reelIds.isEmpty() || currentIndex !in reelIds.indices) return emptyList()
        if (policy.maxPreloadBytes <= 0L || policy.preloadAheadCount <= 0) return emptyList()
        val targets = mutableListOf<String>()
        for (step in 1..policy.preloadAheadCount) {
            reelIds.getOrNull(currentIndex + step)?.let { targets.add(it) }
        }
        if (policy.preloadPreviousEnabled) {
            reelIds.getOrNull(currentIndex - 1)?.let { targets.add(it) }
        }
        return targets.distinct().take(maxConcurrentPreloads)
    }

    /**
     * Trims URL resolution caches outside a bounded window around currentIndex so memory
     * remains flat across 100+ scrolled reels.
     */
    fun <V> pruneWindow(
        map: Map<String, V>,
        reelIds: List<String>,
        currentIndex: Int,
        keepRadius: Int = 4
    ): Map<String, V> {
        if (map.size <= keepRadius * 2 + 3) return map
        val start = (currentIndex - keepRadius).coerceAtLeast(0)
        val end = (currentIndex + keepRadius).coerceAtMost(reelIds.lastIndex)
        val keepSet = if (start <= end && reelIds.isNotEmpty()) {
            reelIds.subList(start, end + 1).toSet()
        } else {
            emptySet()
        }
        return map.filterKeys { it in keepSet }
    }

    fun preloadBytes(
        scope: CoroutineScope,
        reelId: String,
        url: String,
        maxBytes: Long,
        keepIds: Set<String>
    ) {
        // Cancel any preload no longer in the active window (fast scroll protection).
        activeJobs.keys.toList().forEach { activeId ->
            if (activeId !in keepIds) {
                cancel(activeId)
            }
        }
        if (maxBytes <= 0L || !InputSanitizer.isAllowedExternalHttpsUrl(url)) return
        if (activeJobs[reelId]?.isActive == true) return

        // Enforce strict concurrency limit.
        while (activeJobs.size >= maxConcurrentPreloads) {
            val oldest = activeJobs.keys.firstOrNull { it != reelId } ?: break
            cancel(oldest)
        }

        // Reserve slot and register job BEFORE starting execution so fast cancels & duplicate checks are race-free.
        var createdJob: Job? = null
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            startedCount.incrementAndGet()
            var writerRef: CacheWriter? = null
            try {
                val dataSource = ReelsVideoCache.getDataSourceFactory(context).createDataSource() as? CacheDataSource
                    ?: return@launch
                val dataSpec = DataSpec.Builder()
                    .setUri(Uri.parse(url))
                    .setPosition(0L)
                    .setLength(maxBytes)
                    .setKey(url)
                    .build()
                val writer = CacheWriter(
                    dataSource,
                    dataSpec,
                    null
                ) { _, _, newBytesCached ->
                    if (newBytesCached > 0L) {
                        bytesPrefetched.addAndGet(newBytesCached)
                    }
                }
                writerRef = writer
                activeWriters[reelId] = writer
                writer.cache()
                completedCount.incrementAndGet()
            } catch (_: CancellationException) {
                cancelledCount.incrementAndGet()
                writerRef?.cancel()
            } catch (_: Throwable) {
                errorCount.incrementAndGet()
            } finally {
                writerRef?.let { activeWriters.remove(reelId, it) }
                createdJob?.let { activeJobs.remove(reelId, it) }
            }
        }
        createdJob = job
        val existing = activeJobs.putIfAbsent(reelId, job)
        if (existing != null) {
            job.cancel()
            return
        }
        job.start()
    }

    fun cancel(reelId: String) {
        val writer = activeWriters.remove(reelId)
        writer?.cancel()
        val job = activeJobs.remove(reelId)
        if (job != null && job.isActive) {
            job.cancel()
        }
    }

    fun cancelAll() {
        activeWriters.values.forEach { runCatching { it.cancel() } }
        activeWriters.clear()
        activeJobs.values.forEach { runCatching { it.cancel() } }
        activeJobs.clear()
    }

    fun activePreloadCount(): Int = activeJobs.size

    fun snapshotStats(): ReelsPreloadStats = ReelsPreloadStats(
        startedCount = startedCount.get(),
        completedCount = completedCount.get(),
        cancelledCount = cancelledCount.get(),
        errorCount = errorCount.get(),
        bytesPrefetched = bytesPrefetched.get()
    )
}
