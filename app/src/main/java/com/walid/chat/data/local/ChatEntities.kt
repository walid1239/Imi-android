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

@Entity(tableName = "cached_chats")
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
    val lastMessageAtMillis: Long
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
        lastMessageAtMillis = lastMessageAtMillis
    )

    companion object {
        fun fromDomain(chat: Chat): CachedChatEntity = CachedChatEntity(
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
            lastMessageAtMillis = chat.lastMessageAtMillis
        )
    }
}

@Entity(
    tableName = "cached_messages",
    primaryKeys = ["chatId", "id"],
    indices = [Index(value = ["chatId", "createdAtMillis"])]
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
    val editedAtMillis: Long = 0L
) {
    fun toDomain(): ChatMessage {
        val status = MessageDeliveryStatus.entries.firstOrNull { it.name == statusName }
            ?: MessageDeliveryStatus.SENT
        return ChatMessage(
            id = id,
            senderUid = senderUid,
            type = type,
            text = text,
            timestamp = timestamp,
            mediaPath = mediaPath,
            contentType = contentType,
            fileName = fileName,
            createdAt = if (createdAtMillis > 0L) Timestamp(Date(createdAtMillis)) else null,
            status = status,
            clientMessageId = clientMessageId,
            replyToId = replyToId,
            replyToText = replyToText,
            replyToSender = replyToSender,
            editedAt = if (editedAtMillis > 0L) Timestamp(Date(editedAtMillis)) else null
        )
    }

    companion object {
        fun fromDomain(chatId: String, message: ChatMessage): CachedMessageEntity = CachedMessageEntity(
            id = message.id,
            chatId = chatId,
            senderUid = message.senderUid,
            type = message.type,
            text = message.text,
            timestamp = message.timestamp,
            mediaPath = message.mediaPath,
            contentType = message.contentType,
            fileName = message.fileName,
            createdAtMillis = message.createdAt?.toDate()?.time ?: 0L,
            statusName = message.status.name,
            clientMessageId = message.clientMessageId,
            replyToId = message.replyToId,
            replyToText = message.replyToText,
            replyToSender = message.replyToSender,
            editedAtMillis = message.editedAt?.toDate()?.time ?: 0L
        )
    }
}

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
