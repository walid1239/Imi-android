package com.walid.chat.core.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.walid.chat.core.MediaUploadManager
import com.walid.chat.core.PickedMediaMetadata
import com.walid.chat.core.VideoQualityPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class TrimRange(
    val startMs: Long,
    val endMs: Long
)

data class VideoEncodingPlan(
    val targetWidthPx: Int,
    val targetHeightPx: Int,
    val targetVideoBitrateBps: Int,
    val targetAudioBitrateBps: Int,
    val targetFrameRateFps: Int,
    val shouldTranscode: Boolean,
    val shouldScale: Boolean,
    val needsHevcTranscode: Boolean,
    val preserveAudio: Boolean,
    val hasSufficientStorage: Boolean,
    val estimatedOutputBytes: Long,
    val reason: String
)

object ReelsVideoProcessor {
    const val MAX_TRANSCODE_MS = 360_000L
    const val ATTEMPT_TIMEOUT_MS = MAX_TRANSCODE_MS + 15_000L
    private const val MIN_TRIM_DURATION_MS = 1_000L
    const val REFERENCE_TARGET_FPS = 30
    const val REFERENCE_AUDIO_BITRATE_BPS = 128_000
    const val MIN_AUDIO_BITRATE_BPS = 96_000
    private const val PROCESSED_DIR_NAME = "imi_processed_reels"
    private const val THUMB_DIR_NAME = "imi_thumbnails"
    private const val DEFAULT_STALE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    fun validateTrimRange(
        startMs: Long,
        endMs: Long,
        totalDurationMs: Long
    ): TrimRange {
        val safeTotal = totalDurationMs.coerceAtLeast(0L)
        val clampedStart = startMs.coerceAtLeast(0L)
        if (safeTotal <= 0L) {
            val resolvedEnd = maxOf(endMs, clampedStart + MIN_TRIM_DURATION_MS)
            return TrimRange(clampedStart, resolvedEnd)
        }
        val minEnd = minOf(safeTotal, clampedStart + MIN_TRIM_DURATION_MS)
        val clampedEnd = endMs.coerceIn(minEnd, safeTotal)
        val finalStart = if (clampedEnd - clampedStart < MIN_TRIM_DURATION_MS && safeTotal >= MIN_TRIM_DURATION_MS) {
            (clampedEnd - MIN_TRIM_DURATION_MS).coerceAtLeast(0L)
        } else {
            clampedStart.coerceAtMost(clampedEnd)
        }
        return TrimRange(finalStart, clampedEnd)
    }

