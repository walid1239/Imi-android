package com.walid.chat.core.upload

import com.google.gson.JsonParser
import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import com.walid.chat.data.repository.ImiApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

data class ByteChunkRange(
    val startByte: Long,
    val endByteInclusive: Long,
    val totalBytes: Long
) {
    val lengthBytes: Long get() = (endByteInclusive - startByte) + 1L
    fun toContentRangeHeader(): String = "bytes $startByte-$endByteInclusive/$totalBytes"
}

data class CloudinaryUploadResult(
    val secureUrl: String,
    val publicId: String?,
    val bytes: Long?
)

/**
 * Direct-to-Cloudinary HTTPS signed chunked uploader (`X-Unique-Upload-Id` + `Content-Range`).
 *
 * Important architectural note (honest Cloudinary free-tier constraint):
 * Cloudinary supports chunked upload for large videos (recommended >= 5 MB chunks; we use 6 MB),
 * but does NOT expose a guaranteed public query API to recover already-committed chunk offsets
 * after an OS process kill. Accordingly:
 * - Within an active upload, confirmed chunk offsets advance strictly on HTTP 200/201 per chunk.
 * - Intermediate chunk 200 responses are NEVER treated as upload completion; only the final
 *   response carrying a verified HTTPS `secure_url` matching `res.cloudinary.com` and ownership wins.
 * - After a process kill, safe retry reuses the same `uploadId` and `reelId` (idempotent server
 *   prepare/submit), and if `uploadedVideoUrl` was already persisted, re-uploading is skipped.
 */
object CloudinaryChunkedUploader {
    const val DEFAULT_CHUNK_SIZE_BYTES: Long = 6L * 1024L * 1024L // 6 MB (>= Cloudinary 5 MB min)
    private const val STREAM_BUFFER_BYTES: Int = 32 * 1024
    private const val MAX_ATTEMPTS_PER_CHUNK: Int = 3

    fun buildChunkRanges(
        totalBytes: Long,
        chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
        startOffsetBytes: Long = 0L
    ): List<ByteChunkRange> {
        if (totalBytes <= 0L) return emptyList()
        val safeChunkSize = chunkSizeBytes.coerceAtLeast(1L)
        var offset = startOffsetBytes.coerceIn(0L, totalBytes)
        if (offset >= totalBytes) return emptyList()
        val ranges = mutableListOf<ByteChunkRange>()
        while (offset < totalBytes) {
            val end = minOf(totalBytes - 1L, offset + safeChunkSize - 1L)
            ranges += ByteChunkRange(
                startByte = offset,
                endByteInclusive = end,
                totalBytes = totalBytes
            )
            offset = end + 1L
        }
        return ranges
    }

    fun validateFinalResponseJson(
        rawBody: String,
        expectedPublicId: String? = null,
        expectedFolder: String? = null,
        maxBytes: Long = 100L * 1024L * 1024L
    ): CloudinaryUploadResult? {
        val json = runCatching { JsonParser.parseString(rawBody).asJsonObject }.getOrNull() ?: return null
        val secureUrl = json.get("secure_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (secureUrl.isBlank()) return null
        val parsed = secureUrl.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || parsed.host != "res.cloudinary.com") return null
        val resourceType = json.get("resource_type")?.takeIf { !it.isJsonNull }?.asString?.trim()
        if (!resourceType.isNullOrBlank() && resourceType != "video") return null
        val reportedPublicId = json.get("public_id")?.takeIf { !it.isJsonNull }?.asString?.trim()
        if (!expectedPublicId.isNullOrBlank() && !reportedPublicId.isNullOrBlank()) {
            val expectedFull = if (!expectedFolder.isNullOrBlank()) "$expectedFolder/$expectedPublicId" else expectedPublicId
            if (reportedPublicId != expectedFull && reportedPublicId != expectedPublicId) {
                return null
            }
        }
        val reportedBytes = json.get("bytes")?.takeIf { !it.isJsonNull }?.asLong
        if (reportedBytes != null && (reportedBytes <= 0L || reportedBytes > maxBytes)) {
            return null
        }
        return CloudinaryUploadResult(
            secureUrl = secureUrl,
            publicId = reportedPublicId,
            bytes = reportedBytes
        )
    }

