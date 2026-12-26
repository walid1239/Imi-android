package com.walid.chat.core.media

import android.content.Context
import android.os.StatFs
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Unified Media3 Cache Engine for IMI Reels (Phase 2.4).
 *
 * Guarantees:
 * - Exactly ONE SimpleCache instance per directory.
 * - Dynamic disk cap safely clamped between 64 MB and 256 MB based on free disk space.
 * - Account-scoped isolation: switching active UID or signing out clears cached media.
 * - Safe corruption recovery (wipes only the cache folder, never user originals).
 * - Privacy-safe hit/miss byte counters (never logs URLs or user identifiers).
 */
data class ReelsCacheStats(
    val hitBytes: Long,
    val missBytes: Long,
    val hitCount: Long,
    val missCount: Long
) {
    val hitRatePercent: Int
        get() {
            val total = hitBytes + missBytes
            if (total <= 0L) return 0
            return ((hitBytes * 100L) / total).toInt().coerceIn(0, 100)
        }
}

@OptIn(UnstableApi::class)
object ReelsVideoCache {
    private const val TAG = "ReelsVideoCache"
    private const val CACHE_DIR_NAME = "imi_reels_cache"
    const val MIN_CACHE_BYTES = 64L * 1024L * 1024L
    const val DEFAULT_CACHE_BYTES = 150L * 1024L * 1024L
    const val MAX_CACHE_BYTES = 256L * 1024L * 1024L
    private const val DISK_RESERVE_MIN_BYTES = 200L * 1024L * 1024L

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var activeOwnerUid: String? = null

    private val hitBytes = AtomicLong(0L)
    private val missBytes = AtomicLong(0L)
    private val hitCount = AtomicLong(0L)
    private val missCount = AtomicLong(0L)

    /**
     * Pure disk-cap calculation (unit-testable).
     * Zero disables a new cache when disk headroom cannot be guaranteed.
     */
    fun computeSafeCacheLimitBytes(availableDiskBytes: Long?): Long {
        if (availableDiskBytes == null || availableDiskBytes <= DISK_RESERVE_MIN_BYTES) return 0L
        val headroom = availableDiskBytes - DISK_RESERVE_MIN_BYTES
        if (headroom < MIN_CACHE_BYTES) return 0L
        return (headroom / 10L).coerceIn(MIN_CACHE_BYTES, MAX_CACHE_BYTES)
    }

    /**
     * Binds cache ownership to the currently signed-in account.
     * If a different account becomes active on the same device, wipes previous cached media
     * immediately so Account B can never read Account A's cached private/blocked reels.
     */
    fun bindUserScope(context: Context, uid: String?) {
        val normalized = uid?.trim().orEmpty()
        synchronized(this) {
            val previous = activeOwnerUid
            if (previous != null && previous.isNotEmpty() && previous != normalized) {
                clearCache(context)
                resetStats()
            }
            activeOwnerUid = normalized
        }
    }

    fun getCache(context: Context): SimpleCache? {
        return simpleCache ?: synchronized(this) {
            simpleCache ?: runCatching {
                createCacheSafely(context.applicationContext)
            }.onSuccess { simpleCache = it }.onFailure { e ->
                Log.w(TAG, "Reels SimpleCache disabled due to initialization error: ${e.message}")
            }.getOrNull()
        }
    }

    private fun createCacheSafely(appContext: Context): SimpleCache? {
        val dir = File(appContext.cacheDir, CACHE_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
        val availableBytes = runCatching { StatFs(appContext.cacheDir.absolutePath).availableBytes }.getOrNull()
        val limitBytes = computeSafeCacheLimitBytes(availableBytes)
        if (limitBytes == 0L) return null
        val dbProvider = StandaloneDatabaseProvider(appContext)
        return try {
            SimpleCache(dir, LeastRecentlyUsedCacheEvictor(limitBytes), dbProvider)
        } catch (e: Throwable) {
            Log.w(TAG, "Recovering corrupted reels disk cache (${e.javaClass.simpleName})")
            runCatching {
                dir.listFiles()?.forEach { child ->
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                }
            }
            try {
                SimpleCache(dir, LeastRecentlyUsedCacheEvictor(MIN_CACHE_BYTES), dbProvider)
            } catch (fallbackError: Throwable) {
                Log.e(TAG, "Failed second attempt to initialize SimpleCache: ${fallbackError.message}")
                throw fallbackError
            }
        }
    }

    fun getDataSourceFactory(context: Context): DataSource.Factory {
        val appContext = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(false)
        val upstreamFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val cache = getCache(appContext) ?: return upstreamFactory
        return runCatching {
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .setEventListener(object : CacheDataSource.EventListener {
                    override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) {
                        if (cachedBytesRead > 0L) {
                            hitBytes.addAndGet(cachedBytesRead)
                            hitCount.incrementAndGet()
                        }
                    }

                    override fun onCacheIgnored(reason: Int) {
                        missCount.incrementAndGet()
                    }
                })
        }.getOrDefault(upstreamFactory)
    }

    /**
     * Records upstream network bytes read during playback or preload so hit-rate is measurable.
     */
    internal fun recordNetworkMissBytes(bytes: Long) {
        if (bytes > 0L) {
            missBytes.addAndGet(bytes)
            missCount.incrementAndGet()
        }
    }

    fun snapshotStats(): ReelsCacheStats = ReelsCacheStats(
        hitBytes = hitBytes.get(),
        missBytes = missBytes.get(),
        hitCount = hitCount.get(),
        missCount = missCount.get()
    )

    fun resetStats() {
        hitBytes.set(0L)
        missBytes.set(0L)
        hitCount.set(0L)
        missCount.set(0L)
    }

    /**
     * Removes a single deleted, revoked, or corrupted video entry from SimpleCache by URL key.
     */
    fun evictKey(context: Context, url: String) {
        if (url.isBlank()) return
        val active = simpleCache ?: return
        runCatching {
            active.removeResource(url)
        }
    }

    fun getCacheSizeBytes(context: Context): Long {
        val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) return 0L
        return runCatching {
            val active = simpleCache
            if (active != null) {
                active.cacheSpace
            } else {
                dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }
        }.getOrDefault(0L)
    }

    fun clearCache(context: Context) {
        synchronized(this) {
            val active = simpleCache
            if (active != null) {
                runCatching {
                    active.keys.toList().forEach { key ->
                        runCatching { active.removeResource(key) }
                    }
                }
            } else {
                val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
                if (dir.exists()) {
                    runCatching {
                        dir.listFiles()?.forEach { child ->
                            if (child.isDirectory) child.deleteRecursively() else child.delete()
                        }
                    }
                }
            }
            activeOwnerUid = null
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb < 0.1) {
            val kb = (bytes / 1024.0).coerceAtLeast(1.0)
            String.format(Locale.US, "%.0f KB", kb)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }
}