    /**
     * Pure planner implementing YouTube/TikTok-aligned reference settings:
     * - MP4 / H.264 AVC / AAC-LC (96-128 kbps) / 30 FPS max
     * - Never upscales low-resolution input
     * - Preserves orientation (9:16 portrait vs 16:9 landscape)
     * - Skips unnecessary re-encoding when input is already compliant and untrimmed
     * - Transcodes HEVC/H.265 to H.264 for broad API 26-35 & Web playback compatibility
     */
    fun planVideoEncoding(
        metadata: PickedMediaMetadata,
        qualityPreset: VideoQualityPreset,
        hasTrim: Boolean,
        availableFreeBytes: Long? = null,
        maxOutputBytes: Long = MediaUploadManager.MAX_VIDEO_BYTES
    ): VideoEncodingPlan {
        val rotated = metadata.rotationDegrees == 90 || metadata.rotationDegrees == 270
        val displayW = if (rotated) metadata.heightPx else metadata.widthPx
        val displayH = if (rotated) metadata.widthPx else metadata.heightPx

        val presetShortEdge = qualityPreset.maxHeightPx
        val presetLongEdge = when (qualityPreset) {
            VideoQualityPreset.P480 -> 854
            VideoQualityPreset.P720 -> 1280
            VideoQualityPreset.P1080 -> 1920
        }
        val presetBitrate = when (qualityPreset) {
            VideoQualityPreset.P480 -> 950_000
            VideoQualityPreset.P720 -> 1_600_000 // Reference 1.2-2.0 Mbps
            VideoQualityPreset.P1080 -> 2_400_000
        }

        val (targetW, targetH, shouldScale) = computeTargetDimensions(
            displayWidth = displayW,
            displayHeight = displayH,
            maxShortEdge = presetShortEdge,
            maxLongEdge = presetLongEdge
        )

        val videoCodec = metadata.videoCodec?.lowercase(Locale.US).orEmpty()
        val audioCodec = metadata.audioCodec?.lowercase(Locale.US).orEmpty()
        val mime = metadata.mimeType.lowercase(Locale.US)
        val isMp4Container = mime == "video/mp4" || mime.isBlank() && metadata.displayName.lowercase(Locale.US).endsWith(".mp4")
        val isAvc = videoCodec == MediaFormat.MIMETYPE_VIDEO_AVC
        val isHevc = videoCodec == MediaFormat.MIMETYPE_VIDEO_HEVC
        val isAudioCompliant = !metadata.hasAudio || audioCodec == MediaFormat.MIMETYPE_AUDIO_AAC || audioCodec.isBlank()
        val targetFps = if (metadata.frameRateFps > REFERENCE_TARGET_FPS + 1f) {
            REFERENCE_TARGET_FPS
        } else {
            metadata.frameRateFps.roundToInt().coerceIn(0, REFERENCE_TARGET_FPS).takeIf { it > 0 } ?: REFERENCE_TARGET_FPS
        }
        val fpsTooHigh = metadata.frameRateFps > REFERENCE_TARGET_FPS + 2f
        val bitrateTooHigh = metadata.bitrateBps > (presetBitrate * 1.45).toLong()
        val sizeTooLarge = metadata.sizeBytes > maxOutputBytes

        val targetVideoBitrate = if (metadata.bitrateBps in 100_000L until presetBitrate.toLong()) {
            metadata.bitrateBps.toInt()
        } else {
            presetBitrate
        }
        val targetAudioBitrate = if (metadata.hasAudio) REFERENCE_AUDIO_BITRATE_BPS.coerceAtLeast(MIN_AUDIO_BITRATE_BPS) else 0

        val alreadyCompliant = isMp4Container &&
            isAvc &&
            isAudioCompliant &&
            !hasTrim &&
            !shouldScale &&
            !fpsTooHigh &&
            !bitrateTooHigh &&
            !sizeTooLarge &&
            metadata.sizeBytes > 0L

        val needsHevcTranscode = isHevc
        val shouldTranscode = !alreadyCompliant
        val durationSec = ((metadata.durationMillis ?: 0L).coerceAtLeast(1_000L)) / 1000.0
        val estimatedBytes = if (shouldTranscode) {
            val est = (((targetVideoBitrate + targetAudioBitrate) / 8.0) * durationSec * 1.12).toLong()
            est.coerceIn(metadata.sizeBytes.coerceAtLeast(64L * 1024L).coerceAtMost(maxOutputBytes), maxOutputBytes)
        } else {
            metadata.sizeBytes.coerceAtLeast(0L)
        }
        val hasSufficientStorage = availableFreeBytes == null ||
            availableFreeBytes >= estimatedBytes + MediaUploadManager.MIN_FREE_STORAGE_BUFFER_BYTES

        val reason = when {
            !hasSufficientStorage -> "insufficient_storage"
            !shouldTranscode -> "passthrough_compliant_h264"
            hasTrim -> "trim_requested"
            needsHevcTranscode -> "hevc_to_h264_compat"
            shouldScale -> "downscale_to_${targetW}x${targetH}"
            bitrateTooHigh -> "bitrate_optimize"
            fpsTooHigh -> "fps_cap_30"
            sizeTooLarge -> "size_limit_optimize"
            !isMp4Container -> "remux_to_mp4"
            !isAudioCompliant -> "audio_to_aac"
            else -> "normalize_h264_mp4"
        }

        return VideoEncodingPlan(
            targetWidthPx = targetW,
            targetHeightPx = targetH,
            targetVideoBitrateBps = targetVideoBitrate,
            targetAudioBitrateBps = targetAudioBitrate,
            targetFrameRateFps = targetFps,
            shouldTranscode = shouldTranscode,
            shouldScale = shouldScale,
            needsHevcTranscode = needsHevcTranscode,
            preserveAudio = metadata.hasAudio,
            hasSufficientStorage = hasSufficientStorage,
            estimatedOutputBytes = estimatedBytes,
            reason = reason
        )
    }

