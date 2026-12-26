package com.walid.chat.core

import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class MediaKind {
    IMAGE,
    VIDEO
}

enum class MediaValidationError {
    UNREADABLE_URI,
    INVALID_MIME,
    TOO_LARGE,
    OFFLINE,
    INVALID_DURATION,
    CORRUPT_MEDIA,
    UNSUPPORTED_CODEC,
    INSUFFICIENT_STORAGE
}

data class PickedMediaMetadata(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMillis: Long? = null,
    val kind: MediaKind,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val rotationDegrees: Int = 0,
    val frameRateFps: Float = 0f,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val hasAudio: Boolean = false,
    val bitrateBps: Long = 0L,
    val isCloudSource: Boolean = false,
    val isCorrupted: Boolean = false,
    val hasVideoTrack: Boolean = true
)

sealed interface MediaUploadUiState {
    data object Idle : MediaUploadUiState
    data object Validating : MediaUploadUiState
    data class PreviewReady(val metadata: PickedMediaMetadata) : MediaUploadUiState
    data class Uploading(
        val metadata: PickedMediaMetadata,
        val progress: Float,
        val stageLabel: String = "",
        val confirmedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val uploadId: String? = null
    ) : MediaUploadUiState
    data class BlockedBySpark(val metadata: PickedMediaMetadata, val reason: String) : MediaUploadUiState
    data class Error(
        val metadata: PickedMediaMetadata?,
        val error: MediaValidationError,
        val message: String
    ) : MediaUploadUiState

    data class Success(val metadata: PickedMediaMetadata, val message: String) : MediaUploadUiState
}

object MediaUploadManager {
    const val MAX_IMAGE_BYTES: Long = 5L * 1024L * 1024L
    const val MAX_VIDEO_BYTES: Long = 100L * 1024L * 1024L
    const val MAX_REEL_DURATION_MS: Long = 180_000L
    const val MIN_REEL_DURATION_MS: Long = 500L
    const val MIN_FREE_STORAGE_BUFFER_BYTES: Long = 20L * 1024L * 1024L

    val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
    val ALLOWED_VIDEO_MIMES = setOf("video/mp4", "video/webm", "video/quicktime", "video/3gpp", "video/x-matroska")
    val SUPPORTED_INPUT_VIDEO_CODECS = setOf(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaFormat.MIMETYPE_VIDEO_HEVC,
        MediaFormat.MIMETYPE_VIDEO_VP8,
        MediaFormat.MIMETYPE_VIDEO_VP9,
        MediaFormat.MIMETYPE_VIDEO_MPEG4,
        MediaFormat.MIMETYPE_VIDEO_H263
    )

