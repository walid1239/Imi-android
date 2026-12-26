package com.walid.chat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.ChatOutboxManager
import com.walid.chat.core.messaging.MessageErrorClassifier
import com.walid.chat.core.sync.DeltaSyncEngine
import com.walid.chat.core.sync.LocalStorageCipher
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.ImiChatDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase2SyncAndMessagingRegressionTest {

    private lateinit var context: Context
    private lateinit var db: ImiChatDatabase
    private lateinit var outbox: ChatOutboxManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ChatOutboxManager.resetInstanceForTests()
        db = Room.inMemoryDatabaseBuilder(context, ImiChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        outbox = ChatOutboxManager(context, db.chatDao())
    }

    @After
    fun tearDown() {
        outbox.clearAll()
        db.close()
        ChatOutboxManager.resetInstanceForTests()
    }

    @Test
    fun messageErrorClassifier_treatsHttp408And429AsRetryableAndHonorsRetryAfter() {
        val err408 = MessageErrorClassifier.fromWire(408, "Request Timeout")
        assertTrue(err408.isRetryable)
        assertEquals(MessageErrorClassifier.ErrorCategory.RETRYABLE, err408.category)

        val err429 = MessageErrorClassifier.fromWire(429, "Too Many Requests. Retry-After: 12")
        assertTrue(err429.isRetryable)
        assertEquals(12_000L, err429.retryAfterMs)

        val err503 = MessageErrorClassifier.fromWire(503, "Service Unavailable")
        assertTrue(err503.isRetryable)

        val err403 = MessageErrorClassifier.fromWire(403, "Forbidden")
        assertFalse(err403.isRetryable)

        val classified429 = MessageErrorClassifier.classify(RuntimeException("HTTP 429 Retry-After: 15"))
        assertTrue(classified429.isRetryable)
        assertEquals(429, classified429.code)
        assertEquals(15_000L, classified429.retryAfterMs)

        val delay = MessageErrorClassifier.computeRetryDelayMs(
            retryCount = 1,
            jitter = 0.0,
            retryAfterMs = 15_000L
        )
        assertTrue(delay >= 15_000L)
    }

    @Test
    fun chatOutboxManager_claimForSendingPreventsConcurrentDuplicateDrain() {
        val item = outbox.enqueue(
            chatId = "chat_p2_1",
            senderUid = "uid_alpha",
            text = "Hello Phase 2"
        )
        // First claim succeeds
        assertTrue(outbox.claimForSending(item.clientMessageId))
        // Second concurrent claim must fail while in flight
        assertFalse(outbox.claimForSending(item.clientMessageId))
        // In-flight item must not be returned as ready to send
        assertTrue(outbox.getReadyToSendMessages(senderUid = "uid_alpha").isEmpty())

        // After retryable failure and backoff expiry, item can be retried again
        outbox.markFailed(item.clientMessageId, RuntimeException("HTTP 503"), nowMillis = 1_000L)
        assertTrue(outbox.getReadyToSendMessages(senderUid = "uid_alpha", nowMillis = 1_500L).isEmpty())
        assertEquals(1, outbox.getReadyToSendMessages(senderUid = "uid_alpha", nowMillis = 100_000L).size)
        assertTrue(outbox.claimForSending(item.clientMessageId))
    }

    @Test
    fun deltaSyncEngine_ignoresFutureTimestampSkewBeyondTolerance() {
        val now = 1_700_000_000_000L
        val normal = CachedMessageEntity(
            id = "m1",
            chatId = "c1",
            senderUid = "u1",
            type = "text",
            text = "ok",
            timestamp = "12:00",
            mediaPath = null,
            contentType = null,
            fileName = null,
            createdAtMillis = now - 10_000L,
            statusName = "SENT",
            clientMessageId = "m1",
            replyToId = null,
            replyToText = null,
            replyToSender = null,
            editedAtMillis = 0L,
            clientCreatedAtMillis = now - 10_000L,
            lifecycleState = "SENT",
            ownerUid = "u1",
            hasPendingWrites = false,
            isDeleted = false,
            deletedAtMillis = 0L
        )
        val spoofedFuture = normal.copy(
            id = "m_future",
            clientMessageId = "m_future",
            createdAtMillis = now + 365L * 24L * 60L * 60L * 1000L
        )
        val (cursorMs, cursorId) = DeltaSyncEngine.computeNextCursor(
            messages = listOf(normal, spoofedFuture),
            previousCursorMs = 0L,
            previousMessageId = null,
            nowMillis = now
        )
        assertEquals(normal.createdAtMillis, cursorMs)
        assertEquals("m1", cursorId)
    }

    @Test
    fun localStorageCipher_preventsCrossAccountUnsealTampering() {
        val sealed = LocalStorageCipher.seal("uid_owner_a", "msg_1", "sensitive text")
        assertTrue(LocalStorageCipher.isCiphertextEnvelope(sealed))
        assertNotEquals("sensitive text", sealed)
        assertEquals("sensitive text", LocalStorageCipher.unseal("uid_owner_a", "msg_1", sealed))
        assertNull(LocalStorageCipher.unseal("uid_owner_b", "msg_1", sealed))
        assertNull(LocalStorageCipher.unseal("uid_owner_a", "msg_2", sealed))
    }
}
