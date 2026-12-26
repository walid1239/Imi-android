package com.walid.chat.core.sync

import com.walid.chat.core.messaging.MessageSendLifecycleState
import com.walid.chat.data.local.ChatDao
import com.walid.chat.data.model.MessageDeliveryStatus
import java.io.File

data class SelfHealingReport(
    val reconciledCommittedOutbox: Int = 0,
    val unstuckSendingItems: Int = 0,
    val failedMissingLocalMedia: Int = 0,
    val prunedTombstones: Int = 0
)

/**
 * Self-healing sync engine run before background drains and periodically.
 * Repairs crashes mid-send:
 * - Removes outbox items whose message already landed as committed in Room.
 * - Unsticks items left in `SENDING` longer than [STALE_SENDING_THRESHOLD_MS] back to `QUEUED`.
 * - Flags outbox voice/media items whose local file vanished as `PERMANENT_FAILURE`.
 * - Prunes expired local tombstones past their TTL.
 */
object SelfHealingSyncEngine {
    const val STALE_SENDING_THRESHOLD_MS: Long = 90_000L
    const val TOMBSTONE_TTL_MS: Long = 30L * 24L * 60L * 60L * 1000L

    suspend fun runRecoveryPass(
        dao: ChatDao,
        ownerUid: String,
        nowMillis: Long = System.currentTimeMillis()
    ): SelfHealingReport {
        if (ownerUid.isBlank()) return SelfHealingReport()

        var reconciled = 0
        var unstuck = 0
        var missingMedia = 0

        val outboxItems = dao.getOutboxForOwner(ownerUid)
        val cachedMessagesByChat = outboxItems
            .map { it.conversationId }
            .distinct()
            .associateWith { chatId -> dao.getMessagesForOwner(chatId, ownerUid) }

        for (op in outboxItems) {
            val chatMessages = cachedMessagesByChat[op.conversationId].orEmpty()
            val committedMatch = chatMessages.firstOrNull { msg ->
                !msg.hasPendingWrites &&
                    (msg.id == op.clientMessageId || msg.clientMessageId == op.clientMessageId) &&
                    msg.statusName in setOf(
                        MessageDeliveryStatus.SENT.name,
                        MessageDeliveryStatus.DELIVERED.name,
                        MessageDeliveryStatus.READ.name
                    )
            }
            if (committedMatch != null) {
                dao.deleteOutboxOperation(op.clientMessageId)
                reconciled++
                continue
            }

            val mediaPath = op.localMediaPath?.trim()
            if (!mediaPath.isNullOrBlank() && !File(mediaPath).exists() &&
                op.state != MessageSendLifecycleState.PERMANENT_FAILURE.name
            ) {
                dao.upsertOutboxOperation(
                    op.copy(
                        state = MessageSendLifecycleState.PERMANENT_FAILURE.name,
                        lastErrorCode = "MISSING_LOCAL_FILE",
                        lastErrorMessage = "تعذر العثور على ملف الصوت المحلي؛ سجل المقطع مرة أخرى.",
                        nextRetryAtMillis = Long.MAX_VALUE,
                        updatedAtMillis = nowMillis
                    )
                )
                missingMedia++
                continue
            }

            if (op.state == MessageSendLifecycleState.SENDING.name &&
                (nowMillis - op.updatedAtMillis) > STALE_SENDING_THRESHOLD_MS
            ) {
                dao.upsertOutboxOperation(
                    op.copy(
                        state = MessageSendLifecycleState.QUEUED.name,
                        nextRetryAtMillis = nowMillis,
                        updatedAtMillis = nowMillis
                    )
                )
                unstuck++
            }
        }

        val pruned = dao.pruneExpiredTombstones(nowMillis)
        return SelfHealingReport(
            reconciledCommittedOutbox = reconciled,
            unstuckSendingItems = unstuck,
            failedMissingLocalMedia = missingMedia,
            prunedTombstones = pruned
        )
    }
}
