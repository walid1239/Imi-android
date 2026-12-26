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
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.walid.chat.core.messaging.MessageErrorClassifier
import com.walid.chat.core.sync.SelfHealingSyncEngine
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.repository.FirebaseChatRepositoryFactory
import java.io.File
import java.util.concurrent.TimeUnit

class OutboxSyncWorker(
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

        val allPending = outbox.getPendingMessages(senderUid = activeUid)
        if (allPending.isEmpty()) {
            return Result.success()
        }

        if (!NetworkMonitor.isOnline(applicationContext)) {
            allPending.filter { !it.permanentFailure && it.retryCount < MAX_RETRIES }
                .forEach { outbox.markWaitingForNetwork(it.clientMessageId) }
            return Result.retry()
        }

        val repository = runCatching {
            FirebaseChatRepositoryFactory.create(applicationContext)
        }.getOrNull() ?: return Result.retry()

        var hasRetryableFailures = false
        val processedIds = mutableSetOf<String>()

        // Drain queued items in FIFO causal order (up to 3 passes in case new items arrived mid-drain)
        repeat(3) {
            val ready = outbox.getReadyToSendMessages(
                senderUid = activeUid,
                nowMillis = System.currentTimeMillis(),
                maxRetries = MAX_RETRIES
            ).filter { it.clientMessageId !in processedIds }

            if (ready.isEmpty()) return@repeat

            for (item in ready) {
                processedIds += item.clientMessageId
                if (!outbox.claimForSending(item.clientMessageId)) {
                    continue
                }

                val sendResult = if (item.operationType == "VOICE_SEND" && !item.localMediaPath.isNullOrBlank()) {
                    val voiceFile = File(item.localMediaPath)
                    if (!voiceFile.exists()) {
                        kotlin.Result.failure(IllegalStateException("ملف الصوت غير موجود محلياً."))
                    } else {
                        repository.sendVoiceNote(
                            chatId = item.chatId,
                            file = voiceFile,
                            durationSeconds = item.durationSeconds.coerceAtLeast(1),
                            clientMessageId = item.clientMessageId
                        )
                    }
                } else {
                    repository.sendMessageWithClientTracking(
                        chatId = item.chatId,
                        text = item.text,
                        clientMessageId = item.clientMessageId,
                        replyToId = item.replyToId,
                        replyToText = item.replyToText,
                        replyToSender = item.replyToSender
                    )
                }

                if (sendResult.isSuccess) {
                    outbox.remove(item.clientMessageId)
                } else {
                    val err = sendResult.exceptionOrNull()
                    outbox.markFailed(item.clientMessageId, err)
                    val classified = err?.let { MessageErrorClassifier.classify(it) }
                    val retryable = classified?.isRetryable ?: true
                    if (retryable && (item.retryCount + 1) < MAX_RETRIES) {
                        hasRetryableFailures = true
                    }
                }
            }
        }

        val stillDeferred = outbox.getPendingMessages(senderUid = activeUid).any {
            !it.permanentFailure && it.retryCount < MAX_RETRIES
        }
        return if (hasRetryableFailures || stillDeferred) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        const val WORK_NAME = "imi_chat_outbox_sync"
        private const val MAX_RETRIES = ChatOutboxManager.DEFAULT_MAX_RETRIES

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
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun cancelSync(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
