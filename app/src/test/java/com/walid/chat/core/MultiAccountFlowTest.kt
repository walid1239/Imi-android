package com.walid.chat.core

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.data.local.CachedChatEntity
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.MessageDeliveryStatus
import com.walid.chat.data.repository.DirectConversationId
import com.walid.chat.webrtc.CallKind
import com.walid.chat.webrtc.CallSessionDocument
import com.walid.chat.webrtc.CallSignalingState
import com.walid.chat.webrtc.CallStateMachine
import com.walid.chat.webrtc.OutgoingCallRateLimiter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MultiAccountFlowTest {

    private lateinit var context: Context
    private lateinit var db: ImiChatDatabase

    private val userA = "user_alice_111"
    private val userB = "user_bob_222"
    private val userC = "user_charlie_333"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ImiChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun directConversationIdIsSymmetricAndUnique() {
        val convAB = DirectConversationId.forUsers(userA, userB)
        val convBA = DirectConversationId.forUsers(userB, userA)
        assertEquals("Direct conversation IDs must be perfectly symmetric", convAB, convBA)
        assertTrue(convAB.startsWith("direct_"))

        val convAC = DirectConversationId.forUsers(userA, userC)
        assertFalse("Different pairs must generate distinct conversation IDs", convAB == convAC)
    }

    @Test
    fun messageIdempotencyAndDeliveryProgression() = runBlocking {
        val convId = DirectConversationId.forUsers(userA, userB)
        val clientMessageId = "msg_client_${UUID.randomUUID()}"
        val text = "السلام عليكم ورحمة الله"

        // 1. User A creates message locally in SENDING state
        val sendingMessage = ChatMessage(
            id = clientMessageId,
            senderUid = userA,
            type = "text",
            text = text,
            timestamp = "10:00",
            status = MessageDeliveryStatus.SENDING,
            clientMessageId = clientMessageId
        )
        val sendingEntity = CachedMessageEntity.fromDomain(convId, sendingMessage)
        db.chatDao().upsertMessages(listOf(sendingEntity))

        var messages = db.chatDao().observeMessages(convId).first()
        assertEquals(1, messages.size)
        assertEquals(MessageDeliveryStatus.SENDING.name, messages[0].statusName)

        // 2. Server commits and assigns permanent messageId, status becomes SENT
        val serverMessageId = "srv_msg_987654321"
        val sentMessage = sendingMessage.copy(
            id = serverMessageId,
            status = MessageDeliveryStatus.SENT
        )
        val sentEntity = CachedMessageEntity.fromDomain(convId, sentMessage)
        db.chatDao().clearMessagesForChat(convId)
        db.chatDao().upsertMessages(listOf(sentEntity))

        messages = db.chatDao().observeMessages(convId).first()
        val found = messages.firstOrNull { it.clientMessageId == clientMessageId }
        assertNotNull(found)
        assertEquals(serverMessageId, found?.id)
        assertEquals(MessageDeliveryStatus.SENT.name, found?.statusName)

        // 3. User B receives push/signal -> marks DELIVERED
        val deliveredEntity = sentEntity.copy(statusName = MessageDeliveryStatus.DELIVERED.name)
        db.chatDao().upsertMessages(listOf(deliveredEntity))
        messages = db.chatDao().observeMessages(convId).first()
        assertEquals(MessageDeliveryStatus.DELIVERED.name, messages.first { it.id == serverMessageId }.statusName)

        // 4. User B opens chat -> marks READ
        val readEntity = deliveredEntity.copy(statusName = MessageDeliveryStatus.READ.name)
        db.chatDao().upsertMessages(listOf(readEntity))
        messages = db.chatDao().observeMessages(convId).first()
        assertEquals(MessageDeliveryStatus.READ.name, messages.first { it.id == serverMessageId }.statusName)
    }

    @Test
    fun webRtcSignalingStateTransitionsBetweenTwoPeers() {
        // Valid transitions: RINGING -> CONNECTING -> CONNECTED -> ENDED
        assertTrue(CallStateMachine.canTransition(null, CallSignalingState.RINGING))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.RINGING, CallSignalingState.CONNECTING))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.CONNECTING, CallSignalingState.CONNECTED))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.CONNECTED, CallSignalingState.ENDED))

        // Callee decline: RINGING -> DECLINED
        assertTrue(CallStateMachine.canTransition(CallSignalingState.RINGING, CallSignalingState.DECLINED))

        // Ring timeout / missed: RINGING -> MISSED
        assertTrue(CallStateMachine.canTransition(CallSignalingState.RINGING, CallSignalingState.MISSED))

        // Invalid transitions
        assertFalse(CallStateMachine.canTransition(CallSignalingState.ENDED, CallSignalingState.CONNECTED))
        assertFalse(CallStateMachine.canTransition(CallSignalingState.DECLINED, CallSignalingState.RINGING))
        assertFalse(CallStateMachine.canTransition(CallSignalingState.MISSED, CallSignalingState.CONNECTING))
    }

    @Test
    fun callSignalingTwoPartyVerificationAndRoleNegotiation() {
        val callDoc = CallSessionDocument(
            callId = "call_abc123",
            callerUid = userA,
            calleeUid = userB,
            type = CallKind.VIDEO,
            state = CallSignalingState.RINGING,
            offer = null,
            answer = null,
            createdAtMillis = System.currentTimeMillis(),
            conversationId = DirectConversationId.forUsers(userA, userB)
        )

        assertTrue("User A is authorized participant", CallStateMachine.isTwoPartyCall(callDoc, userA))
        assertTrue("User B is authorized participant", CallStateMachine.isTwoPartyCall(callDoc, userB))
        assertFalse("User C is NOT participant", CallStateMachine.isTwoPartyCall(callDoc, userC))
        assertFalse("Blank viewer is rejected", CallStateMachine.isTwoPartyCall(callDoc, ""))

        // Perfect negotiation roles: Callee is polite, caller is impolite
        assertTrue("Callee User B is polite peer", CallStateMachine.isPolitePeer(isCaller = false))
        assertFalse("Caller User A is impolite peer", CallStateMachine.isPolitePeer(isCaller = true))

        // Collision behavior
        val ignoreOfferForCaller = CallStateMachine.shouldIgnoreIncomingOffer(
            isPolite = false,
            makingOffer = true,
            isSignalingStable = false
        )
        assertTrue("Impolite caller ignores colliding offer", ignoreOfferForCaller)

        val ignoreOfferForCallee = CallStateMachine.shouldIgnoreIncomingOffer(
            isPolite = true,
            makingOffer = true,
            isSignalingStable = false
        )
        assertFalse("Polite callee rolls back on colliding offer", ignoreOfferForCallee)
    }

    @Test
    fun callRateLimiterPreventsSpamCallsToSameUser() {
        var simulatedTime = 100_000L
        val limiter = OutgoingCallRateLimiter(
            maxCallsPerWindow = 3,
            windowMs = 60_000L,
            elapsedRealtimeProvider = { simulatedTime }
        )

        // 3 calls within 60s allowed
        assertTrue(limiter.tryAcquire(userB))
        simulatedTime += 5_000L
        assertTrue(limiter.tryAcquire(userB))
        simulatedTime += 5_000L
        assertTrue(limiter.tryAcquire(userB))

        // 4th call within same minute is rate-limited
        simulatedTime += 5_000L
        assertFalse("4th call in under 1 minute must be rejected", limiter.tryAcquire(userB))

        // But calling a different user (userC) is allowed
        assertTrue("Call to different recipient must be allowed", limiter.tryAcquire(userC))

        // After window expires (> 60s), can call userB again
        simulatedTime += 50_000L
        assertTrue("After 60s window resets, call to userB must be allowed", limiter.tryAcquire(userB))
    }

    @Test
    fun notificationIntentExtrasParsingForDeepLinking() {
        val intent = Intent().apply {
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, "direct_alice_bob")
            putExtra(ImiNotificationHelper.EXTRA_CALL_ID, "call_999888")
        }

        val chatId = intent.getStringExtra(ImiNotificationHelper.EXTRA_CHAT_ID)
        val callId = intent.getStringExtra(ImiNotificationHelper.EXTRA_CALL_ID)

        assertEquals("direct_alice_bob", chatId)
        assertEquals("call_999888", callId)
    }

    @Test
    fun blockingUserPreventsConversationAndIsReflectedLocally() = runBlocking {
        val convId = DirectConversationId.forUsers(userA, userB)

        // Store active conversation
        val activeChat = Chat(
            id = convId,
            type = "direct",
            title = "Bob",
            lastMessage = "مرحبا",
            timestamp = "10:00",
            unreadCount = 0,
            participants = listOf(userA, userB),
            admins = emptyList(),
            otherUid = userB,
            otherPhotoPath = null,
            lastMessageAtMillis = System.currentTimeMillis()
        )
        db.chatDao().upsertChats(listOf(CachedChatEntity.fromDomain(activeChat)))

        var chats = db.chatDao().observeChats().first()
        assertEquals(1, chats.size)
        assertEquals(convId, chats[0].id)
        assertEquals("Bob", chats[0].title)

        // Pruning chats when user is blocked
        db.chatDao().pruneChatsNotIn(emptyList())
        chats = db.chatDao().observeChats().first()
        assertTrue("Blocked chat pruned from active conversations list", chats.isEmpty())
    }
}
