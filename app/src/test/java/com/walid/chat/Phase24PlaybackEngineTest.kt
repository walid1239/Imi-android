package com.walid.chat

import androidx.media3.common.PlaybackException
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.media.ReelsCacheStats
import com.walid.chat.core.media.ReelsVideoCache
import com.walid.chat.core.playback.ReelsFeedEngine
import com.walid.chat.core.playback.ReelsNetworkEngine
import com.walid.chat.core.playback.ReelsNetworkProfile
import com.walid.chat.core.playback.ReelsPlaybackEngine
import com.walid.chat.core.playback.ReelsPlaybackErrorKind
import com.walid.chat.core.playback.ReelsPreloadEngine
import com.walid.chat.data.model.ReelItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase24PlaybackEngineTest {

    @Test
    fun play15_16_17_networkPolicyAdaptsBuffersPreloadAndQualityWithoutInfiniteBackoff() {
        val fastWifi = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.WIFI_FAST,
            wifiOnlyPreload = true,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )
        val goodCellularWifiOnly = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.CELLULAR_GOOD,
            wifiOnlyPreload = true,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )
        val goodCellularAllowed = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.CELLULAR_GOOD,
            wifiOnlyPreload = false,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )
        val poorCellular = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.CELLULAR_POOR,
            wifiOnlyPreload = false,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )
        val lowRamWifi = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.WIFI_FAST,
            wifiOnlyPreload = false,
            isLowMemoryDevice = true,
            isPowerSaveMode = false
        )
        val powerSaveWifi = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.WIFI_FAST,
            wifiOnlyPreload = false,
            isLowMemoryDevice = false,
            isPowerSaveMode = true
        )
        val offline = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.OFFLINE,
            wifiOnlyPreload = false,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )

        assertTrue(fastWifi.maxPreloadBytes == 2L * 1024L * 1024L)
        assertEquals(1, fastWifi.preloadAheadCount)
        assertEquals("1080p", fastWifi.targetQualityLabel)

        assertEquals(0L, goodCellularWifiOnly.maxPreloadBytes)
        assertEquals(0, goodCellularWifiOnly.preloadAheadCount)

        assertTrue(goodCellularAllowed.maxPreloadBytes in 1L..fastWifi.maxPreloadBytes)
        assertEquals("720p", goodCellularAllowed.targetQualityLabel)

        assertEquals(0L, poorCellular.maxPreloadBytes)
        assertEquals("240p", poorCellular.targetQualityLabel)

        assertEquals(0L, lowRamWifi.maxPreloadBytes)
        assertTrue(lowRamWifi.maxBufferMs < fastWifi.maxBufferMs)

        assertEquals(0L, powerSaveWifi.maxPreloadBytes)
        assertEquals(0L, offline.maxPreloadBytes)
        assertEquals(0, offline.preloadAheadCount)

        // Bounded backoff never exceeds MAX_RETRY_DELAY_MS
        val b0 = ReelsNetworkEngine.computeRetryBackoffMs(0, jitterMs = 0L)
        val b1 = ReelsNetworkEngine.computeRetryBackoffMs(1, jitterMs = 0L)
        val b10 = ReelsNetworkEngine.computeRetryBackoffMs(10, jitterMs = 200L)
        assertTrue(b1 > b0)
        assertEquals(ReelsNetworkEngine.MAX_RETRY_DELAY_MS, b10)
    }

    @Test
    fun play08_09_11_12_preloadPlannerAndWindowPruningScaleSafelyAcross100Reels() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val preloadEngine = ReelsPreloadEngine(context, maxConcurrentPreloads = 1)
        val hundredIds = (0 until 100).map { "reel_$it" }
        val fastWifi = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.WIFI_FAST,
            wifiOnlyPreload = true,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )
        val offline = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.OFFLINE,
            wifiOnlyPreload = false,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )

        // Next reel gets highest priority; never preloads dozens of distant items.
        val targets = preloadEngine.planPreloadTargets(hundredIds, currentIndex = 50, policy = fastWifi)
        assertEquals(listOf("reel_51"), targets)
        val cellularAllowed = ReelsNetworkEngine.computePolicy(
            profile = ReelsNetworkProfile.CELLULAR_GOOD,
            wifiOnlyPreload = false,
            isLowMemoryDevice = false,
            isPowerSaveMode = false
        )
        assertEquals(listOf("reel_98"), preloadEngine.planPreloadTargets(hundredIds, currentIndex = 99, policy = fastWifi))
        assertTrue(preloadEngine.planPreloadTargets(hundredIds, currentIndex = 99, policy = cellularAllowed).isEmpty())
        assertTrue(preloadEngine.planPreloadTargets(hundredIds, currentIndex = 50, policy = offline).isEmpty())

        // Simulated 100-item scroll keeps URL map strictly bounded around active page.
        val fullUrlMap = hundredIds.associateWith { "https://res.cloudinary.com/demo/video/upload/$it.mp4" }
        val pruned = preloadEngine.pruneWindow(fullUrlMap, hundredIds, currentIndex = 75, keepRadius = 4)
        assertTrue(pruned.size <= 9)
        assertTrue(pruned.containsKey("reel_75"))
        assertTrue(pruned.containsKey("reel_76"))
        assertFalse(pruned.containsKey("reel_0"))
        assertFalse(pruned.containsKey("reel_99"))
    }

    @Test
    fun play13_14_25_cacheLimitClampedAndAccountSwitchClearsCachedMedia() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(
            0L,
            ReelsVideoCache.computeSafeCacheLimitBytes(100L * 1024L * 1024L)
        )
        assertEquals(
            ReelsVideoCache.MAX_CACHE_BYTES,
            ReelsVideoCache.computeSafeCacheLimitBytes(20L * 1024L * 1024L * 1024L)
        )
        assertEquals(
            0L,
            ReelsVideoCache.computeSafeCacheLimitBytes(null)
        )
        val mb = 1024L * 1024L
        assertEquals(0L, ReelsVideoCache.computeSafeCacheLimitBytes(263L * mb))
        assertEquals(64L * mb, ReelsVideoCache.computeSafeCacheLimitBytes(264L * mb))

        val stats = ReelsCacheStats(hitBytes = 750L, missBytes = 250L, hitCount = 3L, missCount = 1L)
        assertEquals(75, stats.hitRatePercent)
        assertEquals(0, ReelsCacheStats(0L, 0L, 0L, 0L).hitRatePercent)

        // Ensure switching active user scope clears stale cache directory entries.
        val cacheDir = File(context.cacheDir, "imi_reels_cache").apply { mkdirs() }
        val staleFile = File(cacheDir, "user_a_cached.bin").apply { writeText("secret") }
        ReelsVideoCache.bindUserScope(context, "uid_user_a")
        assertTrue(staleFile.exists())
        ReelsVideoCache.bindUserScope(context, "uid_user_b")
        assertFalse(staleFile.exists())
        ReelsVideoCache.clearCache(context)
    }

    @Test
    fun play06_07_playbackErrorClassificationSeparatesDecoderNetworkAndCorruptMedia() {
        assertEquals(
            ReelsPlaybackErrorKind.Decoder,
            ReelsPlaybackEngine.classifyError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
        )
        assertEquals(
            ReelsPlaybackErrorKind.Decoder,
            ReelsPlaybackEngine.classifyError(PlaybackException.ERROR_CODE_DECODING_FAILED)
        )
        assertEquals(
            ReelsPlaybackErrorKind.TransientNetwork,
            ReelsPlaybackEngine.classifyError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        )
        assertEquals(
            ReelsPlaybackErrorKind.TransientNetwork,
            ReelsPlaybackEngine.classifyError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        )
        assertEquals(
            ReelsPlaybackErrorKind.SourceOrFormat,
            ReelsPlaybackEngine.classifyError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
        )
        assertEquals(
            ReelsPlaybackErrorKind.SourceOrFormat,
            ReelsPlaybackEngine.classifyError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        )
    }

    @Test
    fun play27_32_33_feedEnginePaginatesDeduplicatesAndFiltersHiddenOrDeletedStates() {
        assertEquals(10, ReelsFeedEngine.clampPageSize(2))
        assertEquals(20, ReelsFeedEngine.clampPageSize(100))
        assertEquals(12, ReelsFeedEngine.clampPageSize(12))

        val page1 = listOf(
            ReelItem(id = "r1", ownerUid = "u1", caption = "a", mediaPath = "https://res.cloudinary.com/d/video/upload/r1.mp4"),
            ReelItem(id = "r2", ownerUid = "u2", caption = "b", mediaPath = "https://res.cloudinary.com/d/video/upload/r2.mp4")
        )
        val page2WithDup = listOf(
            ReelItem(id = "r2", ownerUid = "u2", caption = "b", mediaPath = "https://res.cloudinary.com/d/video/upload/r2.mp4"),
            ReelItem(id = "r3", ownerUid = "u3", caption = "c", mediaPath = "https://res.cloudinary.com/d/video/upload/r3.mp4")
        )
        val merged = ReelsFeedEngine.mergeUniquePages(page1, page2WithDup)
        assertEquals(listOf("r1", "r2", "r3"), merged.map { it.id })

        assertTrue(ReelsFeedEngine.shouldLoadMore(currentIndex = 9, totalLoaded = 12, hasMore = true, isLoadingMore = false))
        assertFalse(ReelsFeedEngine.shouldLoadMore(currentIndex = 4, totalLoaded = 12, hasMore = true, isLoadingMore = false))
        assertFalse(ReelsFeedEngine.shouldLoadMore(currentIndex = 11, totalLoaded = 12, hasMore = false, isLoadingMore = false))
        assertFalse(ReelsFeedEngine.shouldLoadMore(currentIndex = 11, totalLoaded = 12, hasMore = true, isLoadingMore = true))

        assertTrue(ReelsFeedEngine.isVisibleInPublicFeed("approved", null))
        assertTrue(ReelsFeedEngine.isVisibleInPublicFeed("approved", "PUBLISHED"))
        assertFalse(ReelsFeedEngine.isVisibleInPublicFeed("approved", "DELETING"))
        assertFalse(ReelsFeedEngine.isVisibleInPublicFeed("approved", "CANCELLED"))
        assertFalse(ReelsFeedEngine.isVisibleInPublicFeed("approved", "DRAFT"))
        assertFalse(ReelsFeedEngine.isVisibleInPublicFeed("pending", "PUBLISHING"))

        assertTrue(ReelsFeedEngine.isVisibleInOwnerOrPendingFeed("pending", "PUBLISHING"))
        assertFalse(ReelsFeedEngine.isVisibleInOwnerOrPendingFeed("pending", "DELETING"))
        assertFalse(ReelsFeedEngine.isVisibleInOwnerOrPendingFeed("deleted", null))
        assertFalse(ReelsFeedEngine.isVisibleInOwnerOrPendingFeed("approved", "CANCELLED"))
    }
}