    suspend fun uploadFile(
        client: OkHttpClient,
        file: File,
        uploadUrl: String,
        uploadId: String,
        contentType: String,
        apiKey: String,
        timestamp: String,
        folder: String,
        publicId: String,
        signature: String,
        signatureExpiresAtSec: Long,
        chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
        onProgress: (confirmedBytes: Long, inFlightBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
        onChunkConfirmed: suspend (confirmedBytes: Long) -> Unit = {}
    ): CloudinaryUploadResult {
        val parsedUploadUrl = uploadUrl.toHttpUrlOrNull()
            ?.takeIf { it.isHttps && it.host.equals("api.cloudinary.com", ignoreCase = true) }
            ?: throw ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE, "upload_url")
        if (!file.exists() || file.length() <= 0L) {
            throw ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_INVALID_MEDIA, "upload_file")
        }
        val totalBytes = file.length()
        val isChunked = totalBytes > chunkSizeBytes
        val ranges = buildChunkRanges(totalBytes, if (isChunked) chunkSizeBytes else totalBytes, 0L)
        val fileMediaType = contentType.ifBlank { "video/mp4" }.toMediaType()
        val activeCtx = coroutineContext
        var finalResult: CloudinaryUploadResult? = null
        var confirmedBytes = 0L

        for ((chunkIndex, range) in ranges.withIndex()) {
            if (!activeCtx.isActive) {
                throw CancellationException("Upload cancelled.")
            }
            if (signatureExpiresAtSec > 0L && (System.currentTimeMillis() / 1000L) > signatureExpiresAtSec) {
                throw ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_SIGNATURE_EXPIRED, "upload_chunk_$chunkIndex")
            }

            var attempt = 0
            var chunkResponseBody: String? = null
            var lastError: Throwable? = null

