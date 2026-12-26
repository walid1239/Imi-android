package com.walid.chat.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.google.firebase.Timestamp
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.MessageDeliveryStatus
import com.walid.chat.data.model.PublicProfile
import java.util.Date

@Entity(
    tableName = "cached_chats",
    indices = [Index(value = ["ownerUid", "lastMessageAtMillis"])]
)
data class CachedChatEntity(
    @PrimaryKey val id: String,
    val title: String,
    val lastMessage: String,
    val timestamp: String,
    val unreadCount: Int,
    val type: String,
    val participantsCsv: String,
    val adminsCsv: String,
    val otherUid: String?,
    val otherPhotoPath: String?,
    val lastMessageAtMillis: Long,
    val ownerUid: String = "",
    val lastSyncedAtMillis: Long = 0L,
    val keyEpoch: Int = 1
) {
    fun toDomain(): Chat = Chat(
        id = id,
        title = title,
        lastMessage = lastMessage,
        timestamp = timestamp,
        unreadCount = unreadCount,
        type = type,
        participants = participantsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        admins = adminsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        otherUid = otherUid,
        otherPhotoPath = otherPhotoPath,
        lastMessageAtMillis = lastMessageAtMillis,
        keyEpoch = keyEpoch.coerceAtLeast(1)
    )

    companion object {
        fun fromDomain(
            chat: Chat,
            ownerUid: String = "",
            lastSyncedAtMillis: Long = System.currentTimeMillis()
        ): CachedChatEntity = CachedChatEntity(
            id = chat.id,
            title = chat.title,
            lastMessage = chat.lastMessage,
            timestamp = chat.timestamp,
            unreadCount = chat.unreadCount,
            type = chat.type,
            participantsCsv = chat.participants.joinToString(","),
            adminsCsv = chat.admins.joinToString(","),
            otherUid = chat.otherUid,
            otherPhotoPath = chat.otherPhotoPath,
            lastMessageAtMillis = chat.lastMessageAtMillis,
            ownerUid = ownerUid,
            lastSyncedAtMillis = lastSyncedAtMillis,
            keyEpoch = chat.keyEpoch.coerceAtLeast(1)
        )
    }
}

@Entity(
    tableName = "cached_messages",
    primaryKeys = ["chatId", "id"],
    indices = [
        Index(value = ["chatId", "createdAtMillis"]),
        Index(value = ["ownerUid", "chatId", "createdAtMillis"])
    ]
)
data class CachedMessageEntity(
    val id: String,
    val chatId: String,
    val senderUid: String,
    val type: String,
    val text: String,
    val timestamp: String,
    val mediaPath: String?,
    val contentType: String?,
    val fileName: String?,
    val createdAtMillis: Long,
    val statusName: String,
    val clientMessageId: String?,
    val replyToId: String?,
    val replyToText: String?,
    val replyToSender: String?,
    val editedAtMillis: Long = 0L,
    val clientCreatedAtMillis: Long = 0L,
    val lifecycleState: String = "SENT",
    val ownerUid: String = "",
    val hasPendingWrites: Boolean = false,
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long = 0L
) {
    fun toDomain(): ChatMessage {
        val status = MessageDeliveryStatus.entries.firstOrNull { it.name == statusName }
            ?: MessageDeliveryStatus.SENT
        val effectiveMillis = createdAtMillis.takeIf { it > 0L } ?: clientCreatedAtMillis
        return ChatMessage(
            id = id,
            senderUid = senderUid,
            type = type,
            text = text,
            timestamp = timestamp,
            mediaPath = mediaPath,
            contentType = contentType,
            fileName = fileName,
            createdAt = if (effectiveMillis > 0L) Timestamp(Date(effectiveMillis)) else null,
            status = status,
            clientMessageId = clientMessageId,
            replyToId = replyToId,
            replyToText = replyToText,
            replyToSender = replyToSender,
            editedAt = if (editedAtMillis > 0L) Timestamp(Date(editedAtMillis)) else null
        )
    }

    companion object {
        fun fromDomain(
            chatId: String,
            message: ChatMessage,
            fallbackNowMillis: Long = System.currentTimeMillis(),
            ownerUid: String = "",
            hasPendingWrites: Boolean = false
        ): CachedMessageEntity {
            val serverMillis = message.createdAt?.toDate()?.time ?: 0L
            val safeMillis = if (serverMillis > 0L) serverMillis else fallbackNowMillis.coerceAtLeast(1L)
            val lifecycle = when (message.status) {
                MessageDeliveryStatus.SENDING -> "SENDING"
                MessageDeliveryStatus.SENT -> "SENT"
                MessageDeliveryStatus.DELIVERED -> "DELIVERED"
                MessageDeliveryStatus.READ -> "READ"
                MessageDeliveryStatus.FAILED -> "RETRYABLE_FAILURE"
            }
            return CachedMessageEntity(
                id = message.id,
                chatId = chatId,
                senderUid = message.senderUid,
                type = message.type,
                text = message.text,
                timestamp = message.timestamp,
                mediaPath = message.mediaPath,
                contentType = message.contentType,
                fileName = message.fileName,
                createdAtMillis = safeMillis,
                statusName = message.status.name,
                clientMessageId = message.clientMessageId,
                replyToId = message.replyToId,
                replyToText = message.replyToText,
                replyToSender = message.replyToSender,
                editedAtMillis = message.editedAt?.toDate()?.time ?: 0L,
                clientCreatedAtMillis = if (serverMillis > 0L) 0L else safeMillis,
                lifecycleState = lifecycle,
                ownerUid = ownerUid,
                hasPendingWrites = hasPendingWrites,
                isDeleted = false,
                deletedAtMillis = 0L
            )
        }
    }
}