    internal fun computeTargetDimensions(
        displayWidth: Int,
        displayHeight: Int,
        maxShortEdge: Int,
        maxLongEdge: Int
    ): Triple<Int, Int, Boolean> {
        if (displayWidth <= 0 || displayHeight <= 0) {
            return Triple(maxShortEdge, maxLongEdge, true)
        }
        val isPortraitOrSquare = displayHeight >= displayWidth
        val sourceShort = minOf(displayWidth, displayHeight)
        val sourceLong = maxOf(displayWidth, displayHeight)
        // Never upscale low-resolution videos
        if (sourceShort <= maxShortEdge && sourceLong <= maxLongEdge) {
            return Triple(makeEven(displayWidth), makeEven(displayHeight), false)
        }
        val scale = minOf(
            maxShortEdge.toDouble() / sourceShort.toDouble(),
            maxLongEdge.toDouble() / sourceLong.toDouble()
        ).coerceAtMost(1.0)
        val scaledW = makeEven((displayWidth * scale).roundToInt())
        val scaledH = makeEven((displayHeight * scale).roundToInt())
        // Double-check orientation preservation
        val finalW = if (isPortraitOrSquare && scaledW > scaledH) scaledH else scaledW
        val finalH = if (isPortraitOrSquare && scaledW > scaledH) scaledW else scaledH
        return Triple(finalW.coerceAtLeast(16), finalH.coerceAtLeast(16), true)
    }

    private fun makeEven(value: Int): Int {
        val safe = value.coerceAtLeast(2)
        return if (safe % 2 == 0) safe else safe - 1
    }

