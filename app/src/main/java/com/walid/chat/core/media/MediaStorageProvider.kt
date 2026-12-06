package com.walid.chat.core.media

import com.walid.chat.core.PickedMediaMetadata

enum class MediaStorageTarget {
    STATUS_MEDIA,
    REELS_VIDEO,
    CHAT_ATTACHMENT,
    USER_AVATAR
}

data class MediaStorageUploadRequest(
    val target: MediaStorageTarget,
    val ownerUid: String,
    val metadata: PickedMediaMetadata,
    val caption: String = ""
)

sealed interface MediaStorageUploadResult {
    data class Uploaded(val remoteUrl: String, val providerId: String) : MediaStorageUploadResult
    data class Blocked(val reason: String, val providerId: String) : MediaStorageUploadResult
    data class Failed(val message: String, val providerId: String) : MediaStorageUploadResult
}

/**
 * Provider-agnostic media storage abstraction.
 * Allows plugging in a zero-egress or free-tier external object storage provider
 * without embedding storage secrets in the APK or modifying UI upload flows.
 */
interface MediaStorageProvider {
    val providerId: String
    val isBinaryUploadSupported: Boolean

    suspend fun upload(
        request: MediaStorageUploadRequest,
        onProgress: (Float) -> Unit = {}
    ): MediaStorageUploadResult
}