    fun tryPersistReadPermission(context: Context, uri: Uri): Boolean {
        if (uri.scheme != "content") return true
        return runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        }.getOrDefault(false)
    }

    fun isCloudBackedUri(uri: Uri): Boolean {
        val auth = uri.authority?.lowercase(Locale.US).orEmpty()
        return auth.contains("docs.google") ||
            auth.contains("apps.docs") ||
            auth.contains("drive") ||
            auth.contains("cloud") ||
            auth.contains("dropbox") ||
            auth.contains("onedrive") ||
            auth.contains("photos")
    }

    fun hasSufficientTempStorage(directory: File, requiredBytes: Long): Boolean = runCatching {
        if (!directory.exists()) directory.mkdirs()
        val stat = StatFs(directory.absolutePath)
        stat.availableBytes >= requiredBytes.coerceAtLeast(0L) + MIN_FREE_STORAGE_BUFFER_BYTES
    }.getOrDefault(true)

    suspend fun inspectUri(
        context: Context,
        uri: Uri,
        expectedKind: MediaKind
    ): Result<PickedMediaMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            var displayName = uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
            var sizeBytes = -1L

            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        val queriedName = cursor.getString(nameIdx)?.trim().orEmpty()
                        if (queriedName.isNotEmpty()) displayName = queriedName
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

            if (sizeBytes <= 0L) {
                runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        if (afd.length > 0L) sizeBytes = afd.length
                    }
                }
            }

            if (sizeBytes <= 0L) {
                resolver.openInputStream(uri)?.use { stream ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_VIDEO_BYTES + 1L) break
                    }
                    if (total > 0L) sizeBytes = total
                }
            }

            val rawMime = resolver.getType(uri)?.lowercase(Locale.US)?.trim().orEmpty()
            val resolvedMime = rawMime.ifBlank { inferMimeFromName(displayName, expectedKind) }

            val cloudSource = isCloudBackedUri(uri)
            val inspectedVideo = if (expectedKind == MediaKind.VIDEO) {
                inspectVideoDetails(context, uri)
            } else {
                null
            }

            val finalName = displayName.ifBlank {
                if (expectedKind == MediaKind.IMAGE) "image.jpg" else "video.mp4"
            }

            PickedMediaMetadata(
                uriString = uri.toString(),
                displayName = finalName,
                mimeType = resolvedMime,
                sizeBytes = sizeBytes.coerceAtLeast(0L),
                durationMillis = inspectedVideo?.durationMillis,
                kind = expectedKind,
                widthPx = inspectedVideo?.widthPx ?: 0,
                heightPx = inspectedVideo?.heightPx ?: 0,
                rotationDegrees = inspectedVideo?.rotationDegrees ?: 0,
                frameRateFps = inspectedVideo?.frameRateFps ?: 0f,
                videoCodec = inspectedVideo?.videoCodec,
                audioCodec = inspectedVideo?.audioCodec,
                hasAudio = inspectedVideo?.hasAudio ?: false,
                bitrateBps = inspectedVideo?.bitrateBps ?: 0L,
                isCloudSource = cloudSource,
                isCorrupted = inspectedVideo?.isCorrupted ?: false,
                hasVideoTrack = inspectedVideo?.hasVideoTrack ?: true
            )
        }
    }

    fun validateMetadata(
        metadata: PickedMediaMetadata,
        expectedKind: MediaKind = metadata.kind,
        isOnline: Boolean,
        requireOnline: Boolean = true,
        freeStorageBytes: Long? = null
    ): MediaValidationError? {
        if (requireOnline && !isOnline) return MediaValidationError.OFFLINE
        if (metadata.uriString.isBlank() || metadata.sizeBytes <= 0L) {
            return MediaValidationError.UNREADABLE_URI
        }
        if (expectedKind == MediaKind.VIDEO && (metadata.isCorrupted || !metadata.hasVideoTrack)) {
            return MediaValidationError.CORRUPT_MEDIA
        }
        val mime = metadata.mimeType.lowercase(Locale.US)
        val allowed = when (expectedKind) {
            MediaKind.IMAGE -> mime in ALLOWED_IMAGE_MIMES ||
                (mime.isBlank() && hasImageExtension(metadata.displayName))
            MediaKind.VIDEO -> mime in ALLOWED_VIDEO_MIMES ||
                (mime.isBlank() && hasVideoExtension(metadata.displayName))
        }
        if (!allowed) return MediaValidationError.INVALID_MIME

        if (expectedKind == MediaKind.VIDEO) {
            val codec = metadata.videoCodec?.lowercase(Locale.US)?.trim().orEmpty()
            if (codec.isNotEmpty() && codec !in SUPPORTED_INPUT_VIDEO_CODECS) {
                return MediaValidationError.UNSUPPORTED_CODEC
            }
            val dur = metadata.durationMillis
            if (dur != null && (dur < MIN_REEL_DURATION_MS || dur > MAX_REEL_DURATION_MS)) {
                return MediaValidationError.INVALID_DURATION
            }
            if (freeStorageBytes != null && freeStorageBytes < metadata.sizeBytes + MIN_FREE_STORAGE_BUFFER_BYTES) {
                return MediaValidationError.INSUFFICIENT_STORAGE
            }
        }

        val limit = if (expectedKind == MediaKind.IMAGE) MAX_IMAGE_BYTES else MAX_VIDEO_BYTES
        if (metadata.sizeBytes > limit) return MediaValidationError.TOO_LARGE
        return null
    }

    fun errorMessage(
        error: MediaValidationError,
        kind: MediaKind,
        strings: ImiStrings
    ): String = when (error) {
        MediaValidationError.UNREADABLE_URI -> strings.mediaErrorUnreadable
        MediaValidationError.INVALID_MIME ->
            if (kind == MediaKind.IMAGE) strings.mediaErrorInvalidMimeImage else strings.mediaErrorInvalidMimeVideo
        MediaValidationError.TOO_LARGE ->
            if (kind == MediaKind.IMAGE) strings.mediaErrorTooLargeImage else strings.mediaErrorTooLargeVideo
        MediaValidationError.OFFLINE -> strings.mediaErrorOffline
        MediaValidationError.INVALID_DURATION -> strings.mediaErrorInvalidMimeVideo
        MediaValidationError.CORRUPT_MEDIA -> strings.mediaErrorUnreadable
        MediaValidationError.UNSUPPORTED_CODEC -> strings.mediaErrorInvalidMimeVideo
        MediaValidationError.INSUFFICIENT_STORAGE -> strings.mediaErrorTooLargeVideo
    }

    fun localizedValidationMessage(error: MediaValidationError, kind: MediaKind, language: AppLanguage, strings: ImiStrings): String =
        when (error) {
            MediaValidationError.INVALID_DURATION -> when (language) {
                AppLanguage.ARABIC -> "مدة الفيديو يجب أن تكون بين 0.5 ثانية و3 دقائق."
                AppLanguage.FRENCH -> "La durée de la vidéo doit être comprise entre 0,5 s et 3 minutes."
                AppLanguage.SPANISH -> "La duración del vídeo debe estar entre 0,5 s y 3 minutos."
                AppLanguage.GERMAN -> "Die Videodauer muss zwischen 0,5 Sekunden und 3 Minuten liegen."
                AppLanguage.TURKISH -> "Video süresi 0,5 saniye ile 3 dakika arasında olmalıdır."
                AppLanguage.ENGLISH -> "Video duration must be between 0.5 seconds and 3 minutes."
            }
            MediaValidationError.CORRUPT_MEDIA -> when (language) {
                AppLanguage.ARABIC -> "ملف الفيديو تالف أو لا يحتوي على مسار فيديو صالح."
                AppLanguage.FRENCH -> "Le fichier vidéo est corrompu ou ne contient pas de piste vidéo valide."
                AppLanguage.SPANISH -> "El archivo de vídeo está dañado o no tiene una pista de vídeo válida."
                AppLanguage.GERMAN -> "Die Videodatei ist beschädigt oder enthält keine gültige Videospur."
                AppLanguage.TURKISH -> "Video dosyası bozuk veya geçerli bir video parçası içermiyor."
                AppLanguage.ENGLISH -> "Video file is corrupted or contains no valid video track."
            }
            MediaValidationError.UNSUPPORTED_CODEC -> when (language) {
                AppLanguage.ARABIC -> "ترميز الفيديو غير مدعوم على هذا الجهاز؛ اختر فيديو MP4 (H.264 أو HEVC)."
                AppLanguage.FRENCH -> "Codec vidéo non pris en charge ; choisissez une vidéo MP4 (H.264 ou HEVC)."
                AppLanguage.SPANISH -> "Códec de vídeo no compatible; elige un vídeo MP4 (H.264 o HEVC)."
                AppLanguage.GERMAN -> "Video-Codec wird nicht unterstützt; wähle ein MP4-Video (H.264 oder HEVC)."
                AppLanguage.TURKISH -> "Video kodeki desteklenmiyor; MP4 (H.264 veya HEVC) video seçin."
                AppLanguage.ENGLISH -> "Unsupported video codec; please choose an MP4 video (H.264 or HEVC)."
            }
            MediaValidationError.INSUFFICIENT_STORAGE -> when (language) {
                AppLanguage.ARABIC -> "مساحة التخزين غير كافية لمعالجة الفيديو؛ حرّر بعض المساحة ثم أعد المحاولة."
                AppLanguage.FRENCH -> "Espace de stockage insuffisant pour traiter la vidéo ; libérez de l'espace."
                AppLanguage.SPANISH -> "Espacio de almacenamiento insuficiente para procesar el vídeo; libera espacio."
                AppLanguage.GERMAN -> "Nicht genügend Speicherplatz für die Videoverarbeitung; gib etwas Speicher frei."
                AppLanguage.TURKISH -> "Videoyu işlemek için yeterli depolama alanı yok; biraz yer açıp tekrar deneyin."
                AppLanguage.ENGLISH -> "Insufficient storage space to process this video; free up space and retry."
            }
            else -> errorMessage(error, kind, strings)
        }

    /**
     * Executes real preflight validation without violating Spark policy:
     * never touches Firebase Storage and never writes invalid or local paths to Firestore.
     */
    suspend fun attemptSparkSafeUpload(
        metadata: PickedMediaMetadata,
        isOnline: Boolean,
        strings: ImiStrings,
        @Suppress("UNUSED_PARAMETER") stepDelayMs: Long = 0L,
        storageProvider: com.walid.chat.core.media.MediaStorageProvider =
            com.walid.chat.core.media.SparkBlockedMediaStorageProvider(strings),
        onState: (MediaUploadUiState) -> Unit
    ) {
        val validationError = validateMetadata(
            metadata = metadata,
            expectedKind = metadata.kind,
            isOnline = isOnline
        )
        if (validationError != null) {
            onState(
                MediaUploadUiState.Error(
                    metadata = metadata,
                    error = validationError,
                    message = errorMessage(validationError, metadata.kind, strings)
                )
            )
            return
        }

        val target = when (metadata.kind) {
            MediaKind.IMAGE -> com.walid.chat.core.media.MediaStorageTarget.STATUS_MEDIA
            MediaKind.VIDEO -> com.walid.chat.core.media.MediaStorageTarget.REELS_VIDEO
        }
        val result = storageProvider.upload(
            com.walid.chat.core.media.MediaStorageUploadRequest(
                target = target,
                ownerUid = "",
                metadata = metadata
            )
        ) { progress ->
            onState(MediaUploadUiState.Uploading(metadata, progress))
        }
        when (result) {
            is com.walid.chat.core.media.MediaStorageUploadResult.Blocked ->
                onState(MediaUploadUiState.BlockedBySpark(metadata, result.reason))
            is com.walid.chat.core.media.MediaStorageUploadResult.Uploaded ->
                onState(MediaUploadUiState.Success(metadata, result.remoteUrl))
            is com.walid.chat.core.media.MediaStorageUploadResult.Failed ->
                onState(
                    MediaUploadUiState.Error(
                        metadata = metadata,
                        error = MediaValidationError.UNREADABLE_URI,
                        message = result.message
                    )
                )
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }

    fun formatDuration(millis: Long?): String {
        if (millis == null || millis <= 0L) return ""
        val totalSeconds = (millis / 1000L).toInt()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    private data class VideoDetails(
        val durationMillis: Long?,
        val widthPx: Int,
        val heightPx: Int,
        val rotationDegrees: Int,
        val frameRateFps: Float,
        val videoCodec: String?,
        val audioCodec: String?,
        val hasAudio: Boolean,
        val bitrateBps: Long,
        val isCorrupted: Boolean,
        val hasVideoTrack: Boolean
    )

    private fun inspectVideoDetails(context: Context, uri: Uri): VideoDetails {
        var durationMillis: Long? = null
        var widthPx = 0
        var heightPx = 0
        var rotationDegrees = 0
        var frameRateFps = 0f
        var videoCodec: String? = null
        var audioCodec: String? = null
        var hasAudio = false
        var hasVideoTrack = false
        var bitrateBps = 0L
        var isCorrupted = false

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMillis = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            widthPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            heightPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            rotationDegrees = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            val hasVideoMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            if (hasVideoMeta.equals("yes", ignoreCase = true)) hasVideoTrack = true
            if (hasAudioMeta.equals("yes", ignoreCase = true)) hasAudio = true
        } catch (_: Exception) {
            isCorrupted = true
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US).orEmpty()
                if (trackMime.startsWith("video/") && videoCodec == null) {
                    hasVideoTrack = true
                    videoCodec = trackMime
                    if (widthPx <= 0 && format.containsKey(MediaFormat.KEY_WIDTH)) {
                        widthPx = format.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (heightPx <= 0 && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                        heightPx = format.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                    if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                        rotationDegrees = format.getInteger(MediaFormat.KEY_ROTATION)
                    }
                    if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        frameRateFps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                            .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
                    }
                    if (durationMillis == null && format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMillis = (format.getLong(MediaFormat.KEY_DURATION) / 1000L).takeIf { it > 0L }
                    }
                } else if (trackMime.startsWith("audio/") && audioCodec == null) {
                    hasAudio = true
                    audioCodec = trackMime
                }
            }
            if (!hasVideoTrack) isCorrupted = true
        } catch (_: Exception) {
            if (!hasVideoTrack) isCorrupted = true
        } finally {
            runCatching { extractor.release() }
        }

        return VideoDetails(
            durationMillis = durationMillis,
            widthPx = widthPx.coerceAtLeast(0),
            heightPx = heightPx.coerceAtLeast(0),
            rotationDegrees = ((rotationDegrees % 360) + 360) % 360,
            frameRateFps = frameRateFps.coerceAtLeast(0f),
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            hasAudio = hasAudio,
            bitrateBps = bitrateBps.coerceAtLeast(0L),
            isCorrupted = isCorrupted,
            hasVideoTrack = hasVideoTrack
        )
    }

    private fun inferMimeFromName(name: String, kind: MediaKind): String {
        val lower = name.lowercase(Locale.US)
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".3gp") -> "video/3gpp"
            else -> if (kind == MediaKind.IMAGE) "" else ""
        }
    }

    private fun hasImageExtension(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
    }

    private fun hasVideoExtension(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".3gp")
    }
}
