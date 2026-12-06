package com.walid.chat.data.local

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
    suspend fun getMessages(chatId: String): List<CachedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<CachedMessageEntity>)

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
    }
}
