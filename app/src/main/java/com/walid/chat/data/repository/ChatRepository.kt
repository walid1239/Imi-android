package com.walid.chat.data.repository

import android.net.Uri
import androidx.paging.PagingData
import android.content.Context
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.ConversationSignals
import com.walid.chat.data.model.GroupKeyEnvelope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Contract for the chat data source. Implementations must not silently fall back
 * to device-local persistence when cloud operations fail.
 */
interface ChatRepository {
    suspend fun getChats(): Result<List<Chat>>
    fun observeChats(): Flow<Result<List<Chat>>>
    fun observeMessages(chatId: String): Flow<Result<List<ChatMessage>>>
    fun pagedMessages(chatId: String): Flow<PagingData<ChatMessage>> = emptyFlow()
    fun observeConversationSignals(chatId: String, otherUid: String?): Flow<ConversationSignals>
    fun observeGroupConversationSignals(chatId: String, expectedOtherMemberCount: Int): Flow<ConversationSignals> =
        observeConversationSignals(chatId, null)
    suspend fun checkVoiceNotesEnabled(): Boolean = false
    suspend fun loadOlderMessages(chatId: String, before: ChatMessage): Result<List<ChatMessage>>
    suspend fun sendMessage(chatId: String, text: String): Result<Unit>
    suspend fun sendMessageWithClientTracking(
        chatId: String,
        text: String,
        clientMessageId: String,
        replyToId: String? = null,
        replyToText: String? = null,
        replyToSender: String? = null
    ): Result<Unit>
    suspend fun sendMediaMessage(
        chatId: String,
        uri: Uri,
        contentType: String,
        fileName: String,
        sizeBytes: Long,
        caption: String = ""
    ): Result<Unit>
    suspend fun sendVoiceNote(
        chatId: String,
        file: java.io.File,
        durationSeconds: Int,
        clientMessageId: String = ""
    ): Result<Unit>
    suspend fun updatePresence(chatId: String, online: Boolean): Result<Unit>
    suspend fun markMessageDelivered(chatId: String, messageId: String): Result<Unit>
    suspend fun markConversationRead(chatId: String, messageId: String): Result<Unit>
    suspend fun getMediaDownloadUrl(storagePath: String): Result<String>
    suspend fun setTyping(chatId: String, typing: Boolean): Result<Unit>
    suspend fun addGroupParticipants(chatId: String, uids: List<String>): Result<Unit>
    suspend fun removeGroupParticipant(chatId: String, targetUid: String? = null): Result<Unit> =
        Result.failure(UnsupportedOperationException("إزالة عضو المجموعة غير مدعومة في هذا المزود."))
    suspend fun createGroupConversation(title: String, participantUids: List<String>): Result<String>
    suspend fun editMessage(chatId: String, messageId: String, newText: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("تعديل الرسائل غير مدعوم في هذا المزود."))
    suspend fun hideMessageForMe(
        chatId: String,
        messageId: String,
        clientMessageId: String? = null
    ): Result<Unit> = Result.success(Unit)
    fun observeGroupKeyEnvelopes(chatId: String): Flow<List<GroupKeyEnvelope>> = emptyFlow()
    suspend fun publishE2eePublicKey(publicKeyB64: String): Result<Unit> = Result.success(Unit)
    suspend fun ensureGroupEpochKey(
        context: Context,
        chatId: String,
        participants: List<String>,
        epoch: Int
    ): Result<ByteArray> = Result.failure(UnsupportedOperationException("Group E2EE not supported"))
    fun observeSyncGap(chatId: String): Flow<Boolean> = emptyFlow()
    suspend fun clearSyncGapFlag(chatId: String) {}
    suspend fun clearSessionState() {}
}
