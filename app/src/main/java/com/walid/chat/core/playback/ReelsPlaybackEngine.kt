package com.walid.chat.core.playback

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.walid.chat.core.media.ReelsVideoCache
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Privacy-safe playback telemetry snapshot for Phase 2.4 verification.
 * Contains ONLY aggregate counters/timings — never media URLs, tokens, or user IDs.
 */
data class ReelsPlaybackTelemetry(
    val lastTimeToFirstFrameMs: Long,
    val rebufferCount: Int,
    val totalRebufferMs: Long,
    val droppedFrames: Long,
    val errorCount: Int,
    val decoderRecoveryCount: Int,
    val transientRetryCount: Int,
    val activePlayerReuses: Int
)

sealed class ReelsPlaybackErrorKind {
    data object TransientNetwork : ReelsPlaybackErrorKind()
    data object Decoder : ReelsPlaybackErrorKind()
    data object SourceOrFormat : ReelsPlaybackErrorKind()
    data object Unknown : ReelsPlaybackErrorKind()
}

/**
 * Dedicated Playback Engine for IMI Reels (Phase 2.4).
 *
 * Guarantees:
 * - Single reused ExoPlayer instance across the entire vertical feed (zero per-item players).
 * - Adaptive LoadControl & DefaultTrackSelector tuned by ReelsNetworkEngine.
 * - Real Android Audio Focus (USAGE_MEDIA, handleAudioFocus = true) + becoming-noisy handling.
 * - Safe lifecycle pause/resume: respects userPaused so returning from a call or background
 *   never blasts audio unexpectedly.
 * - Decoder & transient network error classification with bounded retries.
 * - Monotonic activation token to ignore stale callbacks during rapid swiping.
 * - Dynamic aspect ratio flag (isLandscape) so landscape videos aren't violently cropped.
 */
