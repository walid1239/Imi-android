package com.walid.chat.core.upload

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.walid.chat.core.SessionCheckResult
import com.walid.chat.core.SessionGuard
import com.walid.chat.data.local.ImiChatDatabase
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * WorkManager background worker for resilient Reel uploads.
 *
 * Uses `NetworkType.CONNECTED` and exponential backoff so uploads recover automatically after
 * Wi-Fi <-> 4G/5G switches, screen-off, or OS process death.
 * Note: Android prohibits background execution after an explicit user Force Stop; in that case
 * the Room job stays persisted in `reel_upload_jobs` and is offered for recovery on next app open.
 */
class ReelUploadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val uploadId = inputData.getString(KEY_UPLOAD_ID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure()
        val expectedOwnerUid = inputData.getString(KEY_OWNER_UID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure()

        val app = runCatching {
            FirebaseApp.getApps(applicationContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        }.getOrNull() ?: return Result.retry()

        val user = runCatching { FirebaseAuth.getInstance(app).currentUser }.getOrNull()
        val session = SessionGuard.evaluate(user)
        val activeUid = (session as? SessionCheckResult.Valid)?.uid
            ?: return Result.failure()
        if (activeUid != expectedOwnerUid) {
            // Never upload another user's queued job
            return Result.failure()
        }

        val coordinator = ReelUploadCoordinator(applicationContext)
        val result = coordinator.executeJob(
            ownerUid = activeUid,
            uploadId = uploadId,
            fetchToken = { force ->
                runCatching { user?.getIdToken(force)?.await()?.token }.getOrNull()
            }
        )

        if (result.isSuccess) {
            return Result.success()
        }
        val persisted = ImiChatDatabase.getInstance(applicationContext)
            .reelUploadJobDao()
            .getJobForUser(activeUid, uploadId)
            ?: return Result.failure()
        val state = ReelUploadStateMachine.parseState(persisted.uploadState)
        return when {
            state == ReelUploadState.PUBLISHED -> Result.success()
            state == ReelUploadState.CANCELLED || state == ReelUploadState.PERMANENT_FAILURE -> Result.failure()
            persisted.retryCount >= ReelUploadCoordinator.MAX_JOB_RETRIES -> Result.failure()
            else -> Result.retry()
        }
    }

    companion object {
        const val KEY_UPLOAD_ID = "upload_id"
        const val KEY_OWNER_UID = "owner_uid"
        private const val WORK_NAME_PREFIX = "imi_reel_upload_"

        fun enqueue(
            context: Context,
            ownerUid: String,
            uploadId: String,
            replaceExisting: Boolean = false
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val data = Data.Builder()
                .putString(KEY_UPLOAD_ID, uploadId)
                .putString(KEY_OWNER_UID, ownerUid)
                .build()
            val request = OneTimeWorkRequestBuilder<ReelUploadWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    15L,
                    TimeUnit.SECONDS
                )
                .addTag("$WORK_NAME_PREFIX$uploadId")
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "$WORK_NAME_PREFIX$uploadId",
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context, uploadId: String) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork("$WORK_NAME_PREFIX$uploadId")
        }
    }
}
