package com.walid.chat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.messaging.MessageSendLifecycleState
import com.walid.chat.core.sync.ConflictResolutionEngine
import com.walid.chat.core.sync.DeltaSyncEngine
import com.walid.chat.core.sync.LocalStorageCipher
import com.walid.chat.core.sync.SelfHealingSyncEngine
import com.walid.chat.data.local.CachedChatEntity
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.MessageTombstoneEntity
import com.walid.chat.data.local.OutboxOperationEntity
import com.walid.chat.data.local.SyncStateEntity
import com.walid.chat.data.model.MessageDeliveryStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase32OfflineSyncEngineTest {

    private lateinit var db: ImiChatDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ImiChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun sampleMessage(
        id: String,
        chatId: String = "chat_1",
        ownerUid: String = "alice",
        text: String = "hello",
        createdAtMillis: Long = 1_000L,
        status: MessageDeliveryStatus = MessageDeliveryStatus.SENT,
        hasPendingWrites: Boolean = false,
        editedAtMillis: Long = 0L,
        isDeleted: Boolean = false,
        clientMessageId: String? = id
    ) = CachedMessageEntity(
        id = id,
        chatId = chatId,
        senderUid = ownerUid,
        type = "text",
        text = text,
        timestamp = "12:00",
        mediaPath = null,
        contentType = null,
        fileName = null,
        createdAtMillis = createdAtMillis,
        statusName = status.name,
        clientMessageId = clientMessageId,
        replyToId = null,
        replyToText = null,
        replyToSender = null,
        editedAtMillis = editedAtMillis,
        clientCreatedAtMillis = if (hasPendingWrites) createdAtMillis else 0L,
        lifecycleState = status.name,
        ownerUid = ownerUid,
        hasPendingWrites = hasPendingWrites,
        isDeleted = isDeleted
    )

    @Test
    fun deltaSync_planFetch_usesInitialOrFiveMinuteLookbackWindow() {
        val initial = DeltaSyncEngine.planFetch(syncState = null, initialLimit = 40, deltaLimit = 80)
        assertTrue(initial.isInitialSync)
        assertEquals(0L, initial.sinceServerAtMillis)
        assertEquals(40, initial.queryLimit)

        val deltaState = SyncStateEntity(
            ownerUid = "alice",
            conversationId = "chat_1",
            lastSyncedServerAtMillis = 1_000_000L
        )
        val delta = DeltaSyncEngine.planFetch(deltaState, initialLimit = 40, deltaLimit = 80)
        assertFalse(delta.isInitialSync)
        assertEquals(700_000L, delta.sinceServerAtMillis)
        assertEquals(80, delta.queryLimit)

        val nearEpoch = deltaState.copy(lastSyncedServerAtMillis = 10_000L)
        assertEquals(1L, DeltaSyncEngine.planFetch(nearEpoch).sinceServerAtMillis)
    }

    @Test
    fun deltaSync_computeNextCursor_ignoresPendingWritesAndAdvancesMonotonically() {
        val messages = listOf(
            sampleMessage(id = "m1", createdAtMillis = 1_000L, hasPendingWrites = false),
            sampleMessage(id = "m2", createdAtMillis = 99_999L, hasPendingWrites = true),
            sampleMessage(id = "m3", createdAtMillis = 2_500L, hasPendingWrites = false),
            sampleMessage(id = "m4", createdAtMillis = 2_500L, hasPendingWrites = false)
        )
        val (cursorMs, cursorId) = DeltaSyncEngine.computeNextCursor(
            messages = messages,
            previousCursorMs = 1_500L,
            previousMessageId = "prev"
        )
        assertEquals(2_500L, cursorMs)
        assertEquals("m4", cursorId)
    }

    @Test
    fun deltaSync_detectSequenceGap_flagsDisjointFullPageOnly() {
        val contiguous = listOf(
            sampleMessage(id = "m1", createdAtMillis = 1_900L),
            sampleMessage(id = "m2", createdAtMillis = 2_100L)
        )
        assertFalse(DeltaSyncEngine.detectSequenceGap(previousCursorMs = 2_000L, fetchedMessages = contiguous, queryLimit = 2))

        val partial = listOf(sampleMessage(id = "m5", createdAtMillis = 50_000L))
        assertFalse(DeltaSyncEngine.detectSequenceGap(previousCursorMs = 2_000L, fetchedMessages = partial, queryLimit = 2))

        val gapped = listOf(
            sampleMessage(id = "m50", createdAtMillis = 50_000L),
            sampleMessage(id = "m51", createdAtMillis = 51_000L)
        )
        assertTrue(DeltaSyncEngine.detectSequenceGap(previousCursorMs = 2_000L, fetchedMessages = gapped, queryLimit = 2))

        val savings = DeltaSyncEngine.estimateReadSavings(windowSizePerOpen = 50, reconnectOpens = 4, deltaMessagesReceived = 5)
        assertEquals(200, savings.beforeReads)
        assertEquals(55, savings.afterReads)
        assertTrue(savings.reductionPercent > 70)
    }

    @Test
    fun conflictResolution_preventsTombstoneResurrectionAndMergesMonotonically() {
        val existing = sampleMessage(
            id = "m1",
            text = "مسودة",
            createdAtMillis = 1_000L,
            status = MessageDeliveryStatus.SENDING,
            hasPendingWrites = true
        )
        val committed = sampleMessage(
            id = "m1",
            text = "مؤكد",
            createdAtMillis = 1_200L,
            status = MessageDeliveryStatus.SENT,
            hasPendingWrites = false
        )
        val merged = ConflictResolutionEngine.resolveMessageConflict(existing, committed, isTombstoned = false)
        assertNotNull(merged)
        assertEquals("مؤكد", merged!!.text)
        assertFalse(merged.hasPendingWrites)
        assertEquals(MessageDeliveryStatus.SENT.name, merged.statusName)
        assertEquals(1_200L, merged.createdAtMillis)

        // Newer edit wins over older remote snapshot
        val editedLocal = merged.copy(text = "معدل محلياً", editedAtMillis = 5_000L, statusName = MessageDeliveryStatus.READ.name)
        val olderRemote = committed.copy(text = "قديم", editedAtMillis = 2_000L, statusName = MessageDeliveryStatus.DELIVERED.name)
        val afterEdit = ConflictResolutionEngine.resolveMessageConflict(editedLocal, olderRemote, isTombstoned = false)
        assertEquals("معدل محلياً", afterEdit!!.text)
        assertEquals(5_000L, afterEdit.editedAtMillis)
        assertEquals(MessageDeliveryStatus.READ.name, afterEdit.statusName)

        // Tombstoned message never resurrects
        assertNull(ConflictResolutionEngine.resolveMessageConflict(existing, committed, isTombstoned = true))
        assertNull(ConflictResolutionEngine.resolveMessageConflict(existing.copy(isDeleted = true), committed, isTombstoned = false))

        // Conversation conflict keeps latest message preview
        val olderChat = CachedChatEntity("c1", "Chat", "new", "12:05", 0, "direct", "a,b", "", "b", null, 5_000L, "a", 5_000L)
        val staleChat = olderChat.copy(lastMessage = "old", lastMessageAtMillis = 2_000L, lastSyncedAtMillis = 6_000L)
        val resolvedChat = ConflictResolutionEngine.resolveConversationConflict(olderChat, staleChat)
        assertEquals("new", resolvedChat.lastMessage)
        assertEquals(5_000L, resolvedChat.lastMessageAtMillis)
        assertEquals(6_000L, resolvedChat.lastSyncedAtMillis)
    }

    @Test
    fun localStorageCipher_roundTripsAndRejectsWrongOwnerOrTampering() {
        val secret = "رسالة سرية في صندوق الصادر"
        val sealed = LocalStorageCipher.seal(ownerUid = "alice", recordId = "op_1", plaintext = secret)
        assertTrue(LocalStorageCipher.isCiphertextEnvelope(sealed))
        assertNotEquals(secret, sealed)

        assertEquals(secret, LocalStorageCipher.unseal("alice", "op_1", sealed))
        // Different owner UID or record ID breaks AAD integrity check
        assertNull(LocalStorageCipher.unseal("bob", "op_1", sealed))
        assertNull(LocalStorageCipher.unseal("alice", "op_2", sealed))
        // Plaintext input is rejected as invalid envelope
        assertNull(LocalStorageCipher.unseal("alice", "op_1", secret))
    }

    @Test
    fun selfHealingSyncEngine_reconcilesCommittedUnsticksStaleFailsMissingMediaAndPrunesTombstones() = runBlocking {
        val dao = db.chatDao()
        val now = 200_000L

        // 1. Committed message still lingering in outbox -> should reconcile & delete outbox entry
        dao.upsertMessages(listOf(sampleMessage(id = "op_committed", createdAtMillis = 10_000L, status = MessageDeliveryStatus.SENT, hasPendingWrites = false)))
        dao.upsertOutboxOperation(
            OutboxOperationEntity(
                clientMessageId = "op_committed",
                ownerUid = "alice",
                conversationId = "chat_1",
                sealedPayload = LocalStorageCipher.seal("alice", "op_committed", "hi"),
                state = MessageSendLifecycleState.SENDING.name,
                createdAtMillis = 9_000L,
                updatedAtMillis = 9_000L
            )
        )

        // 2. Stale SENDING item > 90s -> should unstick to QUEUED
        dao.upsertOutboxOperation(
            OutboxOperationEntity(
                clientMessageId = "op_stale",
                ownerUid = "alice",
                conversationId = "chat_1",
                sealedPayload = LocalStorageCipher.seal("alice", "op_stale", "stuck"),
                state = MessageSendLifecycleState.SENDING.name,
                createdAtMillis = now - 120_000L,
                updatedAtMillis = now - 120_000L
            )
        )

        // 3. Outbox voice/media item pointing to non-existent local file -> PERMANENT_FAILURE
        dao.upsertOutboxOperation(
            OutboxOperationEntity(
                clientMessageId = "op_missing_media",
                ownerUid = "alice",
                conversationId = "chat_1",
                operationType = "VOICE_SEND",
                sealedPayload = "",
                localMediaPath = "/nonexistent/path/missing_voice_note.m4a",
                state = MessageSendLifecycleState.QUEUED.name,
                createdAtMillis = now - 1_000L,
                updatedAtMillis = now - 1_000L
            )
        )

        // 4. One expired tombstone and one active tombstone
        dao.upsertTombstone(MessageTombstoneEntity("alice", "chat_1", "old_del", "me", 1_000L, now - 5_000L))
        dao.upsertTombstone(MessageTombstoneEntity("alice", "chat_1", "active_del", "me", 2_000L, now + 50_000L))

        val report = SelfHealingSyncEngine.runRecoveryPass(dao, "alice", now)
        assertEquals(1, report.reconciledCommittedOutbox)
        assertEquals(1, report.unstuckSendingItems)
        assertEquals(1, report.failedMissingLocalMedia)
        assertEquals(1, report.prunedTombstones)

        assertNull(dao.getOutboxOperation("op_committed"))
        assertEquals(MessageSendLifecycleState.QUEUED.name, dao.getOutboxOperation("op_stale")?.state)
        assertEquals(MessageSendLifecycleState.PERMANENT_FAILURE.name, dao.getOutboxOperation("op_missing_media")?.state)
        assertEquals("MISSING_LOCAL_FILE", dao.getOutboxOperation("op_missing_media")?.lastErrorCode)

        // Verify tombstone prevents resurrection inside Room transaction
        val nextState = DeltaSyncEngine.buildNextSyncState(
            ownerUid = "alice",
            conversationId = "chat_1",
            existingState = null,
            fetchedMessages = listOf(sampleMessage("m_new", createdAtMillis = 30_000L)),
            queryLimit = 50,
            nowMillis = now
        )
        dao.applyDeltaSyncTransaction(
            ownerUid = "alice",
            conversationId = "chat_1",
            incomingMessages = listOf(
                sampleMessage("active_del", createdAtMillis = 25_000L, text = "should not resurrect"),
                sampleMessage("m_new", createdAtMillis = 30_000L, text = "welcome back")
            ),
            nextSyncState = nextState
        )
        val remainingIds = dao.getMessagesForOwner("chat_1", "alice").map { it.id }
        assertFalse("active_del" in remainingIds)
        assertTrue("m_new" in remainingIds)
        assertEquals(30_000L, dao.getSyncState("alice", "chat_1")?.lastSyncedServerAtMillis)
    }
}
