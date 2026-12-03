package com.walid.chat.core

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.walid.chat.data.model.MessageDeliveryStatus
import com.walid.chat.data.repository.FirebaseChatRepositoryFactory
import java.util.concurrent.TimeUnit

class OutboxSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val outbox = ChatOutboxManager.getInstance(applicationContext)
        val pending = outbox.getPendingMessages()
        if (pending.isEmpty()) {
            return Result.success()
        }

        val repository = runCatching {
            FirebaseChatRepositoryFactory.create(applicationContext)
        }.getOrNull() ?: return Result.retry()

        val activeUid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
            ?: return Result.retry()
        var hasFailures = false

        for (item in pending) {
            // Never send a queued message under a different account after an account switch.
            // Keep the original item so its owner can retry after signing back in.
            if (!canSendOutboxItemForUid(item, activeUid)) continue

            if (item.status == MessageDeliveryStatus.FAILED && item.retryCount >= MAX_RETRIES) {
                // Keep failed item visible in UI for manual user retry, skip automatic loop
                continue
            }

            outbox.markSending(item.clientMessageId)

            val sendResult = repository.sendMessageWithClientTracking(
                chatId = item.chatId,
                text = item.text,
                clientMessageId = item.clientMessageId,
                replyToId = item.replyToId,
                replyToText = item.replyToText,
                replyToSender = item.replyToSender
            )

            if (sendResult.isSuccess) {
                outbox.remove(item.clientMessageId)
            } else {
                hasFailures = true
                outbox.markFailed(item.clientMessageId)
            }
        }

        return if (hasFailures) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        const val WORK_NAME = "imi_chat_outbox_sync"
        private const val MAX_RETRIES = 5

        fun enqueueSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<OutboxSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    10,
                    TimeUnit.SECONDS
                )
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}


// Pure ownership guard shared with unit tests; mismatched-account items stay queued for their owner.
internal fun canSendOutboxItemForUid(item: OutboxMessageItem, activeUid: String): Boolean =
    activeUid.isNotBlank() && item.senderUid == activeUid
