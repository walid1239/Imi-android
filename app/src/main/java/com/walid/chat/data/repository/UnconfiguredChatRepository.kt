package com.walid.chat.data.repository

import android.net.Uri
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.ConversationSignals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class UnconfiguredChatRepository : ChatRepository {
    override suspend fun getChats(): Result<List<Chat>> =
        Result.failure(IllegalStateException("مصدر المحادثات غير مربوط بعد"))

    override fun observeChats(): Flow<Result<List<Chat>>> = flow {
        emit(Result.failure(IllegalStateException("مزامنة المحادثات غير مفعّلة قبل ربط Firebase")))
    }

    override fun observeMessages(chatId: String): Flow<Result<List<ChatMessage>>> = flow {
        emit(Result.failure(IllegalStateException("مزامنة الرسائل غير مفعّلة قبل ربط Firebase")))
    }

    override fun observeConversationSignals(chatId: String, otherUid: String?): Flow<ConversationSignals> = flow {
        emit(ConversationSignals())
    }

    override suspend fun loadOlderMessages(chatId: String, before: ChatMessage): Result<List<ChatMessage>> =
        Result.failure(IllegalStateException("تحميل الرسائل الأقدم غير مفعّل قبل ربط Firebase"))

    override suspend fun sendMediaMessage(
        chatId: String,
        uri: Uri,
        contentType: String,
        fileName: String,
        sizeBytes: Long,
        caption: String
    ): Result<Unit> = Result.failure(IllegalStateException("إرسال المرفقات غير مفعّل قبل ربط Firebase"))

    override suspend fun sendVoiceNote(
        chatId: String,
        file: java.io.File,
        durationSeconds: Int,
        clientMessageId: String
    ): Result<Unit> = Result.failure(IllegalStateException("إرسال الرسائل الصوتية غير مفعّل قبل ربط Firebase"))

    override suspend fun sendMessage(chatId: String, text: String): Result<Unit> =
        Result.failure(IllegalStateException("إرسال الرسائل غير مفعّل قبل ربط Firebase"))

    override suspend fun sendMessageWithClientTracking(
        chatId: String,
        text: String,
        clientMessageId: String,
        replyToId: String?,
        replyToText: String?,
        replyToSender: String?
    ): Result<Unit> = Result.failure(IllegalStateException("إرسال الرسائل غير مفعّل قبل ربط Firebase"))

    override suspend fun updatePresence(chatId: String, online: Boolean): Result<Unit> =
        Result.failure(IllegalStateException("غير مفعّل"))

    override suspend fun markMessageDelivered(chatId: String, messageId: String): Result<Unit> =
        Result.failure(IllegalStateException("غير مفعّل"))

    override suspend fun markConversationRead(chatId: String, messageId: String): Result<Unit> =
        Result.failure(IllegalStateException("غير مفعّل"))

    override suspend fun getMediaDownloadUrl(storagePath: String): Result<String> =
        Result.failure(IllegalStateException("غير مفعّل"))

    override suspend fun setTyping(chatId: String, typing: Boolean): Result<Unit> =
        Result.failure(IllegalStateException("غير مفعّل"))

    override suspend fun addGroupParticipants(chatId: String, uids: List<String>): Result<Unit> =
        Result.failure(IllegalStateException("غير مفعّل"))

    override suspend fun removeGroupParticipant(chatId: String, targetUid: String?): Result<Unit> =
        Result.failure(IllegalStateException("غير مفعّل"))

    override suspend fun createGroupConversation(title: String, participantUids: List<String>): Result<String> =
        Result.failure(IllegalStateException("غير مفعّل"))
}
