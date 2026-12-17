package com.walid.chat.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM cached_chats ORDER BY lastMessageAtMillis DESC")
    fun observeChats(): Flow<List<CachedChatEntity>>

    @Query("SELECT * FROM cached_chats ORDER BY lastMessageAtMillis DESC")
    suspend fun getChats(): List<CachedChatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChats(chats: List<CachedChatEntity>)

    @Query("DELETE FROM cached_chats WHERE id NOT IN (:activeIds)")
    suspend fun pruneChatsNotIn(activeIds: List<String>)

    @Query("DELETE FROM cached_chats")
    suspend fun clearChats()

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId ORDER BY createdAtMillis ASC, id ASC")
    fun observeMessages(chatId: String): Flow<List<CachedMessageEntity>>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId ORDER BY createdAtMillis ASC, id ASC")
    fun pagingMessages(chatId: String): PagingSource<Int, CachedMessageEntity>

    @Query("SELECT * FROM cached_messages WHERE chatId = :chatId ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getMessages(chatId: String): List<CachedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<CachedMessageEntity>)

    @Query("UPDATE cached_messages SET text = :newText, editedAtMillis = :editedAtMillis WHERE chatId = :chatId AND id = :messageId")
    suspend fun updateMessageText(chatId: String, messageId: String, newText: String, editedAtMillis: Long)

    @Query("UPDATE cached_chats SET lastMessage = :lastMessage WHERE id = :chatId")
    suspend fun updateChatLastMessage(chatId: String, lastMessage: String)

    @Query("DELETE FROM cached_messages WHERE chatId = :chatId")
    suspend fun clearMessagesForChat(chatId: String)

    @Query("DELETE FROM cached_messages")
    suspend fun clearAllMessages()

    @Query("SELECT * FROM cached_profiles WHERE uid = :uid LIMIT 1")
    suspend fun getProfile(uid: String): CachedProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: CachedProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfiles(profiles: List<CachedProfileEntity>)

    @Query("DELETE FROM cached_profiles")
    suspend fun clearProfiles()

    // Reels bookmarks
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

    // Reels behavioral signals
    @Query("SELECT * FROM reel_behavior ORDER BY lastInteractedAtMillis DESC")
    suspend fun getAllBehaviors(): List<ReelBehaviorEntity>

    @Query("SELECT * FROM reel_behavior WHERE reelId = :reelId LIMIT 1")
    suspend fun getBehavior(reelId: String): ReelBehaviorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBehavior(behavior: ReelBehaviorEntity)

    @Query("DELETE FROM reel_behavior")
    suspend fun clearBehaviors()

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
    suspend fun clearAll() {
        clearAllMessages()
        clearChats()
        clearProfiles()
        clearBookmarks()
        clearBehaviors()
    }
}