    suspend fun extractCoverThumbnail(
        context: Context,
        videoUri: Uri,
        positionMs: Long = 500L
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(appContext, videoUri)
                val frame = retriever.getFrameAtTime(
                    positionMs.coerceAtLeast(0L) * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                ) ?: retriever.frameAtTime
                    ?: throw IllegalStateException("Could not extract cover frame from video.")

                val dir = File(appContext.cacheDir, THUMB_DIR_NAME).apply {
                    if (!exists()) mkdirs()
                }
                val outFile = File(dir, "thumb_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outFile).use { stream ->
                    frame.compress(Bitmap.CompressFormat.JPEG, 86, stream)
                }
                frame.recycle()
                outFile
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun processVideoForUpload(
        context: Context,
        inputUri: Uri,
        trimStartMs: Long,
        trimEndMs: Long,
        totalDurationMs: Long,
        qualityPreset: VideoQualityPreset,
        sourceMetadata: PickedMediaMetadata? = null,
        maxOutputBytes: Long = MediaUploadManager.MAX_VIDEO_BYTES,
        onProgress: ((Float) -> Unit)? = null
    ): Result<File> {
        val appContext = context.applicationContext
        val range = validateTrimRange(trimStartMs, trimEndMs, totalDurationMs)
        val hasTrim = totalDurationMs > 0L && (range.startMs > 250L || range.endMs < totalDurationMs - 250L)

        val outDir = withContext(Dispatchers.IO) {
            File(appContext.cacheDir, PROCESSED_DIR_NAME).apply {
                if (!exists()) mkdirs()
            }
        }
        val availableFreeBytes = runCatching { StatFs(outDir.absolutePath).availableBytes }.getOrNull()
        val plan = sourceMetadata?.let {
            planVideoEncoding(
                metadata = it,
                qualityPreset = qualityPreset,
                hasTrim = hasTrim,
                availableFreeBytes = availableFreeBytes,
                maxOutputBytes = maxOutputBytes
            )
        }
        if (plan != null && !plan.hasSufficientStorage) {
            return Result.failure(IllegalStateException("INSUFFICIENT_STORAGE"))
        }

        // Smart passthrough: skip unnecessary re-encoding for already-compliant untrimmed H.264 MP4
        if (plan != null && !plan.shouldTranscode) {
            onProgress?.invoke(0.5f)
            val copied = copyOriginalToTempFileIfWithinLimit(appContext, inputUri, maxOutputBytes)
            if (copied.isSuccess) {
                onProgress?.invoke(1.0f)
                return copied
            }
        }

        val outFile = File(outDir, "reel_${qualityPreset.maxHeightPx}_${System.currentTimeMillis()}.mp4")
        val mediaItemBuilder = MediaItem.Builder().setUri(inputUri)
        if (hasTrim) {
            mediaItemBuilder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(range.startMs)
                    .setEndPositionMs(range.endMs)
                    .build()
            )
        }
        val videoEffects: List<Effect> = when {
            plan != null && !plan.shouldScale -> emptyList()
            plan != null && plan.targetWidthPx > 0 && plan.targetHeightPx > 0 -> listOf(
                Presentation.createForWidthAndHeight(
                    plan.targetWidthPx,
                    plan.targetHeightPx,
                    Presentation.LAYOUT_SCALE_TO_FIT
                )
            )
            else -> listOf(Presentation.createForHeight(qualityPreset.maxHeightPx))
        }
        val editedMediaItem = EditedMediaItem.Builder(mediaItemBuilder.build())
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val targetVideoBitrate = plan?.targetVideoBitrateBps ?: when (qualityPreset) {
            VideoQualityPreset.P480 -> 950_000
            VideoQualityPreset.P720 -> 1_600_000
            VideoQualityPreset.P1080 -> 2_400_000
        }
        val encoderFactoryBuilder = DefaultEncoderFactory.Builder(appContext)
            .setEnableFallback(true) // Prefer hardware encoder, safely fall back to software if unstable
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(targetVideoBitrate)
                    .build()
            )
        if (plan == null || plan.preserveAudio) {
            encoderFactoryBuilder.setRequestedAudioEncoderSettings(
                AudioEncoderSettings.Builder()
                    .setBitrate(REFERENCE_AUDIO_BITRATE_BPS)
                    .build()
            )
        }
        val encoderFactory = encoderFactoryBuilder.build()

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                var progressJob: Job? = null
                val progressHolder = ProgressHolder()
                val transformer = Transformer.Builder(appContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            progressJob?.cancel()
                            onProgress?.invoke(1.0f)
                            if (cont.isActive) {
                                cont.resume(Result.success(outFile))
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            progressJob?.cancel()
                            runCatching { if (outFile.exists()) outFile.delete() }
                            if (cont.isActive) {
                                cont.resume(Result.failure(exportException))
                            }
                        }
                    })
                    .build()

                cont.invokeOnCancellation {
                    progressJob?.cancel()
                    runCatching { transformer.cancel() }
                    runCatching { if (outFile.exists()) outFile.delete() }
                }

                runCatching {
                    transformer.start(editedMediaItem, outFile.absolutePath)
                    val scope = kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate
                    )
                    progressJob = scope.launch {
                        val startedAtMs = android.os.SystemClock.elapsedRealtime()
                        val watchdog = ReelsTranscodeWatchdog(startedAtMs = startedAtMs)
                        while (isActive && cont.isActive) {
                            val state = runCatching { transformer.getProgress(progressHolder) }
                                .getOrDefault(Transformer.PROGRESS_STATE_NOT_STARTED)
                            val nowMs = android.os.SystemClock.elapsedRealtime()
                            val reportedProgress = if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                val p = progressHolder.progress.coerceIn(0, 99)
                                onProgress?.invoke(p / 100f)
                                p
                            } else {
                                null
                            }
                            val currentOutputBytes = runCatching {
                                if (outFile.exists()) outFile.length() else 0L
                            }.getOrDefault(0L)
                            val timedOut = watchdog.evaluateAndCheckTimeout(
                                nowMs = nowMs,
                                reportedProgress = reportedProgress,
                                outputBytes = currentOutputBytes
                            )
                            if (timedOut) {
                                runCatching { transformer.cancel() }
                                runCatching { if (outFile.exists()) outFile.delete() }
                                if (cont.isActive) {
                                    cont.resume(Result.failure(IllegalStateException("TRANSFORMER_STALL_TIMEOUT")))
                                }
                                break
                            }
                            delay(250L)
                        }
                    }
                }.onFailure { err ->
                    progressJob?.cancel()
                    runCatching { if (outFile.exists()) outFile.delete() }
                    if (cont.isActive) {
                        cont.resume(Result.failure(err))
                    }
                }
            }
        }
    }

    suspend fun copyOriginalToTempFileIfWithinLimit(
        context: Context,
        inputUri: Uri,
        maxBytes: Long
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val outDir = File(appContext.cacheDir, PROCESSED_DIR_NAME).apply {
                if (!exists()) mkdirs()
            }
            val outFile = File(outDir, "reel_raw_${System.currentTimeMillis()}.mp4")
            try {
                val input = appContext.contentResolver.openInputStream(inputUri)
                    ?: throw IllegalStateException("تعذر فتح ملف الفيديو للقراءة.")
                var total = 0L
                input.use { stream ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                throw IllegalArgumentException("حجم الفيديو يتجاوز الحد المسموح.")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (total <= 0L) {
                    throw IllegalStateException("ملف الفيديو فارغ.")
                }
                outFile
            } catch (e: Throwable) {
                runCatching { if (outFile.exists()) outFile.delete() }
                throw e
            }
        }
    }

    fun cleanupStaleTempFiles(
        context: Context,
        maxAgeMs: Long = DEFAULT_STALE_MAX_AGE_MS,
        keepPaths: Set<String> = emptySet()
    ): Int {
        val now = System.currentTimeMillis()
        var deleted = 0
        for (dirName in listOf(PROCESSED_DIR_NAME, THUMB_DIR_NAME)) {
            val dir = File(context.applicationContext.cacheDir, dirName)
            if (!dir.exists()) continue
            dir.listFiles()?.forEach { file ->
                if (file.absolutePath in keepPaths) return@forEach
                if (now - file.lastModified() >= maxAgeMs) {
                    if (runCatching { file.delete() }.getOrDefault(false)) deleted += 1
                }
            }
        }
        return deleted
    }
}

