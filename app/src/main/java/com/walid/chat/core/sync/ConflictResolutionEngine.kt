package com.walid.chat.core.sync

import com.walid.chat.core.messaging.MessageLifecycleEngine
import com.walid.chat.data.local.CachedChatEntity
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.model.MessageDeliveryStatus

/**
 * Rule-based deterministic conflict resolver for offline-first chat synchronization.
 *
 * Precedence guarantees:
 * 1. Locally deleted messages (tombstones) NEVER resurrect from stale server/cache snapshots.
 * 2. Server-committed messages override provisional `hasPendingWrites` rows.
 * 3. Delivery receipts (`SENDING -> SENT -> DELIVERED -> READ`) are strictly monotonic.
 * 4. Edited message payloads resolve via max(`editedAtMillis`).
 */
object ConflictResolutionEngine {

    fun resolveMessageConflict(
        existing: CachedMessageEntity?,
        incoming: CachedMessageEntity,
        isTombstoned: Boolean = false
    ): CachedMessageEntity? {
        if (isTombstoned || existing?.isDeleted == true || incoming.isDeleted) {
            return null
        }
        if (existing == null) return incoming

        val existingStatus = MessageDeliveryStatus.entries.firstOrNull { it.name == existing.statusName }
            ?: MessageDeliveryStatus.SENT
        val incomingStatus = MessageDeliveryStatus.entries.firstOrNull { it.name == incoming.statusName }
            ?: MessageDeliveryStatus.SENT

        val mergedStatus = if (!incoming.hasPendingWrites && existing.hasPendingWrites) {
            MessageLifecycleEngine.maxDeliveryStatus(MessageDeliveryStatus.SENT, incomingStatus)
        } else {
            MessageLifecycleEngine.maxDeliveryStatus(existingStatus, incomingStatus)
        }

        val preferIncomingContent = when {
            !incoming.hasPendingWrites && existing.hasPendingWrites -> true
            incoming.editedAtMillis > existing.editedAtMillis -> true
            existing.editedAtMillis > incoming.editedAtMillis -> false
            !incoming.hasPendingWrites -> true
            else -> false
        }

        val mergedEditedAt = maxOf(existing.editedAtMillis, incoming.editedAtMillis)
        val mergedPending = existing.hasPendingWrites && incoming.hasPendingWrites
        val mergedCreatedAt = when {
            !incoming.hasPendingWrites && incoming.createdAtMillis > 0L -> incoming.createdAtMillis
            existing.createdAtMillis > 0L -> existing.createdAtMillis
            else -> incoming.createdAtMillis
        }
        val mergedOwner = incoming.ownerUid.ifBlank { existing.ownerUid }

        return incoming.copy(
            text = if (preferIncomingContent) incoming.text else existing.text,
            timestamp = incoming.timestamp.ifBlank { existing.timestamp },
            mediaPath = incoming.mediaPath ?: existing.mediaPath,
            contentType = incoming.contentType ?: existing.contentType,
            fileName = incoming.fileName ?: existing.fileName,
            editedAtMillis = mergedEditedAt,
            statusName = mergedStatus.name,
            hasPendingWrites = mergedPending,
            createdAtMillis = mergedCreatedAt,
            ownerUid = mergedOwner,
            lifecycleState = if (!mergedPending) mergedStatus.name else existing.lifecycleState
        )
    }

    fun resolveConversationConflict(
        existing: CachedChatEntity?,
        incoming: CachedChatEntity
    ): CachedChatEntity {
        if (existing == null) return incoming
        val keepExistingLatest = existing.lastMessageAtMillis > incoming.lastMessageAtMillis
        return incoming.copy(
            title = incoming.title.ifBlank { existing.title },
            otherPhotoPath = incoming.otherPhotoPath ?: existing.otherPhotoPath,
            lastMessage = if (keepExistingLatest) existing.lastMessage else incoming.lastMessage,
            timestamp = if (keepExistingLatest) existing.timestamp else incoming.timestamp,
            lastMessageAtMillis = maxOf(existing.lastMessageAtMillis, incoming.lastMessageAtMillis),
            lastSyncedAtMillis = maxOf(existing.lastSyncedAtMillis, incoming.lastSyncedAtMillis),
            ownerUid = incoming.ownerUid.ifBlank { existing.ownerUid }
        )
    }
}
