package com.walid.chat.core

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

enum class MediaKind {
    IMAGE,
    VIDEO
}

enum class MediaValidationError {
    UNREADABLE_URI,
    INVALID_MIME,
    TOO_LARGE,
    OFFLINE
}

data class PickedMediaMetadata(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMillis: Long? = null,
    val kind: MediaKind
)

sealed interface MediaUploadUiState {
    data object Idle : MediaUploadUiState
    data object Validating : MediaUploadUiState
    data class PreviewReady(val metadata: PickedMediaMetadata) : MediaUploadUiState
    data class Uploading(val metadata: PickedMediaMetadata, val progress: Float) : MediaUploadUiState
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

    val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
    val ALLOWED_VIDEO_MIMES = setOf("video/mp4", "video/webm", "video/quicktime", "video/3gpp")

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

            val durationMillis = if (expectedKind == MediaKind.VIDEO) {
                extractVideoDurationMillis(context, uri)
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
                durationMillis = durationMillis,
                kind = expectedKind
            )
        }
    }

    fun validateMetadata(
        metadata: PickedMediaMetadata,
        expectedKind: MediaKind = metadata.kind,
        isOnline: Boolean
    ): MediaValidationError? {
        if (!isOnline) return MediaValidationError.OFFLINE
        if (metadata.uriString.isBlank() || metadata.sizeBytes <= 0L) {
            return MediaValidationError.UNREADABLE_URI
        }
        val mime = metadata.mimeType.lowercase(Locale.US)
        val allowed = when (expectedKind) {
            MediaKind.IMAGE -> mime in ALLOWED_IMAGE_MIMES ||
                (mime.isBlank() && hasImageExtension(metadata.displayName))
            MediaKind.VIDEO -> mime in ALLOWED_VIDEO_MIMES ||
                (mime.isBlank() && hasVideoExtension(metadata.displayName))
        }
        if (!allowed) return MediaValidationError.INVALID_MIME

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

    private fun extractVideoDurationMillis(context: Context, uri: Uri): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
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