internal class ReelsTranscodeWatchdog(
    private val startedAtMs: Long,
    private val startupStallLimitMs: Long = 60_000L,
    private val activeStallLimitMs: Long = 75_000L,
    private val maxWallClockMs: Long = ReelsVideoProcessor.MAX_TRANSCODE_MS
) {
    private var lastProgressValue: Int = -1
    private var lastOutputBytes: Long = 0L
    private var lastAdvanceMs: Long = startedAtMs

    /**
     * Evaluates whether a transcode has genuinely stalled or exceeded its wall-clock cap.
     * Resets the idle stall timer whenever EITHER reported progress advances OR output file bytes grow,
     * so slow healthy transcodes are not falsely aborted as R06-TIMEOUT.
     */
    fun evaluateAndCheckTimeout(
        nowMs: Long,
        reportedProgress: Int?,
        outputBytes: Long
    ): Boolean {
        val safeNow = maxOf(nowMs, startedAtMs)
        var advanced = false
        if (reportedProgress != null && reportedProgress > lastProgressValue) {
            lastProgressValue = reportedProgress
            advanced = true
        }
        val safeBytes = maxOf(outputBytes, 0L)
        if (safeBytes > lastOutputBytes) {
            lastOutputBytes = safeBytes
            advanced = true
        }
        if (advanced) {
            lastAdvanceMs = safeNow
        }
        val stallLimitMs = if (lastProgressValue <= 15) startupStallLimitMs else activeStallLimitMs
        val stalled = (safeNow - lastAdvanceMs) >= stallLimitMs
        val exceededWallCap = (safeNow - startedAtMs) >= maxWallClockMs
        return stalled || exceededWallCap
    }
}
