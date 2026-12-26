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
import com.walid.chat.core.sync.SelfHealingSyncEngine
import com.walid.chat.data.local.ImiChatDatabase
import java.util.concurrent.TimeUnit

/**
 * 15-minute Periodic WorkManager safety net sync.
 * Runs self-healing recovery (reconciling stale SENDING rows and pruning expired tombstones)
 * and ensures outbound queue stays consistent even when the app was backgrounded.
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

        val dao = ImiChatDatabase.getInstance(applicationContext).chatDao()
        SelfHealingSyncEngine.runRecoveryPass(dao, activeUid)

        val outbox = ChatOutboxManager.getInstance(applicationContext)
        outbox.refreshFromStorage()
        val pending = outbox.getPendingMessages(senderUid = activeUid)
        if (pending.any { !it.permanentFailure && it.retryCount < ChatOutboxManager.DEFAULT_MAX_RETRIES }) {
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

        fun cancel(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(PERIODIC_WORK_NAME)
            }
        }
    }
}