            while (attempt < MAX_ATTEMPTS_PER_CHUNK && chunkResponseBody == null) {
                attempt += 1
                val chunkBody = object : RequestBody() {
                    override fun contentType(): MediaType = fileMediaType
                    override fun contentLength(): Long = range.lengthBytes
                    override fun isOneShot(): Boolean = true

                    override fun writeTo(sink: BufferedSink) {
                        RandomAccessFile(file, "r").use { raf ->
                            raf.seek(range.startByte)
                            var remaining = range.lengthBytes
                            var sentInChunk = 0L
                            val buffer = ByteArray(STREAM_BUFFER_BYTES)
                            while (remaining > 0L) {
                                if (!activeCtx.isActive || Thread.currentThread().isInterrupted) {
                                    throw CancellationException("Upload cancelled.")
                                }
                                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                                val read = raf.read(buffer, 0, toRead)
                                if (read <= 0) break
                                sink.write(buffer, 0, read)
                                remaining -= read
                                sentInChunk += read
                                onProgress(confirmedBytes, confirmedBytes + sentInChunk, totalBytes)
                            }
                            if (remaining > 0L) {
                                throw IOException("Unexpected end of file while reading chunk $chunkIndex.")
                            }
                        }
                    }
                }

                val multipartBody = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("api_key", apiKey)
                    .addFormDataPart("timestamp", timestamp)
                    .addFormDataPart("folder", folder)
                    .addFormDataPart("public_id", publicId)
                    .addFormDataPart("signature", signature)
                    .addFormDataPart("file", file.name, chunkBody)
                    .build()

                val reqBuilder = Request.Builder()
                    .url(parsedUploadUrl)
                    .header("X-Unique-Upload-Id", uploadId)
                    .post(multipartBody)
                if (isChunked) {
                    reqBuilder.header("Content-Range", range.toContentRangeHeader())
                }
                val request = reqBuilder.build()

                try {
                    chunkResponseBody = withContext(Dispatchers.IO) {
                        suspendCancellableCoroutine<String> { cont ->
                            val call = client.newCall(request)
                            cont.invokeOnCancellation { call.cancel() }
                            call.enqueue(object : Callback {
                                override fun onFailure(call: Call, e: IOException) {
                                    if (cont.isActive) {
                                        cont.resumeWithException(
                                            ImiApiException(
                                                message = "Network error during chunk upload.",
                                                isServerUnavailable = true,
                                                cause = e
                                            )
                                        )
                                    }
                                }

                                override fun onResponse(call: Call, response: Response) {
                                    response.use { res ->
                                        val body = res.body?.string().orEmpty()
                                        if (!res.isSuccessful) {
                                            val retryAfterMs = ReelUploadDiagnostics.parseRetryAfterMs(
                                                res.header("Retry-After")
                                            )
                                            if (cont.isActive) {
                                                cont.resumeWithException(
                                                    ImiApiException(
                                                        message = "Cloudinary chunk HTTP ${res.code}",
                                                        statusCode = res.code,
                                                        isServerUnavailable = res.code >= 500,
                                                        retryAfterMs = retryAfterMs
                                                    )
                                                )
                                            }
                                        } else if (cont.isActive) {
                                            cont.resume(body)
                                        }
                                    }
                                }
                            })
                        }
                    }
                } catch (err: Throwable) {
                    if (err is CancellationException && err !is kotlinx.coroutines.TimeoutCancellationException) {
                        throw err
                    }
                    lastError = err
                    val apiErr = err as? ImiApiException
                    val statusCode = apiErr?.statusCode
                    val retryAfterMs = apiErr?.retryAfterMs
                    val retryable = if (statusCode != null) {
                        ReelUploadDiagnostics.isRetryableHttpStatus(statusCode) ||
                            (statusCode == 429 && retryAfterMs != null && retryAfterMs <= 15_000L)
                    } else {
                        err !is ImiApiException || err.isServerUnavailable
                    }
                    if (attempt >= MAX_ATTEMPTS_PER_CHUNK || !retryable) {
                        val code = if (statusCode != null) {
                            ReelUploadDiagnostics.classifyHttpStatus(statusCode, err.message)
                        } else {
                            ReelUploadDiagnostics.CODE_NETWORK
                        }
                        throw ReelUploadDiagnosticException(code, "upload_chunk_$chunkIndex", err)
                    }
                    delay(
                        ReelUploadDiagnostics.computeBackoffDelayMs(
                            attempt = attempt,
                            jitterRatio = Random.nextDouble(),
                            retryAfterMs = retryAfterMs
                        )
                    )
                }
            }

            val bodyText = chunkResponseBody
                ?: throw ReelUploadDiagnosticException(
                    ReelUploadDiagnostics.CODE_NETWORK,
                    "upload_chunk_$chunkIndex",
                    lastError
                )

            confirmedBytes = range.endByteInclusive + 1L
            onChunkConfirmed(confirmedBytes)
            onProgress(confirmedBytes, confirmedBytes, totalBytes)

            val isLastChunk = chunkIndex == ranges.lastIndex
            if (isLastChunk) {
                finalResult = validateFinalResponseJson(
                    rawBody = bodyText,
                    expectedPublicId = publicId,
                    expectedFolder = folder
                ) ?: throw ReelUploadDiagnosticException(
                    ReelUploadDiagnostics.CODE_VERIFICATION_FAILED,
                    "upload_final_response"
                )
            }
        }

        return finalResult ?: throw ReelUploadDiagnosticException(
            ReelUploadDiagnostics.CODE_VERIFICATION_FAILED,
            "upload_incomplete"
        )
    }
}
