package com.walid.chat.core

import com.walid.chat.data.model.MessageDeliveryStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxSyncWorkerTest {
    private fun item(senderUid: String) = OutboxMessageItem(
        clientMessageId = "outbox_test-id",
        chatId = "chat-test",
        senderUid = senderUid,
        text = "رسالة اختبار",
        createdAtMillis = 1L,
        status = MessageDeliveryStatus.SENDING
    )

    @Test
    fun queuedMessageCanOnlyBeSentByItsOriginalAccount() {
        assertTrue(canSendOutboxItemForUid(item("uid-a"), "uid-a"))
        assertFalse(canSendOutboxItemForUid(item("uid-a"), "uid-b"))
        assertFalse(canSendOutboxItemForUid(item("uid-a"), ""))
    }
}
