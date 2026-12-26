package com.walid.chat.core.messaging

import com.walid.chat.data.model.MessageDeliveryStatus
import java.util.UUID

enum class MessageSendLifecycleState {
    QUEUED,
    ENCRYPTING,
    SENDING_NETWORK,
    SENDING,
    WAITING_FOR_NETWORK,
    ACKNOWLEDGED,
    DELIVERED,
    READ,
    PERMANENT_FAILED,
    RETRYABLE_FAILED,
    PERMANENT_FAILURE,
    RETRYABLE_FAILURE;

    companion object {
        fun fromWire(name: String?): MessageSendLifecycleState? {
            if (name.isNullOrBlank()) return null
            return entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
        }
    }

    fun toUiDeliveryStatus(): String {
        return when (this) {
            QUEUED, WAITING_FOR_NETWORK -> "sending"
            ENCRYPTING, SENDING, SENDING_NETWORK -> "sending"
            ACKNOWLEDGED -> "sent"
            DELIVERED -> "delivered"
            READ -> "read"
            PERMANENT_FAILED, PERMANENT_FAILURE, RETRYABLE_FAILED, RETRYABLE_FAILURE -> "failed"
        }
    }
}

object MessageIdGenerator {
    fun generateClientMessageId(): String {
        return "imi_msg_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
    }

    fun newVoiceMessageId(): String {
        return "imi_voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
    }

    fun newOutboxMessageId(): String {
        return "outbox_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
    }

    fun sanitizeClientMessageId(rawId: String?): String {
        if (rawId.isNullOrBlank()) return generateClientMessageId()
        return rawId.trim().take(64)
    }
}

object MessageLifecycleEngine {
    fun maxDeliveryStatus(a: MessageDeliveryStatus, b: MessageDeliveryStatus): MessageDeliveryStatus {
        val rank = mapOf(
            MessageDeliveryStatus.SENDING to 0,
            MessageDeliveryStatus.SENT to 1,
            MessageDeliveryStatus.DELIVERED to 2,
            MessageDeliveryStatus.READ to 3
        )
        val rankA = rank[a] ?: 0
        val rankB = rank[b] ?: 0
        return if (rankA >= rankB) a else b
    }
}
