package com.walid.chat.core

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.Timestamp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.MessageDeliveryStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.DateFormat
import java.util.Date
import java.util.UUID

data class OutboxMessageItem(
    val clientMessageId: String,
    val chatId: String,
    val senderUid: String,
    val text: String,
    val createdAtMillis: Long,
    val retryCount: Int = 0,
    val status: MessageDeliveryStatus = MessageDeliveryStatus.SENDING,
    val replyToId: String? = null,
    val replyToText: String? = null,
    val replyToSender: String? = null
) {
    fun toChatMessage(): ChatMessage {
        val date = Date(createdAtMillis)
        val timeLabel = DateFormat.getTimeInstance(DateFormat.SHORT).format(date)
        return ChatMessage(
            id = clientMessageId,
            senderUid = senderUid,
            type = "text",
            text = text,
            timestamp = timeLabel,
            createdAt = Timestamp(date),
            status = status,
            clientMessageId = clientMessageId,
            replyToId = replyToId,
            replyToText = replyToText,
            replyToSender = replyToSender
        )
    }
}

/**
 * Thread-safe, SharedPreferences-backed Outbox queue.
 * Ensures messages created offline or during network hiccups are stored persistently,
 * delivered in FIFO order, and presented optimistically in the chat UI.
 */
class ChatOutboxManager(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val gson = Gson()
    private val listType = object : TypeToken<List<OutboxMessageItem>>() {}.type

    private val _itemsFlow = MutableStateFlow<List<OutboxMessageItem>>(loadAll())
    val itemsFlow: StateFlow<List<OutboxMessageItem>> = _itemsFlow.asStateFlow()

    @Synchronized
    fun enqueue(
        chatId: String,
        senderUid: String,
        text: String,
        replyToId: String? = null,
        replyToText: String? = null,
        replyToSender: String? = null
    ): OutboxMessageItem {
        val clientMessageId = "outbox_${UUID.randomUUID()}"
        val item = OutboxMessageItem(
            clientMessageId = clientMessageId,
            chatId = chatId,
            senderUid = senderUid,
            text = text.trim(),
            createdAtMillis = System.currentTimeMillis(),
            retryCount = 0,
            status = MessageDeliveryStatus.SENDING,
            replyToId = replyToId,
            replyToText = replyToText,
            replyToSender = replyToSender
        )
        val current = loadAll().toMutableList()
        current.add(item)
        saveAll(current)
        return item
    }

    @Synchronized
    fun getPendingMessages(chatId: String? = null): List<OutboxMessageItem> {
        val all = loadAll()
        return if (chatId != null) {
            all.filter { it.chatId == chatId }
        } else {
            all
        }
    }

    @Synchronized
    fun markSending(clientMessageId: String) {
        updateStatus(clientMessageId, MessageDeliveryStatus.SENDING)
    }

    @Synchronized
    fun markFailed(clientMessageId: String) {
        val current = loadAll().toMutableList()
        val index = current.indexOfFirst { it.clientMessageId == clientMessageId }
        if (index >= 0) {
            val existing = current[index]
            current[index] = existing.copy(
                status = MessageDeliveryStatus.FAILED,
                retryCount = existing.retryCount + 1
            )
            saveAll(current)
        }
    }

    @Synchronized
    fun retry(clientMessageId: String) {
        val current = loadAll().toMutableList()
        val index = current.indexOfFirst { it.clientMessageId == clientMessageId }
        if (index >= 0) {
            current[index] = current[index].copy(status = MessageDeliveryStatus.SENDING)
            saveAll(current)
        }
    }

    @Synchronized
    fun remove(clientMessageId: String) {
        val current = loadAll().toMutableList()
        val removed = current.removeAll { it.clientMessageId == clientMessageId }
        if (removed) {
            saveAll(current)
        }
    }

    @Synchronized
    fun clearAll() {
        saveAll(emptyList())
    }

    @Synchronized
    fun clearForUid(uid: String) {
        if (uid.isBlank()) return
        saveAll(loadAll().filterNot { it.senderUid == uid })
    }

    private fun updateStatus(clientMessageId: String, status: MessageDeliveryStatus) {
        val current = loadAll().toMutableList()
        val index = current.indexOfFirst { it.clientMessageId == clientMessageId }
        if (index >= 0) {
            current[index] = current[index].copy(status = status)
            saveAll(current)
        }
    }

    private fun loadAll(): List<OutboxMessageItem> {
        val json = prefs.getString(KEY_OUTBOX_LIST, null) ?: return emptyList()
        return try {
            gson.fromJson<List<OutboxMessageItem>>(json, listType) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAll(list: List<OutboxMessageItem>) {
        val json = gson.toJson(list)
        prefs.edit().putString(KEY_OUTBOX_LIST, json).apply()
        _itemsFlow.value = list
    }

    companion object {
        private const val PREFS_NAME = "imi_chat_outbox"
        private const val KEY_OUTBOX_LIST = "outbox_messages_list"

        @Volatile
        private var instance: ChatOutboxManager? = null

        fun getInstance(context: Context): ChatOutboxManager {
            return instance ?: synchronized(this) {
                instance ?: ChatOutboxManager(context.applicationContext).also { instance = it }
            }
        }
    }
}


internal fun visibleOutboxItemsForAccount(
    items: List<OutboxMessageItem>,
    chatId: String,
    uid: String
): List<OutboxMessageItem> = items.filter { it.chatId == chatId && it.senderUid == uid }
