package com.walid.chat.core.playback

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.min
import kotlin.random.Random

/**
 * Logical Network Engine for IMI Reels (Phase 2.4).
 *
 * Monitors connectivity type, metered state, power-save mode, and device memory tier,
 * and translates them into bounded LoadControl buffer sizes, preload byte budgets,
 * TrackSelector video caps, and retry backoff timings.
 *
 * Zero external SDKs, zero paid services, API 26–35 compatible.
 */
enum class ReelsNetworkProfile {
    OFFLINE,
    CELLULAR_POOR,
    CELLULAR_GOOD,
    WIFI_METERED,
    WIFI_FAST
}

data class ReelsAdaptivePlaybackPolicy(
    val profile: ReelsNetworkProfile,
    val isLowMemoryDevice: Boolean,
    val isPowerSaveMode: Boolean,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val maxPreloadBytes: Long,
    val preloadAheadCount: Int,
    val preloadPreviousEnabled: Boolean,
    val maxVideoWidth: Int,
    val maxVideoHeight: Int,
    val maxVideoBitrateBps: Int,
    val targetQualityLabel: String,
    val maxTransientRetries: Int
)

object ReelsNetworkEngine {
    const val MIN_RETRY_DELAY_MS = 500L
    const val MAX_RETRY_DELAY_MS = 4_000L

    /**
     * Pure policy calculator (unit-testable without Android Framework shadows).
     */
    fun computePolicy(
        profile: ReelsNetworkProfile,
        wifiOnlyPreload: Boolean,
        isLowMemoryDevice: Boolean,
        isPowerSaveMode: Boolean
    ): ReelsAdaptivePlaybackPolicy {
        val memoryFactor = if (isLowMemoryDevice) 0.65 else 1.0
        val allowPreloadBase = !isPowerSaveMode && !isLowMemoryDevice && profile != ReelsNetworkProfile.OFFLINE
        val allowCellularPreload = !wifiOnlyPreload && profile == ReelsNetworkProfile.CELLULAR_GOOD

        return when (profile) {
            ReelsNetworkProfile.OFFLINE -> ReelsAdaptivePlaybackPolicy(
                profile = profile,
                isLowMemoryDevice = isLowMemoryDevice,
                isPowerSaveMode = isPowerSaveMode,
                minBufferMs = 2_000,
                maxBufferMs = 8_000,
                bufferForPlaybackMs = 500,
                bufferForPlaybackAfterRebufferMs = 1_500,
                maxPreloadBytes = 0L,
                preloadAheadCount = 0,
                preloadPreviousEnabled = false,
                maxVideoWidth = 640,
                maxVideoHeight = 360,
                maxVideoBitrateBps = 750_000,
                targetQualityLabel = "360p",
                maxTransientRetries = 1
            )

            ReelsNetworkProfile.CELLULAR_POOR -> ReelsAdaptivePlaybackPolicy(
                profile = profile,
                isLowMemoryDevice = isLowMemoryDevice,
                isPowerSaveMode = isPowerSaveMode,
                minBufferMs = (4_000 * memoryFactor).toInt().coerceAtLeast(2_500),
                maxBufferMs = (12_000 * memoryFactor).toInt().coerceAtLeast(6_000),
                bufferForPlaybackMs = 1_200,
                bufferForPlaybackAfterRebufferMs = 2_500,
                maxPreloadBytes = 0L,
                preloadAheadCount = 0,
                preloadPreviousEnabled = false,
                maxVideoWidth = 426,
                maxVideoHeight = 240,
                maxVideoBitrateBps = 450_000,
                targetQualityLabel = "240p",
                maxTransientRetries = 2
            )

            ReelsNetworkProfile.CELLULAR_GOOD -> ReelsAdaptivePlaybackPolicy(
                profile = profile,
                isLowMemoryDevice = isLowMemoryDevice,
                isPowerSaveMode = isPowerSaveMode,
                minBufferMs = (3_500 * memoryFactor).toInt().coerceAtLeast(2_500),
                maxBufferMs = (15_000 * memoryFactor).toInt().coerceAtLeast(8_000),
                bufferForPlaybackMs = 900,
                bufferForPlaybackAfterRebufferMs = 1_800,
                maxPreloadBytes = if (allowPreloadBase && allowCellularPreload) 768L * 1024L else 0L,
                preloadAheadCount = if (allowPreloadBase && allowCellularPreload) 1 else 0,
                preloadPreviousEnabled = false,
                maxVideoWidth = if (isLowMemoryDevice) 854 else 1280,
                maxVideoHeight = if (isLowMemoryDevice) 480 else 720,
                maxVideoBitrateBps = if (isLowMemoryDevice) 1_200_000 else 2_500_000,
                targetQualityLabel = if (isLowMemoryDevice) "480p" else "720p",
                maxTransientRetries = 2
            )

            ReelsNetworkProfile.WIFI_METERED -> ReelsAdaptivePlaybackPolicy(
                profile = profile,
                isLowMemoryDevice = isLowMemoryDevice,
                isPowerSaveMode = isPowerSaveMode,
                minBufferMs = (3_500 * memoryFactor).toInt().coerceAtLeast(2_500),
                maxBufferMs = (16_000 * memoryFactor).toInt().coerceAtLeast(8_000),
                bufferForPlaybackMs = 800,
                bufferForPlaybackAfterRebufferMs = 1_600,
                maxPreloadBytes = if (allowPreloadBase && !wifiOnlyPreload) 512L * 1024L else 0L,
                preloadAheadCount = if (allowPreloadBase && !wifiOnlyPreload) 1 else 0,
                preloadPreviousEnabled = false,
                maxVideoWidth = 854,
                maxVideoHeight = 480,
                maxVideoBitrateBps = 1_500_000,
                targetQualityLabel = "480p",
                maxTransientRetries = 2
            )

            ReelsNetworkProfile.WIFI_FAST -> ReelsAdaptivePlaybackPolicy(
                profile = profile,
                isLowMemoryDevice = isLowMemoryDevice,
                isPowerSaveMode = isPowerSaveMode,
                minBufferMs = (3_000 * memoryFactor).toInt().coerceAtLeast(2_000),
                maxBufferMs = (20_000 * memoryFactor).toInt().coerceAtLeast(10_000),
                bufferForPlaybackMs = 600,
                bufferForPlaybackAfterRebufferMs = 1_400,
                maxPreloadBytes = if (allowPreloadBase) 2L * 1024L * 1024L else 0L,
                preloadAheadCount = if (allowPreloadBase) 1 else 0,
                preloadPreviousEnabled = allowPreloadBase,
                maxVideoWidth = if (isLowMemoryDevice) 1280 else 1920,
                maxVideoHeight = if (isLowMemoryDevice) 720 else 1080,
                maxVideoBitrateBps = if (isLowMemoryDevice) 2_500_000 else 5_000_000,
                targetQualityLabel = if (isLowMemoryDevice) "720p" else "1080p",
                maxTransientRetries = 2
            )
        }
    }

