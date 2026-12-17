package com.walid.chat.core.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.walid.chat.core.VideoQualityPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

data class TrimRange(
    val startMs: Long,
    val endMs: Long
)

object ReelsVideoProcessor {
    private const val MIN_TRIM_DURATION_MS = 1_000L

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

                val dir = File(appContext.cacheDir, "imi_thumbnails").apply {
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
        qualityPreset: VideoQualityPreset
    ): Result<File> {
        val appContext = context.applicationContext
        val range = validateTrimRange(trimStartMs, trimEndMs, totalDurationMs)
        val hasTrim = totalDurationMs > 0L && (range.startMs > 250L || range.endMs < totalDurationMs - 250L)

        val outDir = withContext(Dispatchers.IO) {
            File(appContext.cacheDir, "imi_processed_reels").apply {
                if (!exists()) mkdirs()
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
        val videoEffects: List<Effect> = listOf(
            Presentation.createForHeight(qualityPreset.maxHeightPx)
        )
        val editedMediaItem = EditedMediaItem.Builder(mediaItemBuilder.build())
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val targetBitrate = when (qualityPreset) {
            VideoQualityPreset.P480 -> 950_000
            VideoQualityPreset.P720 -> 1_600_000
            VideoQualityPreset.P1080 -> 2_400_000
        }
        val encoderFactory = androidx.media3.transformer.DefaultEncoderFactory.Builder(appContext)
            .setRequestedVideoEncoderSettings(
                androidx.media3.transformer.VideoEncoderSettings.Builder()
                    .setBitrate(targetBitrate)
                    .build()
            )
            .build()

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val transformer = Transformer.Builder(appContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) {
                                cont.resume(Result.success(outFile))
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            runCatching { if (outFile.exists()) outFile.delete() }
                            if (cont.isActive) {
                                cont.resume(Result.failure(exportException))
                            }
                        }
                    })
                    .build()

                cont.invokeOnCancellation {
                    runCatching { transformer.cancel() }
                    runCatching { if (outFile.exists()) outFile.delete() }
                }

                runCatching {
                    transformer.start(editedMediaItem, outFile.absolutePath)
                }.onFailure { err ->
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
            val outDir = File(appContext.cacheDir, "imi_processed_reels").apply {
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
}
