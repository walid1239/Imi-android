package com.walid.chat.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.walid.chat.core.sync.ConflictResolutionEngine
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    // --- Conversations ---
    @Query("SELECT * FROM cached_chats ORDER BY lastMessageAtMillis DESC")
    fun observeChats(): Flow<List<CachedChatEntity>>

    @Query("SELECT * FROM cached_chats WHERE ownerUid = :ownerUid OR ownerUid = '' ORDER BY lastMessageAtMillis DESC")
    fun observeChatsForOwner(ownerUid: String): Flow<List<CachedChatEntity>>

    @Query("SELECT * FROM cached_chats ORDER BY lastMessageAtMillis DESC")
    suspend fun getChats(): List<CachedChatEntity>

    @Query("SELECT * FROM cached_chats WHERE ownerUid = :ownerUid OR ownerUid = '' ORDER BY lastMessageAtMillis DESC")
    suspend fun getChatsForOwner(ownerUid: String): List<CachedChatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChats(chats: List<CachedChatEntity>)

    @Query("DELETE FROM cached_chats WHERE id NOT IN (:activeIds)")
    suspend fun pruneChatsNotIn(activeIds: List<String>)

    @Query("DELETE FROM cached_chats WHERE (ownerUid = :ownerUid OR ownerUid = '') AND id NOT IN (:activeIds)")
    suspend fun pruneChatsForOwnerNotIn(ownerUid: String, activeIds: List<String>)

    @Query("DELETE FROM cached_chats")
    suspend fun clearChats()

    @Query("DELETE FROM cached_chats WHERE ownerUid = :ownerUid OR ownerUid = ''")
    suspend fun clearChatsForOwner(ownerUid: String)

    @Query("UPDATE cached_chats SET lastMessage = :lastMessage WHERE id = :chatId")
    suspend fun updateChatLastMessage(chatId: String, lastMessage: String)

    // --- Messages ---
    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId AND isDeleted = 0 ORDER BY createdAtMillis ASC, id ASC")
    fun observeMessages(chatId: String): Flow<List<CachedMessageEntity>>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId AND (ownerUid = :ownerUid OR ownerUid = '') AND isDeleted = 0 ORDER BY createdAtMillis ASC, id ASC")
    fun observeMessagesForOwner(chatId: String, ownerUid: String): Flow<List<CachedMessageEntity>>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId AND isDeleted = 0 ORDER BY createdAtMillis ASC, id ASC")
    fun pagingMessages(chatId: String): PagingSource<Int, CachedMessageEntity>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId AND (ownerUid = :ownerUid OR ownerUid = '') AND isDeleted = 0 ORDER BY createdAtMillis ASC, id ASC")
    fun pagingMessagesForOwner(chatId: String, ownerUid: String): PagingSource<Int, CachedMessageEntity>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId AND isDeleted = 0 ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getMessages(chatId: String): List<CachedMessageEntity>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId AND (ownerUid = :ownerUid OR ownerUid = '') AND isDeleted = 0 ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getMessagesForOwner(chatId: String, ownerUid: String): List<CachedMessageEntity>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId AND (ownerUid = :ownerUid OR ownerUid = '')")
    suspend fun getAllMessagesIncludingDeleted(chatId: String, ownerUid: String): List<CachedMessageEntity>

    @Query(
        "SELECT * FROM cached_messages WHERE chatId = :chatId AND (ownerUid = :ownerUid OR ownerUid = '') " +
            "AND isDeleted = 0 ORDER BY createdAtMillis DESC, id DESC LIMIT :limit OFFSET :offset"
    )
    suspend fun getMessagesPage(chatId: String, ownerUid: String, limit: Int, offset: Int): List<CachedMessageEntity>

    @Query("SELECT COUNT(*) FROM cached_messages WHERE chatId = :chatId AND isDeleted = 0")
    suspend fun countMessagesForChat(chatId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<CachedMessageEntity>)

    @Query("UPDATE cached_messages SET text = :newText, editedAtMillis = :editedAtMillis WHERE chatId = :chatId AND id = :messageId")
    suspend fun updateMessageText(chatId: String, messageId: String, newText: String, editedAtMillis: Long)

    @Query(
        "UPDATE cached_messages SET isDeleted = 1, deletedAtMillis = :deletedAtMillis " +
            "WHERE chatId = :chatId AND (id = :messageId OR clientMessageId = :messageId)"
    )
    suspend fun markMessageDeletedLocally(chatId: String, messageId: String, deletedAtMillis: Long)

    @Query("DELETE FROM cached_messages WHERE chatId = :chatId")
    suspend fun clearMessagesForChat(chatId: String)

    @Query("DELETE FROM cached_messages WHERE chatId = :chatId AND (id = :id OR clientMessageId = :id)")
    suspend fun deleteTempMessage(chatId: String, id: String)

    @Query("DELETE FROM cached_messages WHERE ownerUid = :ownerUid OR ownerUid = ''")
    suspend fun clearMessagesForOwner(ownerUid: String)

    @Query("DELETE FROM cached_messages")
    suspend fun clearAllMessages()

    // --- Outbox Operations ---
    @Query("SELECT * FROM outbox_operations WHERE ownerUid = :ownerUid ORDER BY createdAtMillis ASC")
    fun observeOutbox(ownerUid: String): Flow<List<OutboxOperationEntity>>

    @Query("SELECT * FROM outbox_operations ORDER BY createdAtMillis ASC")
    fun observeAllOutbox(): Flow<List<OutboxOperationEntity>>

    @Query("SELECT * FROM outbox_operations ORDER BY createdAtMillis ASC")
    suspend fun getAllOutbox(): List<OutboxOperationEntity>

    @Query("SELECT * FROM outbox_operations WHERE ownerUid = :ownerUid ORDER BY createdAtMillis ASC")
    suspend fun getOutboxForOwner(ownerUid: String): List<OutboxOperationEntity>

    @Query("SELECT * FROM outbox_operations WHERE ownerUid = :ownerUid AND conversationId = :conversationId ORDER BY createdAtMillis ASC")
    suspend fun getOutboxForChat(ownerUid: String, conversationId: String): List<OutboxOperationEntity>

    @Query("SELECT * FROM outbox_operations WHERE clientMessageId = :clientMessageId LIMIT 1")
    suspend fun getOutboxOperation(clientMessageId: String): OutboxOperationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOutboxOperation(op: OutboxOperationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOutboxOperations(ops: List<OutboxOperationEntity>)

    @Query("DELETE FROM outbox_operations WHERE clientMessageId = :clientMessageId")
    suspend fun deleteOutboxOperation(clientMessageId: String)

    @Query("DELETE FROM outbox_operations WHERE clientMessageId IN (:clientMessageIds)")
    suspend fun deleteOutboxOperations(clientMessageIds: List<String>)

    @Query("DELETE FROM outbox_operations WHERE ownerUid = :ownerUid")
    suspend fun clearOutboxForOwner(ownerUid: String)

    @Query("DELETE FROM outbox_operations")
    suspend fun clearAllOutbox()

    // --- Sync State ---
    @Query("SELECT * FROM sync_state WHERE ownerUid = :ownerUid AND conversationId = :conversationId LIMIT 1")
    suspend fun getSyncState(ownerUid: String, conversationId: String): SyncStateEntity?

    @Query("SELECT * FROM sync_state WHERE ownerUid = :ownerUid AND conversationId = :conversationId LIMIT 1")
    fun observeSyncState(ownerUid: String, conversationId: String): Flow<SyncStateEntity?>

    @Query("SELECT * FROM sync_state WHERE ownerUid = :ownerUid")
    suspend fun getAllSyncStatesForOwner(ownerUid: String): List<SyncStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: SyncStateEntity)

    @Query("DELETE FROM sync_state WHERE ownerUid = :ownerUid")
    suspend fun clearSyncStateForOwner(ownerUid: String)

    @Query("DELETE FROM sync_state")
    suspend fun clearAllSyncStates()

    // --- Tombstones ---
    @Query("SELECT * FROM message_tombstones WHERE ownerUid = :ownerUid AND conversationId = :conversationId")
    suspend fun getTombstonesForChat(ownerUid: String, conversationId: String): List<MessageTombstoneEntity>

    @Query("SELECT * FROM message_tombstones WHERE ownerUid = :ownerUid")
    suspend fun getTombstonesForOwner(ownerUid: String): List<MessageTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTombstone(tombstone: MessageTombstoneEntity)

    @Query("DELETE FROM message_tombstones WHERE expiresAtMillis > 0 AND expiresAtMillis < :nowMillis")
    suspend fun pruneExpiredTombstones(nowMillis: Long): Int

    @Query("DELETE FROM message_tombstones WHERE ownerUid = :ownerUid")
    suspend fun clearTombstonesForOwner(ownerUid: String)

    @Query("DELETE FROM message_tombstones")
    suspend fun clearAllTombstones()

    // --- Profiles ---
    @Query("SELECT * FROM cached_profiles WHERE uid = :uid LIMIT 1")
    suspend fun getProfile(uid: String): CachedProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: CachedProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfiles(profiles: List<CachedProfileEntity>)

    @Query("DELETE FROM cached_profiles")
    suspend fun clearProfiles()

    // --- Reels bookmarks ---
    @Query("SELECT * FROM reel_bookmarks ORDER BY savedAtMillis DESC")
    fun observeBookmarks(): Flow<List<ReelBookmarkEntity>>

    @Query("SELECT reelId FROM reel_bookmarks")
    suspend fun getBookmarkedIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: ReelBookmarkEntity)

    @Query("DELETE FROM reel_bookmarks WHERE reelId = :reelId")
    suspend fun deleteBookmark(reelId: String)

    @Query("DELETE FROM reel_bookmarks")
    suspend fun clearBookmarks()

    // --- Reels behavioral signals ---
    @Query("SELECT * FROM reel_behavior ORDER BY lastInteractedAtMillis DESC")
    suspend fun getAllBehaviors(): List<ReelBehaviorEntity>

    @Query("SELECT * FROM reel_behavior WHERE reelId = :reelId LIMIT 1")
    suspend fun getBehavior(reelId: String): ReelBehaviorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBehavior(behavior: ReelBehaviorEntity)

    @Query("DELETE FROM reel_behavior")
    suspend fun clearBehaviors()

    @Query(
        "DELETE FROM reel_behavior WHERE reelId NOT IN " +
            "(SELECT reelId FROM reel_behavior ORDER BY lastInteractedAtMillis DESC LIMIT :maxKeep)"
    )
    suspend fun pruneOldBehaviors(maxKeep: Int = 200)

    // --- Transactional Operations ---
    @Transaction
    suspend fun replaceChats(chats: List<CachedChatEntity>) {
        if (chats.isEmpty()) {
            clearChats()
        } else {
            upsertChats(chats)
            pruneChatsNotIn(chats.map { it.id })
        }
    }

    @Transaction
    suspend fun replaceChatsForOwner(ownerUid: String, chats: List<CachedChatEntity>) {
        if (chats.isEmpty()) {
            clearChatsForOwner(ownerUid)
        } else {
            upsertChats(chats)
            pruneChatsForOwnerNotIn(ownerUid, chats.map { it.id })
        }
    }

    @Transaction
    suspend fun enqueueMessageAndOutboxTransaction(
        message: CachedMessageEntity,
        outbox: OutboxOperationEntity
    ) {
        upsertMessages(listOf(message))
        upsertOutboxOperation(outbox)
    }

    @Transaction
    suspend fun commitSentMessageAndClearOutbox(
        message: CachedMessageEntity,
        clientMessageId: String
    ) {
        if (message.id != clientMessageId) {
            deleteTempMessage(message.chatId, clientMessageId)
        }
        upsertMessages(listOf(message))
        deleteOutboxOperation(clientMessageId)
    }

    @Transaction
    suspend fun applyDeltaSyncTransaction(
        ownerUid: String,
        conversationId: String,
        incomingMessages: List<CachedMessageEntity>,
        nextSyncState: SyncStateEntity
    ) {
        if (incomingMessages.isNotEmpty()) {
            val tombstones = getTombstonesForChat(ownerUid, conversationId).map { it.messageId }.toSet()
            val existingById = getAllMessagesIncludingDeleted(conversationId, ownerUid)
                .associateBy { it.id }

            val toUpsert = incomingMessages.mapNotNull { incoming ->
                val cid = incoming.clientMessageId?.takeIf { it.isNotBlank() }
                val existing = existingById[incoming.id]
                val tombstoneMatched = incoming.id in tombstones ||
                    (cid != null && cid in tombstones) ||
                    existing?.isDeleted == true
                ConflictResolutionEngine.resolveMessageConflict(
                    existing = existing,
                    incoming = incoming,
                    isTombstoned = tombstoneMatched
                )
            }

            if (toUpsert.isNotEmpty()) {
                upsertMessages(toUpsert)
            }
        }

        // Cursor advances ONLY after message upsert succeeds inside this transaction.
        upsertSyncState(nextSyncState)
    }

    @Transaction
    suspend fun recordTombstoneTransaction(tombstone: MessageTombstoneEntity) {
        upsertTombstone(tombstone)
        markMessageDeletedLocally(tombstone.conversationId, tombstone.messageId, tombstone.deletedAtMillis)
        deleteOutboxOperation(tombstone.messageId)
    }

    @Transaction
    suspend fun clearOwnerData(ownerUid: String) {
        clearMessagesForOwner(ownerUid)
        clearChatsForOwner(ownerUid)
        clearOutboxForOwner(ownerUid)
        clearSyncStateForOwner(ownerUid)
        clearTombstonesForOwner(ownerUid)
    }

    @Transaction
    suspend fun clearAll() {
        clearAllMessages()
        clearChats()
        clearAllOutbox()
        clearAllSyncStates()
        clearAllTombstones()
        clearProfiles()
        clearBookmarks()
        clearBehaviors()
    }
}