    /**
     * Bounded exponential backoff with jitter for transient playback retries.
     * Prevents infinite retry loops on offline/broken streams.
     */
    fun computeRetryBackoffMs(attempt: Int, jitterMs: Long = Random.nextLong(0L, 250L)): Long {
        val safeAttempt = attempt.coerceIn(0, 6)
        val exp = MIN_RETRY_DELAY_MS shl safeAttempt
        return min(MAX_RETRY_DELAY_MS, exp + jitterMs.coerceAtLeast(0L))
    }

    fun inspectProfile(context: Context): ReelsNetworkProfile {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching ReelsNetworkProfile.OFFLINE
            val active = cm.activeNetwork ?: return@runCatching ReelsNetworkProfile.OFFLINE
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching ReelsNetworkProfile.OFFLINE
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return@runCatching ReelsNetworkProfile.OFFLINE
            }
            val downKbps = caps.linkDownstreamBandwidthKbps
            val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            val isWifiOrEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

            when {
                isWifiOrEth && isUnmetered -> {
                    when {
                        downKbps in 1..1_500 -> ReelsNetworkProfile.CELLULAR_POOR
                        downKbps <= 0 -> ReelsNetworkProfile.WIFI_METERED
                        else -> ReelsNetworkProfile.WIFI_FAST
                    }
                }
                isWifiOrEth -> ReelsNetworkProfile.WIFI_METERED
                downKbps <= 0 || downKbps in 1..1_200 -> ReelsNetworkProfile.CELLULAR_POOR
                else -> ReelsNetworkProfile.CELLULAR_GOOD
            }
        }.getOrDefault(ReelsNetworkProfile.OFFLINE)
    }

    fun isLowMemoryDevice(context: Context): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return@runCatching false
            am.isLowRamDevice || am.memoryClass <= 128
        }.getOrDefault(false)
    }

    fun isPowerSaveMode(context: Context): Boolean {
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return@runCatching false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                pm.isPowerSaveMode
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun currentPolicy(context: Context, wifiOnlyPreload: Boolean): ReelsAdaptivePlaybackPolicy {
        return computePolicy(
            profile = inspectProfile(context),
            wifiOnlyPreload = wifiOnlyPreload,
            isLowMemoryDevice = isLowMemoryDevice(context),
            isPowerSaveMode = isPowerSaveMode(context)
        )
    }

    /**
     * Emits real-time network profile changes (e.g., Wi-Fi -> 4G, offline -> online).
     */
    fun observeProfile(context: Context): Flow<ReelsNetworkProfile> = callbackFlow {
        val appContext = context.applicationContext
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(ReelsNetworkProfile.OFFLINE)
            close()
            return@callbackFlow
        }
        trySend(inspectProfile(appContext))
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(inspectProfile(appContext))
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(inspectProfile(appContext))
            }

            override fun onLost(network: Network) {
                trySend(inspectProfile(appContext))
            }

            override fun onUnavailable() {
                trySend(ReelsNetworkProfile.OFFLINE)
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onFailure {
                trySend(inspectProfile(appContext))
            }
        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()
}
