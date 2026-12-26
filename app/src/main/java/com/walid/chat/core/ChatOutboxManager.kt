package com.walid.chat.core

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.Timestamp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.walid.chat.core.messaging.MessageErrorClassifier
import com.walid.chat.core.messaging.MessageIdGenerator
import com.walid.chat.core.messaging.MessageSendLifecycleState
import com.walid.chat.core.sync.LocalStorageCipher
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.ChatDao
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.OutboxOperationEntity
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.MessageDeliveryStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import java.text.DateFormat
import java.util.Date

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
    val replyToSender: String? = null,
    val lifecycleState: String = MessageSendLifecycleState.QUEUED.name,
    val lastErrorCode: String? = null,
    val lastErrorMessage: String? = null,
    val nextRetryAtMillis: Long = 0L,
    val permanentFailure: Boolean = false,
    val operationType: String = "TEXT_SEND",
    val localMediaPath: String? = null,
    val durationSeconds: Int = 0
) {
    fun toChatMessage(): ChatMessage {
        val date = Date(createdAtMillis)
        val timeLabel = DateFormat.getTimeInstance(DateFormat.SHORT).format(date)
        return ChatMessage(
            id = clientMessageId,
            senderUid = senderUid,
            type = if (operationType == "VOICE_SEND") "audio" else "text",
            text = text,
            timestamp = timeLabel,
            mediaPath = localMediaPath,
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
 * Thread-safe, Room-backed persistent Outbox queue with AES-256-GCM at-rest payload sealing
 * via [LocalStorageCipher] and transactional optimistic message insertion.
 *
 * Automatically migrates and wipes any pre-Phase-3.2 plaintext SharedPreferences queue once.
 */
class ChatOutboxManager internal constructor(
    context: Context,
    private val dao: ChatDao
) {
    constructor(context: Context) : this(
        context.applicationContext,
        ImiChatDatabase.getInstance(context.applicationContext).chatDao()
    )

    private val legacyPrefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val gson = Gson()
    private val listType = object : TypeToken<List<OutboxMessageItem>>() {}.type

    private val _itemsFlow = MutableStateFlow<List<OutboxMessageItem>>(emptyList())
    val itemsFlow: StateFlow<List<OutboxMessageItem>> = _itemsFlow.asStateFlow()

    init {
        migrateLegacyPrefsIfPresent()
        refreshFromStorage()
    }

    @Synchronized
    fun refreshFromStorage() {
        val loaded = runBlocking(Dispatchers.IO) {
            dao.getAllOutbox().mapNotNull(::entityToItem)
        }
        _itemsFlow.value = loaded
    }

    @Synchronized
    fun enqueue(
        chatId: String,
        senderUid: String,
        text: String,
        replyToId: String? = null,
        replyToText: String? = null,
        replyToSender: String? = null
    ): OutboxMessageItem = enqueueWithClientId(
        chatId = chatId,
        senderUid = senderUid,
        text = text,
        replyToId = replyToId,
        replyToText = replyToText,
        replyToSender = replyToSender,
        clientMessageId = null
    )

    @Synchronized
    fun enqueueWithClientId(
        chatId: String,
        senderUid: String,
        text: String,
        replyToId: String? = null,
        replyToText: String? = null,
        replyToSender: String? = null,
        clientMessageId: String? = null,
        operationType: String = "TEXT_SEND",
        localMediaPath: String? = null,
        durationSeconds: Int = 0
    ): OutboxMessageItem {
        val safeClientId = if (clientMessageId.isNullOrBlank()) {
            if (operationType == "VOICE_SEND") MessageIdGenerator.newVoiceMessageId()
            else MessageIdGenerator.newOutboxMessageId()
        } else {
            MessageIdGenerator.sanitizeClientMessageId(clientMessageId)
        }

        val existing = runBlocking(Dispatchers.IO) {
            dao.getOutboxOperation(safeClientId)?.let(::entityToItem)
        }
        if (existing != null) {
            return existing
        }

        val now = System.currentTimeMillis()
        val item = OutboxMessageItem(
            clientMessageId = safeClientId,
            chatId = chatId,
            senderUid = senderUid,
            text = text.trim(),
            createdAtMillis = now,
            retryCount = 0,
            status = MessageDeliveryStatus.SENDING,
            replyToId = replyToId,
            replyToText = replyToText,
            replyToSender = replyToSender,
            lifecycleState = MessageSendLifecycleState.QUEUED.name,
            operationType = operationType,
            localMediaPath = localMediaPath,
            durationSeconds = durationSeconds
        )

        val entity = itemToEntity(item, updatedAtMillis = now)
        val optimisticMessage = CachedMessageEntity.fromDomain(
            chatId = chatId,
            message = item.toChatMessage(),
            fallbackNowMillis = now,
            ownerUid = senderUid,
            hasPendingWrites = true
        ).copy(
            clientCreatedAtMillis = now,
            lifecycleState = MessageSendLifecycleState.QUEUED.name
        )

        val updatedList = runBlocking(Dispatchers.IO) {
            dao.enqueueMessageAndOutboxTransaction(optimisticMessage, entity)
            dao.getAllOutbox().mapNotNull(::entityToItem)
        }
        _itemsFlow.value = updatedList
        return item
    }

    @Synchronized
    fun getPendingMessages(
        chatId: String? = null,
        senderUid: String? = null
    ): List<OutboxMessageItem> {
        val all = runBlocking(Dispatchers.IO) {
            when {
                senderUid != null && chatId != null ->
                    dao.getOutboxForChat(senderUid, chatId).mapNotNull(::entityToItem)
                senderUid != null ->
                    dao.getOutboxForOwner(senderUid).mapNotNull(::entityToItem)
                else ->
                    dao.getAllOutbox().mapNotNull(::entityToItem)
            }
        }
        return all
            .filter { item ->
                (chatId == null || item.chatId == chatId) &&
                    (senderUid == null || item.senderUid == senderUid)
            }
            .sortedBy { it.createdAtMillis }
    }

    @Synchronized
    fun getReadyToSendMessages(
        senderUid: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
        maxRetries: Int = DEFAULT_MAX_RETRIES
    ): List<OutboxMessageItem> {
        return getPendingMessages(senderUid = senderUid).filter { item ->
            !item.permanentFailure &&
                item.retryCount < maxRetries &&
                item.lifecycleState != MessageSendLifecycleState.SENDING.name &&
                item.lifecycleState != MessageSendLifecycleState.SENDING_NETWORK.name &&
                (item.status != MessageDeliveryStatus.FAILED || nowMillis >= item.nextRetryAtMillis)
        }
    }

    /**
     * Atomically transitions a queued/retryable outbox item into `SENDING`.
     * Returns `false` if another worker/foreground call already owns the send or the item is permanent-failed.
     */
    @Synchronized
    fun claimForSending(clientMessageId: String): Boolean {
        var claimed = false
        val updatedList = runBlocking(Dispatchers.IO) {
            val existingEntity = dao.getOutboxOperation(clientMessageId) ?: return@runBlocking null
            val existingItem = entityToItem(existingEntity) ?: return@runBlocking null
            if (existingItem.permanentFailure) return@runBlocking null
            if (existingItem.lifecycleState == MessageSendLifecycleState.SENDING.name ||
                existingItem.lifecycleState == MessageSendLifecycleState.SENDING_NETWORK.name
            ) {
                return@runBlocking null
            }
            val next = existingItem.copy(
                status = MessageDeliveryStatus.SENDING,
                lifecycleState = MessageSendLifecycleState.SENDING.name
            )
            dao.upsertOutboxOperation(itemToEntity(next, updatedAtMillis = System.currentTimeMillis()))
            claimed = true
            dao.getAllOutbox().mapNotNull(::entityToItem)
        }
        if (updatedList != null) {
            _itemsFlow.value = updatedList
        }
        return claimed
    }

    @Synchronized
    fun markSending(clientMessageId: String) {
        updateItem(clientMessageId) { existing ->
            existing.copy(
                status = MessageDeliveryStatus.SENDING,
                lifecycleState = MessageSendLifecycleState.SENDING.name
            )
        }
    }

    @Synchronized
    fun markWaitingForNetwork(clientMessageId: String) {
        updateItem(clientMessageId) { existing ->
            existing.copy(
                status = MessageDeliveryStatus.SENDING,
                lifecycleState = MessageSendLifecycleState.WAITING_FOR_NETWORK.name
            )
        }
    }

    @Synchronized
    fun markFailed(clientMessageId: String) {
        markFailed(clientMessageId, throwable = null)
    }

    @Synchronized
    fun markFailed(
        clientMessageId: String,
        throwable: Throwable?,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        updateItem(clientMessageId) { existing ->
            val nextRetryCount = existing.retryCount + 1
            val classified = throwable?.let { MessageErrorClassifier.classify(it) }
            val isPermanent = classified != null && !classified.isRetryable
            val jitter = ((existing.clientMessageId.hashCode() and 0xFF) / 255.0)
            val delayMs = MessageErrorClassifier.computeRetryDelayMs(
                retryCount = nextRetryCount,
                jitter = jitter,
                retryAfterMs = classified?.retryAfterMs
            )
            val lifecycle = if (isPermanent) {
                MessageSendLifecycleState.PERMANENT_FAILURE
            } else {
                MessageSendLifecycleState.RETRYABLE_FAILURE
            }
            existing.copy(
                status = MessageDeliveryStatus.FAILED,
                retryCount = nextRetryCount,
                lifecycleState = lifecycle.name,
                lastErrorCode = classified?.code?.toString(),
                lastErrorMessage = classified?.userHintAr,
                nextRetryAtMillis = if (isPermanent) Long.MAX_VALUE else nowMillis + delayMs,
                permanentFailure = isPermanent
            )
        }
    }

    @Synchronized
    fun retry(clientMessageId: String) {
        updateItem(clientMessageId) { existing ->
            existing.copy(
                status = MessageDeliveryStatus.SENDING,
                lifecycleState = MessageSendLifecycleState.QUEUED.name,
                lastErrorCode = null,
                lastErrorMessage = null,
                nextRetryAtMillis = 0L,
                permanentFailure = false
            )
        }
    }

    @Synchronized
    fun remove(clientMessageId: String) {
        val updatedList = runBlocking(Dispatchers.IO) {
            dao.deleteOutboxOperation(clientMessageId)
            dao.getAllOutbox().mapNotNull(::entityToItem)
        }
        _itemsFlow.value = updatedList
    }

    @Synchronized
    fun clearForOwner(ownerUid: String) {
        if (ownerUid.isBlank()) return
        val updatedList = runBlocking(Dispatchers.IO) {
            dao.clearOutboxForOwner(ownerUid)
            dao.getAllOutbox().mapNotNull(::entityToItem)
        }
        _itemsFlow.value = updatedList
    }

    @Synchronized
    fun clearAll() {
        runBlocking(Dispatchers.IO) {
            dao.clearAllOutbox()
        }
        legacyPrefs.edit().clear().apply()
        _itemsFlow.value = emptyList()
    }

    private fun updateItem(
        clientMessageId: String,
        transform: (OutboxMessageItem) -> OutboxMessageItem
    ) {
        val updatedList = runBlocking(Dispatchers.IO) {
            val existingEntity = dao.getOutboxOperation(clientMessageId) ?: return@runBlocking null
            val existingItem = entityToItem(existingEntity) ?: return@runBlocking null
            val transformed = transform(existingItem)
            val nextEntity = itemToEntity(transformed, updatedAtMillis = System.currentTimeMillis())
            dao.upsertOutboxOperation(nextEntity)
            dao.getAllOutbox().mapNotNull(::entityToItem)
        }
        if (updatedList != null) {
            _itemsFlow.value = updatedList
        }
    }

    private fun itemToEntity(
        item: OutboxMessageItem,
        updatedAtMillis: Long = System.currentTimeMillis()
    ): OutboxOperationEntity {
        val opType = (item.operationType as String?).takeUnless { it.isNullOrBlank() } ?: "TEXT_SEND"
        val stateStr = (item.lifecycleState as String?).takeUnless { it.isNullOrBlank() }
            ?: (item.status?.name ?: MessageSendLifecycleState.QUEUED.name)
        val sealedText = LocalStorageCipher.seal(item.senderUid, item.clientMessageId, item.text)
        val sealedReply = item.replyToText?.let {
            LocalStorageCipher.seal(item.senderUid, "${item.clientMessageId}:reply", it)
        }
        return OutboxOperationEntity(
            clientMessageId = item.clientMessageId,
            ownerUid = item.senderUid,
            conversationId = item.chatId,
            operationType = opType,
            sealedPayload = sealedText,
            sealedReplyText = sealedReply,
            replyToId = item.replyToId,
            replyToSender = item.replyToSender,
            localMediaPath = item.localMediaPath,
            durationSeconds = item.durationSeconds,
            state = stateStr,
            retryCount = item.retryCount,
            nextRetryAtMillis = item.nextRetryAtMillis,
            lastErrorCode = item.lastErrorCode,
            lastErrorMessage = item.lastErrorMessage,
            createdAtMillis = item.createdAtMillis,
            updatedAtMillis = updatedAtMillis
        )
    }

    private fun entityToItem(entity: OutboxOperationEntity): OutboxMessageItem? {
        val plaintext = if (LocalStorageCipher.isCiphertextEnvelope(entity.sealedPayload)) {
            LocalStorageCipher.unseal(entity.ownerUid, entity.clientMessageId, entity.sealedPayload)
        } else {
            entity.sealedPayload
        } ?: return null

        val plainReply = entity.sealedReplyText?.let { raw ->
            if (LocalStorageCipher.isCiphertextEnvelope(raw)) {
                LocalStorageCipher.unseal(entity.ownerUid, "${entity.clientMessageId}:reply", raw)
            } else {
                raw
            }
        }

        val opType = (entity.operationType as String?).takeUnless { it.isNullOrBlank() } ?: "TEXT_SEND"
        val stateName = (entity.state as String?).takeUnless { it.isNullOrBlank() } ?: MessageSendLifecycleState.QUEUED.name
        val parsedLifecycle = MessageSendLifecycleState.fromWire(stateName)
            ?: MessageSendLifecycleState.QUEUED
        val uiStatus = parsedLifecycle.toUiDeliveryStatus()

        val deliveryStatus = when (uiStatus) {
            "delivered" -> MessageDeliveryStatus.DELIVERED
            "read" -> MessageDeliveryStatus.READ
            "failed" -> MessageDeliveryStatus.FAILED
            else -> MessageDeliveryStatus.SENDING
        }

        return OutboxMessageItem(
            clientMessageId = entity.clientMessageId,
            chatId = entity.conversationId,
            senderUid = entity.ownerUid,
            text = plaintext,
            createdAtMillis = entity.createdAtMillis,
            retryCount = entity.retryCount,
            status = deliveryStatus,
            replyToId = entity.replyToId,
            replyToText = plainReply,
            replyToSender = entity.replyToSender,
            lifecycleState = parsedLifecycle.name,
            lastErrorCode = entity.lastErrorCode,
            lastErrorMessage = entity.lastErrorMessage,
            nextRetryAtMillis = entity.nextRetryAtMillis,
            permanentFailure = parsedLifecycle == MessageSendLifecycleState.PERMANENT_FAILURE,
            operationType = opType,
            localMediaPath = entity.localMediaPath,
            durationSeconds = entity.durationSeconds
        )
    }

    private fun migrateLegacyPrefsIfPresent() {
        val legacyJson = legacyPrefs.getString(KEY_OUTBOX_LIST, null) ?: return
        val legacyItems = runCatching {
            gson.fromJson<List<OutboxMessageItem>>(legacyJson, listType).orEmpty()
        }.getOrDefault(emptyList())
        if (legacyItems.isNotEmpty()) {
            runBlocking(Dispatchers.IO) {
                val entities = legacyItems.map { rawItem ->
                    val opType = (rawItem.operationType as String?).takeUnless { it.isNullOrBlank() } ?: "TEXT_SEND"
                    val lifeState = (rawItem.lifecycleState as String?).takeUnless { it.isNullOrBlank() } ?: MessageSendLifecycleState.QUEUED.name
                    val uiStatus = rawItem.status ?: MessageDeliveryStatus.SENDING
                    val normalized = rawItem.copy(
                        operationType = opType,
                        lifecycleState = lifeState,
                        status = uiStatus
                    )
                    itemToEntity(normalized, updatedAtMillis = normalized.createdAtMillis)
                }
                dao.upsertOutboxOperations(entities)
            }
        }
        legacyPrefs.edit().remove(KEY_OUTBOX_LIST).apply()
    }

    companion object {
        private const val PREFS_NAME = "imi_chat_outbox"
        private const val KEY_OUTBOX_LIST = "outbox_messages_list"
        const val DEFAULT_MAX_RETRIES = 5

        @Volatile
        private var instance: ChatOutboxManager? = null

        fun getInstance(context: Context): ChatOutboxManager {
            return instance ?: synchronized(this) {
                instance ?: ChatOutboxManager(context.applicationContext).also { instance = it }
            }
        }

        internal fun resetInstanceForTests() {
            synchronized(this) {
                instance = null
            }
        }
    }
}
