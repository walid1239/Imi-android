package com.walid.chat.core.media

import com.walid.chat.core.ImiStrings

/**
 * Default Spark-compliant provider: binary uploads are explicitly blocked because
 * Firebase Spark excludes Cloud Storage buckets and no external object store has been enabled.
 */
class SparkBlockedMediaStorageProvider(
    private val strings: ImiStrings? = null
) : MediaStorageProvider {
    override val providerId: String = "firebase_spark_blocked"
    override val isBinaryUploadSupported: Boolean = false

    override suspend fun upload(
        request: MediaStorageUploadRequest,
        onProgress: (Float) -> Unit
    ): MediaStorageUploadResult {
        val reason = strings?.sparkMediaBlockerBody
            ?: "رفع الصور والفيديو غير متاح حالياً ضمن خطة Firebase Spark دون مزود تخزين وسائط معتمد."
        return MediaStorageUploadResult.Blocked(
            reason = reason,
            providerId = providerId
        )
    }
}
