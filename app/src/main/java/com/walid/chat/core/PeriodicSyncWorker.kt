package com.walid.chat.core

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit

/**
 * 15-minute Periodic WorkManager safety net sync.
 * Guarantees outbound queue is flushed and cached state stays consistent even if the app was in background.
 */
class PeriodicSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = runCatching {
            FirebaseApp.getApps(applicationContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        }.getOrNull() ?: return Result.success()
        val session = SessionGuard.evaluate(
            runCatching { FirebaseAuth.getInstance(app).currentUser }.getOrNull()
        )
        val activeUid = (session as? SessionCheckResult.Valid)?.uid ?: return Result.success()

        val outbox = ChatOutboxManager.getInstance(applicationContext)
        val pending = outbox.getPendingMessages(senderUid = activeUid)
        if (pending.isNotEmpty()) {
            OutboxSyncWorker.enqueueSync(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "imi_periodic_safety_sync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<PeriodicSyncWorker>(
                15,
                TimeUnit.MINUTES
            ).setConstraints(constraints).build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