@Entity(
    tableName = "outbox_operations",
    indices = [
        Index(value = ["ownerUid", "state", "nextRetryAtMillis"]),
        Index(value = ["ownerUid", "conversationId", "createdAtMillis"])
    ]
)
data class OutboxOperationEntity(
    @PrimaryKey val clientMessageId: String,
    val ownerUid: String,
    val conversationId: String,
    val operationType: String = "TEXT_SEND",
    val sealedPayload: String,
    val sealedReplyText: String? = null,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val localMediaPath: String? = null,
    val durationSeconds: Int = 0,
    val state: String = "QUEUED",
    val retryCount: Int = 0,
    val nextRetryAtMillis: Long = 0L,
    val lastErrorCode: String? = null,
    val lastErrorMessage: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "sync_state",
    primaryKeys = ["ownerUid", "conversationId"]
)
data class SyncStateEntity(
    val ownerUid: String,
    val conversationId: String,
    val lastSyncedServerAtMillis: Long = 0L,
    val lastSyncedMessageId: String? = null,
    val oldestLoadedAtMillis: Long = 0L,
    val gapDetected: Boolean = false,
    val consecutiveErrors: Int = 0,
    val updatedAtMillis: Long = 0L
)

@Entity(
    tableName = "message_tombstones",
    primaryKeys = ["ownerUid", "conversationId", "messageId"],
    indices = [Index(value = ["expiresAtMillis"])]
)
data class MessageTombstoneEntity(
    val ownerUid: String,
    val conversationId: String,
    val messageId: String,
    val scope: String = "me",
    val deletedAtMillis: Long,
    val expiresAtMillis: Long
)

@Entity(tableName = "cached_profiles")
data class CachedProfileEntity(
    @PrimaryKey val uid: String,
    val displayName: String,
    val username: String?,
    val photoPath: String?,
    val city: String?,
    val followersCount: Int,
    val updatedAtMillis: Long
) {
    fun toDomain(): PublicProfile = PublicProfile(
        uid = uid,
        displayName = displayName,
        photoPath = photoPath,
        city = city,
        username = username,
        followersCount = followersCount
    )

    companion object {
        fun fromDomain(profile: PublicProfile, nowMillis: Long = System.currentTimeMillis()): CachedProfileEntity =
            CachedProfileEntity(
                uid = profile.uid,
                displayName = profile.displayName,
                username = profile.username,
                photoPath = profile.photoPath,
                city = profile.city,
                followersCount = profile.followersCount,
                updatedAtMillis = nowMillis
            )
    }
}

@Entity(tableName = "reel_bookmarks")
data class ReelBookmarkEntity(
    @PrimaryKey val reelId: String,
    val authorUid: String,
    val authorHandle: String,
    val caption: String,
    val videoUrl: String,
    val thumbnailUrl: String?,
    val likesCount: Int,
    val viewsCount: Int,
    val savedAtMillis: Long
)

@Entity(tableName = "reel_behavior")
data class ReelBehaviorEntity(
    @PrimaryKey val reelId: String,
    val authorUid: String,
    val tagsCsv: String,
    val totalWatchMs: Long,
    val maxCompletionRatio: Float,
    val skipCount: Int,
    val liked: Boolean,
    val commented: Boolean,
    val shared: Boolean,
    val bookmarked: Boolean,
    val lastInteractedAtMillis: Long
)
