package com.walid.chat.core.upload

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.ReelUploadJobDao
import com.walid.chat.data.local.ReelUploadJobEntity
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.data.repository.ImiApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ReelUploadSnapshot(
    val job: ReelUploadJobEntity,
    val state: ReelUploadState,
    val progress: Float
)

/**
 * Coordinates resilient, idempotent Reel uploads backed by Room (`reel_upload_jobs`).
 *
 * Guarantees:
 * - Same `uploadId` and `reelId` are preserved across retries so no duplicate Reels are created.
 * - If video upload already succeeded (`uploadedVideoUrl` persisted), retrying skips re-uploading
 *   and proceeds directly to `VERIFYING -> PUBLISHING`.
 * - Enforces `ownerUid` scoping on every Room query/mutation.
 * - Enforces bounded retry count and never retries permanent errors (400/401/402/403/413/420/429).
 * - Cleans up temporary prepared video files once `PUBLISHED` or `CANCELLED`.
 */
class ReelUploadCoordinator(
    private val context: Context,
    private val jobDao: ReelUploadJobDao = ImiChatDatabase.getInstance(context).reelUploadJobDao(),
    private val apiClient: ImiApiClient = ImiApiClient(),
    private val uploadHttpClient: OkHttpClient = defaultUploadClient,
    private val isOnlineCheck: (Context) -> Boolean = { NetworkMonitor.isOnline(it) }
) {
    private val gson = Gson()

    suspend fun createOrGetJob(
        ownerUid: String,
        sourceUri: String,
        preparedFile: File,
        caption: String,
        contentType: String = "video/mp4",
        existingUploadId: String? = null,
        existingReelId: String? = null
    ): ReelUploadJobEntity = withContext(Dispatchers.IO) {
        if (!existingUploadId.isNullOrBlank()) {
            jobDao.getJobForUser(ownerUid, existingUploadId)?.let { return@withContext it }
        }
        val uploadId = existingUploadId?.takeIf { it.isNotBlank() }
            ?: "up_${UUID.randomUUID().toString().replace("-", "")}"
        val reelId = existingReelId?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().replace("-", "")
        val now = System.currentTimeMillis()
        val job = ReelUploadJobEntity(
            uploadId = uploadId,
            reelId = reelId,
            ownerUid = ownerUid,
            caption = caption.trim().take(300),
            sourceUri = sourceUri,
            preparedFilePath = preparedFile.absolutePath,
            contentType = if (contentType.lowercase() == "video/webm") "video/webm" else "video/mp4",
            totalBytes = preparedFile.length().coerceAtLeast(0L),
            confirmedUploadedBytes = 0L,
            uploadState = ReelUploadState.QUEUED.name,
            retryCount = 0,
            createdAt = now,
            updatedAt = now
        )
        jobDao.upsertJob(job)
        job
    }

    suspend fun executeJob(
        ownerUid: String,
        uploadId: String,
        fetchToken: suspend (Boolean) -> String?,
        onSnapshot: (ReelUploadSnapshot) -> Unit = {}
    ): Result<String> {
        // Prevent duplicate concurrent execution of the same uploadId
        if (!inFlightUploadIds.add(uploadId)) {
            return Result.failure(
                ReelUploadDiagnosticException(
                    diagnosticCode = ReelUploadDiagnostics.CODE_ABORTED,
                    stage = "duplicate_run_blocked"
                )
            )
        }
        return try {
            var job = withContext(Dispatchers.IO) { jobDao.getJobForUser(ownerUid, uploadId) }
                ?: return Result.failure(
                    ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_NOT_FOUND, "job_missing")
                )

            val initialState = ReelUploadStateMachine.parseState(job.uploadState)
            if (initialState == ReelUploadState.PUBLISHED) {
                return Result.success(job.reelId)
            }
            if (initialState == ReelUploadState.CANCELLED) {
                return Result.failure(CancellationException("Upload was cancelled."))
            }

            suspend fun persistState(
                nextState: ReelUploadState,
                confirmedBytes: Long = job.confirmedUploadedBytes,
                error: String? = null,
                mutate: (ReelUploadJobEntity) -> ReelUploadJobEntity = { it }
            ): ReelUploadJobEntity {
                // Never overwrite a concurrent terminal transition (e.g. user pressed Cancel during chunk upload).
                val latestInDb = withContext(Dispatchers.IO) { jobDao.getJobForUser(ownerUid, uploadId) }
                if (latestInDb != null) {
                    val latestState = ReelUploadStateMachine.parseState(latestInDb.uploadState)
                    if (latestState == ReelUploadState.CANCELLED && nextState != ReelUploadState.CANCELLED) {
                        throw CancellationException("Upload was cancelled.")
                    }
                    if (latestState == ReelUploadState.PUBLISHED && nextState != ReelUploadState.PUBLISHED) {
                        return latestInDb
                    }
                }
                val safeUpdated = mutate(job).copy(
                    uploadState = nextState.name,
                    confirmedUploadedBytes = confirmedBytes.coerceAtLeast(0L),
                    lastError = error,
                    updatedAt = System.currentTimeMillis()
                )
                job = safeUpdated
                withContext(Dispatchers.IO) { jobDao.upsertJob(safeUpdated) }
                onSnapshot(
                    ReelUploadSnapshot(
                        job = safeUpdated,
                        state = nextState,
                        progress = ReelUploadStateMachine.computeOverallProgress(
                            state = nextState,
                            confirmedBytes = safeUpdated.confirmedUploadedBytes,
                            totalBytes = safeUpdated.totalBytes
                        )
                    )
                )
                return safeUpdated
            }

            if (!isOnlineCheck(context)) {
                persistState(ReelUploadState.WAITING_FOR_NETWORK, error = ReelUploadDiagnostics.CODE_NETWORK)
                return Result.failure(
                    ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_NETWORK, "network_wait")
                )
            }

            // If already uploaded to Cloudinary, skip straight to VERIFYING -> PUBLISHING without re-uploading!
            val alreadyUploadedUrl = job.uploadedVideoUrl?.takeIf { it.startsWith("https://") }
            val secureUrl: String
            if (alreadyUploadedUrl != null) {
                secureUrl = alreadyUploadedUrl
            } else {
                val localFile = resolveUploadFile(job)
                if (localFile == null || !localFile.exists() || localFile.length() <= 0L) {
                    persistState(
                        ReelUploadState.PERMANENT_FAILURE,
                        error = ReelUploadDiagnostics.CODE_INVALID_MEDIA
                    )
                    return Result.failure(
                        ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_INVALID_MEDIA, "file_missing")
                    )
                }
                if (job.totalBytes > 0L && localFile.length() != job.totalBytes) {
                    persistState(
                        ReelUploadState.PERMANENT_FAILURE,
                        error = ReelUploadDiagnostics.CODE_INVALID_MEDIA
                    )
                    return Result.failure(
                        ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_INVALID_MEDIA, "file_fingerprint_mismatch")
                    )
                }
                if (job.totalBytes <= 0L) {
                    job = job.copy(totalBytes = localFile.length())
                }

                // 1. Prepare or re-sign idempotently with the SAME reelId if missing or expired
                val nowSec = System.currentTimeMillis() / 1000L
                val needsPrepare = job.uploadUrl.isNullOrBlank() ||
                    job.uploadParamsJson.isNullOrBlank() ||
                    (job.signatureExpiresAtSec > 0L && nowSec >= job.signatureExpiresAtSec - 30L)

                if (needsPrepare) {
                    persistState(ReelUploadState.PREPARING, error = null)
                    val preparePayload = gson.toJson(
                        mapOf(
                            "reelId" to job.reelId,
                            "uploadId" to job.uploadId,
                            "caption" to job.caption,
                            "contentType" to job.contentType
                        )
                    )
                    val prepJson = apiClient.postWithTokenRefresh(
                        path = "/api/v1/reels/prepare",
                        payloadJson = preparePayload,
                        fetchToken = fetchToken
                    )
                    val storagePath = prepJson.get("storagePath")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    val uploadUrl = prepJson.get("uploadUrl")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    val paramsObj = prepJson.get("uploadParams")?.takeIf { it.isJsonObject }?.asJsonObject
                    val expiresAt = prepJson.get("signatureExpiresAt")?.takeIf { !it.isJsonNull }?.asLong
                        ?: paramsObj?.get("signatureExpiresAt")?.takeIf { !it.isJsonNull }?.asLong
                        ?: 0L
                    if (uploadUrl.isBlank() || paramsObj == null) {
                        throw ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE, "prepare")
                    }
                    persistState(
                        ReelUploadState.QUEUED,
                        error = null,
                        mutate = {
                            it.copy(
                                storagePath = storagePath,
                                uploadUrl = uploadUrl,
                                uploadParamsJson = paramsObj.toString(),
                                signatureExpiresAtSec = expiresAt,
                                providerUploadSession = uploadId
                            )
                        }
                    )
                }

                val paramsJson = JsonParser.parseString(job.uploadParamsJson.orEmpty()).asJsonObject
                val apiKey = paramsJson.get("apiKey")?.asString?.trim().orEmpty()
                val timestamp = paramsJson.get("timestamp")?.asString?.trim().orEmpty()
                val folder = paramsJson.get("folder")?.asString?.trim().orEmpty()
                val publicId = paramsJson.get("publicId")?.asString?.trim().orEmpty()
                val signature = paramsJson.get("signature")?.asString?.trim().orEmpty()
                if (apiKey.isBlank() || timestamp.isBlank() || folder.isBlank() || publicId.isBlank() || signature.isBlank()) {
                    throw ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE, "prepare_params")
                }

                // 2. Direct-to-Cloudinary HTTPS chunked upload
                persistState(ReelUploadState.UPLOADING, confirmedBytes = 0L, error = null)
                val uploadResult = CloudinaryChunkedUploader.uploadFile(
                    client = uploadHttpClient,
                    file = localFile,
                    uploadUrl = job.uploadUrl.orEmpty(),
                    uploadId = job.uploadId,
                    contentType = job.contentType,
                    apiKey = apiKey,
                    timestamp = timestamp,
                    folder = folder,
                    publicId = publicId,
                    signature = signature,
                    signatureExpiresAtSec = job.signatureExpiresAtSec,
                    onProgress = { _, inFlightBytes, total ->
                        val progress = ReelUploadStateMachine.computeOverallProgress(
                            state = ReelUploadState.UPLOADING,
                            confirmedBytes = inFlightBytes,
                            totalBytes = total
                        )
                        onSnapshot(
                            ReelUploadSnapshot(
                                job = job.copy(
                                    uploadState = ReelUploadState.UPLOADING.name,
                                    confirmedUploadedBytes = inFlightBytes
                                ),
                                state = ReelUploadState.UPLOADING,
                                progress = progress
                            )
                        )
                    },
                    onChunkConfirmed = { confirmed ->
                        persistState(ReelUploadState.UPLOADING, confirmedBytes = confirmed, error = null)
                    }
                )
                secureUrl = uploadResult.secureUrl
                persistState(
                    ReelUploadState.VERIFYING,
                    confirmedBytes = job.totalBytes,
                    error = null,
                    mutate = {
                        it.copy(
                            uploadedVideoUrl = secureUrl,
                            providerAssetId = uploadResult.publicId ?: publicId
                        )
                    }
                )
            }

            // 3. Verify & Publish metadata on server (idempotent!)
            if (job.uploadState != ReelUploadState.VERIFYING.name) {
                persistState(ReelUploadState.VERIFYING, confirmedBytes = job.totalBytes, error = null)
            }
            persistState(ReelUploadState.PUBLISHING, confirmedBytes = job.totalBytes, error = null)
            val submitPayload = gson.toJson(
                mapOf(
                    "reelId" to job.reelId,
                    "uploadId" to job.uploadId,
                    "caption" to job.caption,
                    "contentType" to job.contentType,
                    "storagePath" to job.storagePath,
                    "videoUrl" to secureUrl
                )
            )
            try {
                apiClient.postWithTokenRefresh(
                    path = "/api/v1/reels/submit",
                    payloadJson = submitPayload,
                    fetchToken = fetchToken
                )
            } catch (submitErr: Throwable) {
                // PUB-09 recovery: if /submit timed out after the server already committed, verify via /status
                val recovered = runCatching {
                    val statusJson = apiClient.postWithTokenRefresh(
                        path = "/api/v1/reels/status",
                        payloadJson = gson.toJson(mapOf("reelId" to job.reelId)),
                        fetchToken = fetchToken
                    )
                    val srvStatus = statusJson.get("status")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    val srvPub = statusJson.get("publicationState")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    srvStatus == "pending" || srvStatus == "approved" || srvPub == "PUBLISHING" || srvPub == "PUBLISHED"
                }.getOrDefault(false)
                if (!recovered) throw submitErr
            }

            persistState(ReelUploadState.PUBLISHED, confirmedBytes = job.totalBytes, error = null)
            cleanupPreparedFileSafely(job.preparedFilePath)
            Result.success(job.reelId)
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                val existing = withContext(Dispatchers.IO) { jobDao.getJobForUser(ownerUid, uploadId) }
                if (existing != null && !ReelUploadStateMachine.parseState(existing.uploadState).isTerminal) {
                    val pausedOrCancelled = existing.copy(
                        uploadState = ReelUploadState.PAUSED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                    withContext(Dispatchers.IO) { jobDao.upsertJob(pausedOrCancelled) }
                }
            }
            throw ce
        } catch (err: Throwable) {
            val code = when (err) {
                is ReelUploadDiagnosticException -> err.diagnosticCode
                is ImiApiException -> {
                    if (err.statusCode != null) {
                        ReelUploadDiagnostics.classifyHttpStatus(err.statusCode, err.message)
                    } else {
                        ReelUploadDiagnostics.CODE_NETWORK
                    }
                }
                else -> ReelUploadDiagnostics.classifyFailureCode(err)
            }
            val statusCode = (err as? ImiApiException)?.statusCode
                ?: (err.cause as? ImiApiException)?.statusCode
            val retryable = code in setOf(
                ReelUploadDiagnostics.CODE_NETWORK,
                ReelUploadDiagnostics.CODE_TIMEOUT,
                ReelUploadDiagnostics.CODE_UNAVAILABLE,
                ReelUploadDiagnostics.CODE_VERIFICATION_FAILED,
                ReelUploadDiagnostics.CODE_SIGNATURE_EXPIRED
            ) || ReelUploadDiagnostics.isRetryableHttpStatus(statusCode)

            val current = withContext(Dispatchers.IO) { jobDao.getJobForUser(ownerUid, uploadId) }
            if (current != null) {
                val nextRetries = current.retryCount + 1
                val nextState = when {
                    !isOnlineCheck(context) -> ReelUploadState.WAITING_FOR_NETWORK
                    retryable && nextRetries < MAX_JOB_RETRIES -> ReelUploadState.RETRYABLE_FAILURE
                    else -> ReelUploadState.PERMANENT_FAILURE
                }
                val updated = current.copy(
                    uploadState = nextState.name,
                    retryCount = nextRetries,
                    lastError = code,
                    // Clear expired signature so next retry calls /prepare cleanly with same reelId
                    signatureExpiresAtSec = if (code == ReelUploadDiagnostics.CODE_SIGNATURE_EXPIRED) 0L else current.signatureExpiresAtSec,
                    updatedAt = System.currentTimeMillis()
                )
                withContext(Dispatchers.IO) { jobDao.upsertJob(updated) }
                onSnapshot(
                    ReelUploadSnapshot(
                        job = updated,
                        state = nextState,
                        progress = ReelUploadStateMachine.computeOverallProgress(
                            state = nextState,
                            confirmedBytes = updated.confirmedUploadedBytes,
                            totalBytes = updated.totalBytes
                        )
                    )
                )
            }
            Result.failure(
                if (err is ReelUploadDiagnosticException) err
                else ReelUploadDiagnosticException(code, "coordinator", err)
            )
        } finally {
            inFlightUploadIds.remove(uploadId)
        }
    }

    suspend fun cancelJob(
        ownerUid: String,
        uploadId: String,
        fetchToken: (suspend (Boolean) -> String?)? = null
    ) = withContext(Dispatchers.IO) {
        val job = jobDao.getJobForUser(ownerUid, uploadId) ?: return@withContext
        val updated = job.copy(
            uploadState = ReelUploadState.CANCELLED.name,
            updatedAt = System.currentTimeMillis()
        )
        jobDao.upsertJob(updated)
        cleanupPreparedFileSafely(job.preparedFilePath)
        // Best-effort draft cancel so late /submit responses cannot publish a cancelled upload (PUB-16)
        if (fetchToken != null && job.storagePath.isNotBlank()) {
            runCatching {
                apiClient.postWithTokenRefresh(
                    path = "/api/v1/reels/cancel",
                    payloadJson = gson.toJson(mapOf("reelId" to job.reelId)),
                    fetchToken = fetchToken
                )
            }
        }
    }

    private fun resolveUploadFile(job: ReelUploadJobEntity): File? {
        val prepared = job.preparedFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }
        if (prepared != null && prepared.exists() && prepared.length() > 0L) {
            return prepared
        }
        val parsed = runCatching { Uri.parse(job.sourceUri) }.getOrNull() ?: return null
        if (parsed.scheme == "file") {
            return parsed.path?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        }
        return null
    }

    private fun cleanupPreparedFileSafely(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists() && file.absolutePath.contains("imi_processed_reels")) {
                file.delete()
            }
        }
    }

    companion object {
        const val MAX_JOB_RETRIES = 5
        private val inFlightUploadIds = ConcurrentHashMap.newKeySet<String>()

        private val defaultUploadClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(180, TimeUnit.SECONDS)
                .callTimeout(240, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