@OptIn(UnstableApi::class)
class ReelsPlaybackEngine(
    context: Context,
    initialPolicy: ReelsAdaptivePlaybackPolicy,
    private val onBufferingChanged: (Boolean) -> Unit = {},
    private val onFirstFrameRendered: (Long) -> Unit = {},
    private val onVideoAspectChanged: (isLandscape: Boolean) -> Unit = {},
    private val onTerminalError: (reelId: String, kind: ReelsPlaybackErrorKind) -> Unit = { _, _ -> },
    private val onRetryScheduled: (reelId: String, delayMs: Long) -> Unit = { _, _ -> }
) {
    private val appContext = context.applicationContext
    private var currentPolicy: ReelsAdaptivePlaybackPolicy = initialPolicy

    private val trackSelector = DefaultTrackSelector(appContext).apply {
        setParameters(
            buildUponParameters()
                .setMaxVideoSize(initialPolicy.maxVideoWidth, initialPolicy.maxVideoHeight)
                .setMaxVideoBitrate(initialPolicy.maxVideoBitrateBps)
                .setForceLowestBitrate(false)
                .setExceedVideoConstraintsIfNecessary(true)
        )
    }

    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            initialPolicy.minBufferMs,
            initialPolicy.maxBufferMs,
            initialPolicy.bufferForPlaybackMs,
            initialPolicy.bufferForPlaybackAfterRebufferMs
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    private val renderersFactory = DefaultRenderersFactory(appContext)
        .setEnableDecoderFallback(true)

    val player: ExoPlayer = try {
        ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(ReelsVideoCache.getDataSourceFactory(appContext))
            )
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
            }
    } catch (e: Throwable) {
        android.util.Log.e("ReelsPlaybackEngine", "Fallback standard ExoPlayer", e)
        ExoPlayer.Builder(appContext).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    }

    @Volatile
    private var isReleased: Boolean = false

    fun isReleased(): Boolean = isReleased

    @Volatile
    private var activeReelId: String? = null

    @Volatile
    private var activeUrl: String? = null

    @Volatile
    private var activationToken: Long = 0L

    @Volatile
    private var userPaused: Boolean = false

    @Volatile
    private var systemPaused: Boolean = false

    @Volatile
    private var prepareStartedAtMs: Long = 0L

    @Volatile
    private var bufferingStartedAtMs: Long = 0L

    private val lastTtffMs = AtomicLong(0L)
    private val rebufferCount = AtomicInteger(0)
    private val totalRebufferMs = AtomicLong(0L)
    private val droppedFrames = AtomicLong(0L)
    private val errorCount = AtomicInteger(0)
    private val decoderRecoveryCount = AtomicInteger(0)
    private val transientRetryCount = AtomicInteger(0)
    private val activePlayerReuses = AtomicInteger(0)

    private var perReelRetryAttempts = 0
    private var perReelDecoderRecoveryDone = false

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isReleased) return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (activeReelId == null) return
                    if (bufferingStartedAtMs == 0L && prepareStartedAtMs > 0L) {
                        bufferingStartedAtMs = SystemClock.elapsedRealtime()
                    }
                    onBufferingChanged(true)
                }

                Player.STATE_READY -> {
                    if (bufferingStartedAtMs > 0L) {
                        val delta = (SystemClock.elapsedRealtime() - bufferingStartedAtMs).coerceAtLeast(0L)
                        if (lastTtffMs.get() > 0L) {
                            rebufferCount.incrementAndGet()
                            totalRebufferMs.addAndGet(delta)
                        }
                        bufferingStartedAtMs = 0L
                    }
                    onBufferingChanged(false)
                }

                Player.STATE_ENDED, Player.STATE_IDLE -> {
                    bufferingStartedAtMs = 0L
                    onBufferingChanged(false)
                }
            }
        }

        override fun onRenderedFirstFrame() {
            if (isReleased || activeReelId == null) return
            val ttff = if (prepareStartedAtMs > 0L) {
                (SystemClock.elapsedRealtime() - prepareStartedAtMs).coerceAtLeast(0L)
            } else {
                0L
            }
            if (ttff > 0L) {
                lastTtffMs.set(ttff)
            }
            bufferingStartedAtMs = 0L
            onBufferingChanged(false)
            onFirstFrameRendered(ttff)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (isReleased || activeReelId == null) return
            if (videoSize.width > 0 && videoSize.height > 0) {
                onVideoAspectChanged(videoSize.width > videoSize.height)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isReleased) return
            bufferingStartedAtMs = 0L
            onBufferingChanged(false)
            errorCount.incrementAndGet()
            val reelId = activeReelId ?: return
            val kind = classifyError(error.errorCode)
            when (kind) {
                ReelsPlaybackErrorKind.Decoder -> {
                    if (!perReelDecoderRecoveryDone) {
                        perReelDecoderRecoveryDone = true
                        decoderRecoveryCount.incrementAndGet()
                        runCatching {
                            player.clearVideoSurface()
                            player.prepare()
                            player.playWhenReady = !userPaused && !systemPaused
                        }.onFailure {
                            onTerminalError(reelId, kind)
                        }
                    } else {
                        onTerminalError(reelId, kind)
                    }
                }

                ReelsPlaybackErrorKind.TransientNetwork -> {
                    if (perReelRetryAttempts < currentPolicy.maxTransientRetries && !systemPaused) {
                        val delayMs = ReelsNetworkEngine.computeRetryBackoffMs(perReelRetryAttempts)
                        perReelRetryAttempts++
                        transientRetryCount.incrementAndGet()
                        onRetryScheduled(reelId, delayMs)
                    } else {
                        onTerminalError(reelId, kind)
                    }
                }

                ReelsPlaybackErrorKind.SourceOrFormat, ReelsPlaybackErrorKind.Unknown -> {
                    // Remove potentially corrupt cached bytes so manual retry re-fetches cleanly.
                    activeUrl?.let { ReelsVideoCache.evictKey(appContext, it) }
                    onTerminalError(reelId, kind)
                }
            }
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long
        ) {
            if (droppedFrames > 0) {
                this@ReelsPlaybackEngine.droppedFrames.addAndGet(droppedFrames.toLong())
            }
        }
    }

    init {
        player.addListener(playerListener)
        player.addAnalyticsListener(analyticsListener)
    }

    /**
     * Dynamically adjusts TrackSelector constraints when network profile changes (e.g., Wi-Fi -> 4G).
     */
    fun updateNetworkPolicy(policy: ReelsAdaptivePlaybackPolicy) {
        currentPolicy = policy
        runCatching {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .setMaxVideoSize(policy.maxVideoWidth, policy.maxVideoHeight)
                    .setMaxVideoBitrate(policy.maxVideoBitrateBps)
            )
        }
    }

    /**
     * Begins playback of the settled active reel, immediately halting any prior reel.
     * Returns the monotonic activation token so async callers can drop stale responses.
     */
    fun nextActivationToken(): Long = ++activationToken

    fun isTokenCurrent(token: Long): Boolean = token == activationToken

    fun playReel(reelId: String, url: String, token: Long, isRetry: Boolean = false) {
        if (isReleased) return
        if (!isTokenCurrent(token)) return
        val sameSource = activeReelId == reelId && activeUrl == url && !isRetry
        if (sameSource) {
            if (!userPaused && !systemPaused) {
                runCatching { player.playWhenReady = true }
            }
            return
        }
        val isNewReel = activeReelId != reelId
        if (activeReelId != null && isNewReel) {
            activePlayerReuses.incrementAndGet()
        }
        activeReelId = reelId
        activeUrl = url
        if (!isRetry || isNewReel) {
            perReelRetryAttempts = 0
            perReelDecoderRecoveryDone = false
        }
        userPaused = false
        prepareStartedAtMs = SystemClock.elapsedRealtime()
        bufferingStartedAtMs = 0L
        onBufferingChanged(true)
        runCatching {
            player.setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            player.prepare()
            player.playWhenReady = !systemPaused
        }
    }

    fun stopCurrent() {
        if (isReleased) return
        ++activationToken
        activeReelId = null
        activeUrl = null
        bufferingStartedAtMs = 0L
        onBufferingChanged(false)
        runCatching {
            player.stop()
            player.clearMediaItems()
        }
    }

    fun setMuted(muted: Boolean) {
        if (isReleased) return
        runCatching {
            player.volume = if (muted) 0f else 1f
        }
    }

    fun toggleUserPause(): Boolean {
        if (isReleased) return userPaused
        userPaused = !userPaused
        runCatching {
            player.playWhenReady = !userPaused && !systemPaused
        }
        return userPaused
    }

    fun isUserPaused(): Boolean = userPaused

    /**
     * Pauses playback for lifecycle loss (app switch, tab leave, screen off, incoming call).
     */
    fun pauseForSystemEvent() {
        if (isReleased) return
        systemPaused = true
        runCatching {
            player.playWhenReady = false
        }
    }

    /**
     * Resumes playback when returning to the screen, strictly honoring prior user pause choice.
     */
    fun resumeFromSystemEvent() {
        if (isReleased) return
        systemPaused = false
        if (activeReelId != null && !userPaused) {
            runCatching {
                player.playWhenReady = true
            }
        }
    }

    fun durationMs(): Long {
        if (isReleased) return 0L
        return runCatching { player.duration.takeIf { it > 0L } ?: 0L }.getOrDefault(0L)
    }

    fun snapshotTelemetry(): ReelsPlaybackTelemetry = ReelsPlaybackTelemetry(
        lastTimeToFirstFrameMs = lastTtffMs.get(),
        rebufferCount = rebufferCount.get(),
        totalRebufferMs = totalRebufferMs.get(),
        droppedFrames = droppedFrames.get(),
        errorCount = errorCount.get(),
        decoderRecoveryCount = decoderRecoveryCount.get(),
        transientRetryCount = transientRetryCount.get(),
        activePlayerReuses = activePlayerReuses.get()
    )

    fun release() {
        if (isReleased) return
        isReleased = true
        ++activationToken
        runCatching {
            player.removeListener(playerListener)
            player.removeAnalyticsListener(analyticsListener)
            player.clearVideoSurface()
            player.stop()
            player.clearMediaItems()
            player.release()
        }
    }

    companion object {
        fun classifyError(errorCode: Int): ReelsPlaybackErrorKind = when (errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                ReelsPlaybackErrorKind.Decoder

            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
                ReelsPlaybackErrorKind.TransientNetwork

            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                ReelsPlaybackErrorKind.SourceOrFormat

            else -> ReelsPlaybackErrorKind.Unknown
        }
    }
}
