package com.walid.chat.core

import androidx.test.core.app.ApplicationProvider
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.MessageDeliveryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
class ChatMessagingSmoothnessTest {

    private lateinit var outboxManager: ChatOutboxManager

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        outboxManager = ChatOutboxManager(context)
        outboxManager.clearAll()
        ActiveChatTracker.setActiveChat(null)
    }

    @Test
    fun outboxEnqueuesMessageWithUniqueIdAndPendingStatus() {
        val item = outboxManager.enqueue(
            chatId = "conv_123",
            senderUid = "user_abc",
            text = "السلام عليكم",
            replyToId = "prev_msg_9",
            replyToText = "وعليكم السلام",
            replyToSender = "خالد"
        )

        assertNotNull(item.clientMessageId)
        assertTrue(item.clientMessageId.startsWith("outbox_"))
        assertEquals(MessageDeliveryStatus.SENDING, item.status)
        assertEquals("السلام عليكم", item.text)
        assertEquals("prev_msg_9", item.replyToId)

        val pending = outboxManager.getPendingMessages("conv_123")
        assertEquals(1, pending.size)
        assertEquals(item.clientMessageId, pending[0].clientMessageId)

        val chatMsg = item.toChatMessage()
        assertEquals(item.clientMessageId, chatMsg.id)
        assertEquals("السلام عليكم", chatMsg.text)
        assertEquals(MessageDeliveryStatus.SENDING, chatMsg.status)
    }

    @Test
    fun outboxMarksFailedAndRetries() {
        val item = outboxManager.enqueue(
            chatId = "conv_456",
            senderUid = "user_abc",
            text = "رسالة تجريبية"
        )

        outboxManager.markFailed(item.clientMessageId)
        var pending = outboxManager.getPendingMessages("conv_456")
        assertEquals(MessageDeliveryStatus.FAILED, pending[0].status)
        assertEquals(1, pending[0].retryCount)

        outboxManager.retry(item.clientMessageId)
        pending = outboxManager.getPendingMessages("conv_456")
        assertEquals(MessageDeliveryStatus.SENDING, pending[0].status)

        outboxManager.remove(item.clientMessageId)
        pending = outboxManager.getPendingMessages("conv_456")
        assertTrue(pending.isEmpty())
    }

    @Test
    fun dateDividerLabelsCorrectlyForTodayAndYesterday() {
        val now = System.currentTimeMillis()
        assertEquals("اليوم", ChatDateUtils.getDateDividerLabel(now))

        val yesterdayCal = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, -1)
        }
        assertEquals("أمس", ChatDateUtils.getDateDividerLabel(yesterdayCal.timeInMillis))
    }

    @Test
    fun consecutiveMessagesGroupedWithinTwoMinutes() {
        val now = System.currentTimeMillis()
        val msg1 = ChatMessage(
            id = "m1",
            senderUid = "u1",
            type = "text",
            createdAt = com.google.firebase.Timestamp(java.util.Date(now))
        )
        val msg2 = ChatMessage(
            id = "m2",
            senderUid = "u1",
            type = "text",
            createdAt = com.google.firebase.Timestamp(java.util.Date(now + 60_000L)) // 1 min later
        )
        val msg3 = ChatMessage(
            id = "m3",
            senderUid = "u2", // Different sender
            type = "text",
            createdAt = com.google.firebase.Timestamp(java.util.Date(now + 80_000L))
        )
        val msg4 = ChatMessage(
            id = "m4",
            senderUid = "u1",
            type = "text",
            createdAt = com.google.firebase.Timestamp(java.util.Date(now + 300_000L)) // 5 mins later
        )

        assertTrue(ChatDateUtils.isConsecutive(msg1, msg2))
        assertFalse(ChatDateUtils.isConsecutive(msg2, msg3))
        assertFalse(ChatDateUtils.isConsecutive(msg1, msg4))
    }

    @Test
    fun activeChatTrackerSuppressesActiveConversation() {
        ActiveChatTracker.setActiveChat("chat_room_77")
        assertTrue(ActiveChatTracker.isChatActive("chat_room_77"))
        assertFalse(ActiveChatTracker.isChatActive("chat_room_88"))

        ActiveChatTracker.setActiveChat(null)
        assertFalse(ActiveChatTracker.isChatActive("chat_room_77"))
    }

    @Test
    fun localMessagePreferencesHidesMessageForUser() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val uid = "user_me"
        val msgId = "secret_msg_101"

        assertFalse(LocalMessagePreferences.isMessageHidden(context, uid, msgId))
        LocalMessagePreferences.hideMessage(context, uid, msgId)
        assertTrue(LocalMessagePreferences.isMessageHidden(context, uid, msgId))

        // Partitioned by user
        assertFalse(LocalMessagePreferences.isMessageHidden(context, "other_user", msgId))
    }

    @Test
    fun outboxFiltersPendingMessagesBySenderUid() {
        val itemA = outboxManager.enqueue(
            chatId = "conv_shared",
            senderUid = "uid_a",
            text = "من الحساب الأول"
        )
        val itemB = outboxManager.enqueue(
            chatId = "conv_shared",
            senderUid = "uid_b",
            text = "من الحساب الثاني"
        )

        val pendingA = outboxManager.getPendingMessages(senderUid = "uid_a")
        val pendingB = outboxManager.getPendingMessages(chatId = "conv_shared", senderUid = "uid_b")

        assertEquals(listOf(itemA.clientMessageId), pendingA.map { it.clientMessageId })
        assertEquals(listOf(itemB.clientMessageId), pendingB.map { it.clientMessageId })
    }
}
