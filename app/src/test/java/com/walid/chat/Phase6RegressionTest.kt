package com.walid.chat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import com.walid.chat.core.RegisteredContactsMatcher
import com.walid.chat.core.RegisteredImiAccount
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.webrtc.AudioRoute
import com.walid.chat.webrtc.CallKind
import com.walid.chat.webrtc.CallSessionDocument
import com.walid.chat.webrtc.CallSignalingBackend
import com.walid.chat.webrtc.CallSignalingState
import com.walid.chat.webrtc.ConnectionMetrics
import com.walid.chat.webrtc.IceCandidatePayload
import com.walid.chat.webrtc.IceFetchResult
import com.walid.chat.webrtc.IceServerConfig
import com.walid.chat.webrtc.PeerMediaSession
import com.walid.chat.webrtc.SdpPayload
import com.walid.chat.webrtc.WebRtcCallController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.webrtc.EglBase
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class Phase6RegressionTest {

    // --- A. Reels R06 Diagnostics & Chunk Integrity ---

    @Test
    fun reelUploadDiagnosticsClassifiesFirestoreAndNetworkErrorsSafely() {
        val cases = listOf(
            FirebaseFirestoreException("secret token xyz", FirebaseFirestoreException.Code.PERMISSION_DENIED) to
                ReelUploadDiagnostics.CODE_PERMISSION_DENIED,
            FirebaseFirestoreException("expired", FirebaseFirestoreException.Code.UNAUTHENTICATED) to
                ReelUploadDiagnostics.CODE_UNAUTHENTICATED,
            FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE) to
                ReelUploadDiagnostics.CODE_UNAVAILABLE,
            FirebaseFirestoreException("timeout", FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) to
                ReelUploadDiagnostics.CODE_DEADLINE_EXCEEDED,
            FirebaseFirestoreException("quota", FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED) to
                ReelUploadDiagnostics.CODE_RESOURCE_EXHAUSTED,
            FirebaseFirestoreException("precond", FirebaseFirestoreException.Code.FAILED_PRECONDITION) to
                ReelUploadDiagnostics.CODE_FAILED_PRECONDITION,
            FirebaseFirestoreException("missing", FirebaseFirestoreException.Code.NOT_FOUND) to
                ReelUploadDiagnostics.CODE_NOT_FOUND,
            FirebaseFirestoreException("aborted", FirebaseFirestoreException.Code.ABORTED) to
                ReelUploadDiagnostics.CODE_ABORTED,
            UnknownHostException("internal.host") to ReelUploadDiagnostics.CODE_NETWORK,
            IllegalArgumentException("bad size") to ReelUploadDiagnostics.CODE_INVALID_MEDIA,
            RuntimeException("boom") to ReelUploadDiagnostics.CODE_BASE
        )
        for ((throwable, expected) in cases) {
            assertEquals(expected, ReelUploadDiagnostics.classifyFailureCode(throwable))
        }
        assertTrue(ReelUploadDiagnostics.isRetryableError(UnknownHostException()))
        assertFalse(
            ReelUploadDiagnostics.isRetryableError(
                FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
            )
        )
    }

    @Test
    fun serverErrorMapperLocalizesR06CodesInAllSixLanguagesWithoutLeakingSecrets() {
        val err = RuntimeException(
            "outer",
            ReelUploadDiagnosticException(
                diagnosticCode = ReelUploadDiagnostics.CODE_TIMEOUT,
                stage = "draft_create",
                cause = RuntimeException("Bearer SECRET_TOKEN_123 stack trace")
            )
        )
        for (lang in AppLanguage.entries) {
            val msg = ServerErrorMapper.toLocalizedMessage(err, lang)
            assertTrue("Missing R06-TIMEOUT for $lang: $msg", msg.contains("(R06-TIMEOUT)"))
            assertFalse("Leaked secret for $lang: $msg", msg.contains("SECRET_TOKEN_123"))
        }
        val frMsg = ServerErrorMapper.toLocalizedMessage(err, AppLanguage.FRENCH)
        assertTrue("Unexpected FR timeout message: $frMsg", frMsg.contains("Délai dépassé"))
        assertTrue(frMsg.contains("(R06-TIMEOUT)"))
    }

    @Test
    fun validateChunkSequenceRejectsMissingDuplicateOrEmptyChunks() {
        assertTrue(ReelUploadDiagnostics.validateChunkSequence(3, listOf(0, 1, 2)))
        assertTrue(ReelUploadDiagnostics.validateChunkSequence(3, listOf(2, 0, 1)))
        assertTrue(ReelUploadDiagnostics.validateChunkSequence(0, listOf(0, 1)))
        assertFalse(ReelUploadDiagnostics.validateChunkSequence(0, emptyList()))
        assertFalse(ReelUploadDiagnostics.validateChunkSequence(3, listOf(0, 2)))
        assertFalse(ReelUploadDiagnostics.validateChunkSequence(3, listOf(0, 0, 1)))
        assertFalse(ReelUploadDiagnostics.validateChunkSequence(2, listOf(0, 1, 2)))
    }

    @Test
    fun sparkReelChunkingSupportsUpTo12MbAndRejectsOver12Mb() {
        for (mb in listOf(1, 3, 5, 10, 12)) {
            val payload = ByteArray(mb * 1024 * 1024) { (it % 127).toByte() }
            val chunks = SocialAcademyRepository.splitIntoBase64Chunks(payload)
            assertTrue("Expected chunks for ${mb}MB", chunks.isNotEmpty())
            assertTrue(
                "Chunk count ${chunks.size} exceeded max for ${mb}MB",
                chunks.size <= SocialAcademyRepository.MAX_SPARK_REEL_CHUNKS
            )
        }
        val overLimit = ByteArray(12 * 1024 * 1024 + 1024)
        var rejected = false
        try {
            SocialAcademyRepository.splitIntoBase64Chunks(overLimit)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Expected >12MB video to be rejected", rejected)
    }

    // --- B. Phone Number Normalization, Search & Large Contact Lists ---

    @Test
    fun phoneNormalizationMatchesMoroccanInternationalAndArabicIndicVariants() {
        val target = "+212612345678"
        val targetHash = PhoneDirectoryPreferences.sha256Hex(target)
        val inputs = listOf(
            "0612345678",
            "+212612345678",
            "00212612345678",
            "212612345678",
            "+212 6 12-34-56-78",
            "٠٦١٢٣٤٥٦٧٨",
            "٠٠٢١٢٦١٢٣٤٥٦٧٨"
        )
        for (raw in inputs) {
            val candidates = PhoneDirectoryPreferences.generateE164Candidates(raw)
            assertTrue("Input '$raw' failed to produce $target (got $candidates)", target in candidates)
            assertTrue(candidates.any { PhoneDirectoryPreferences.sha256Hex(it) == targetHash })
        }
        assertTrue("+33612345678" in PhoneDirectoryPreferences.generateE164Candidates("+33 6 12 34 56 78"))
    }

    @Test
    fun registeredContactsMatcherRetainsDigitQueriesAndHandlesOver200Contacts() {
        val contacts = (0 until 250).map { i ->
            val phone = "+21260000%04d".format(i)
            DeviceContact(
                id = "c_$i",
                name = "Contact $i",
                rawPhone = phone,
                normalizedPhone = phone
            )
        }
        val accounts = listOf(
            RegisteredImiAccount(
                uid = "uid_245",
                displayName = "Salma",
                normalizedPhone = "+212600000245",
                username = "salma_ma"
            )
        )
        val allMatches = RegisteredContactsMatcher.matchRegisteredContacts(contacts, accounts, "")
        assertEquals(1, allMatches.size)
        assertEquals("uid_245", allMatches.first().uid)

        val digitMatch = RegisteredContactsMatcher.matchRegisteredContacts(contacts, accounts, "0600000245")
        assertEquals(1, digitMatch.size)
        assertEquals("uid_245", digitMatch.first().uid)

        val arabicDigitMatch = RegisteredContactsMatcher.matchRegisteredContacts(contacts, accounts, "٠٦٠٠٠٠٠٢٤٥")
        assertEquals(1, arabicDigitMatch.size)
        assertEquals("uid_245", arabicDigitMatch.first().uid)

        val handleMatch = RegisteredContactsMatcher.matchRegisteredContacts(contacts, accounts, "@salma_ma")
        assertEquals(1, handleMatch.size)
    }

    @Test
    fun phoneCloudSyncFlagStaysFalseUntilExplicitlyConfirmed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val uid = "sync_test_user"
        PhoneDirectoryPreferences.savePhone(ctx, uid, "0612345678")
        assertEquals("+212612345678", PhoneDirectoryPreferences.getPhone(ctx, uid))
        assertFalse(PhoneDirectoryPreferences.isPhoneCloudSynced(ctx, uid))
        PhoneDirectoryPreferences.markPhoneCloudSynced(ctx, uid, true)
        assertTrue(PhoneDirectoryPreferences.isPhoneCloudSynced(ctx, uid))
    }

    // --- C. WebRTC Snapshot Update Does Not Cancel SDP & Failed Answer Is Retried ---

    @Test
    fun webRtcControllerDoesNotCancelOfferProcessingOnSnapshotUpdate() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val callDocFlow = MutableSharedFlow<CallSessionDocument?>(replay = 1)
        val offerGate = CompletableDeferred<Unit>()
        var remoteOfferCount = 0
        var submittedAnswers = 0

        val fakeSignaling = object : CallSignalingBackend {
            override fun currentUid(): String = "callee_1"
            override fun isServiceAvailable(): Boolean = true
            override suspend fun getIceServers(): IceFetchResult = IceFetchResult(emptyList(), false, null)
            override suspend fun createCall(calleeUid: String, type: CallKind): Result<String> = Result.success("call_p6")
            override suspend fun transitionState(callId: String, fromState: CallSignalingState?, toState: CallSignalingState) =
                Result.success(toState)
            override suspend fun submitOffer(callId: String, sdp: String, revision: Int) = Result.success(Unit)
            override suspend fun submitAnswer(callId: String, sdp: String, revision: Int, alsoMarkConnecting: Boolean): Result<Unit> {
                submittedAnswers += 1
                return Result.success(Unit)
            }
            override suspend fun addIceCandidate(callId: String, payload: IceCandidatePayload) = Result.success(Unit)
            override suspend fun fetchCallDocument(callId: String): CallSessionDocument? = null
            override fun observeCallDocument(callId: String): Flow<CallSessionDocument?> = callDocFlow
            override fun observeRemoteCandidates(callId: String): Flow<IceCandidatePayload> = emptyFlow()
            override fun observeIncomingCalls(currentUid: String): Flow<CallSessionDocument?> = emptyFlow()
            override suspend fun fetchPeerDisplayName(uid: String): String = "Caller"
            override suspend fun cleanupCallDocuments(callId: String) = Result.success(Unit)
        }

        val fakeSession = object : PeerMediaSession {
            override val eglContext: EglBase.Context? = null
            override val localVideoTrack: VideoTrack? = null
            override fun isSignalingStable(): Boolean = true
            override suspend fun rollbackLocalDescription() = Unit
            override suspend fun createOffer(iceRestart: Boolean): String = "v=0\r\n"
            override suspend fun createAnswer(): String = "v=0\r\na=answer\r\n"
            override suspend fun setRemoteSdp(type: SessionDescription.Type, sdp: String) {
                if (type == SessionDescription.Type.OFFER) {
                    remoteOfferCount += 1
                    offerGate.await()
                }
            }
            override fun addRemoteIceCandidate(payload: IceCandidatePayload) = Unit
            override fun setMicEnabled(enabled: Boolean) = Unit
            override fun setCameraEnabled(enabled: Boolean) = Unit
            override fun setSpeakerphone(enabled: Boolean) = Unit
            override fun setAudioRoute(route: AudioRoute) = Unit
            override suspend fun readConnectionMetrics(): ConnectionMetrics = ConnectionMetrics()
            override fun switchCamera() = Unit
            override fun dispose() = Unit
        }

        val incomingDoc = CallSessionDocument(
            callId = "call_p6",
            callerUid = "caller_1",
            calleeUid = "callee_1",
            type = CallKind.AUDIO,
            state = CallSignalingState.RINGING,
            offer = SdpPayload(type = "offer", sdp = "v=0\r\na=offer1\r\n", from = "caller_1", revision = 0),
            answer = null,
            createdAtMillis = System.currentTimeMillis(),
            conversationId = "conv_p6"
        )
        val incomingFlow = MutableStateFlow<CallSessionDocument?>(incomingDoc)
        val controller = WebRtcCallController(
            context = context,
            signaling = object : CallSignalingBackend by fakeSignaling {
                override fun observeIncomingCalls(currentUid: String): Flow<CallSessionDocument?> = incomingFlow
            },
            isOnlineProvider = { true },
            observeOnlineFlow = { MutableStateFlow(true) },
            enableAudioFeedback = false,
            peerSessionFactory = { _, _, _, _ -> fakeSession },
            dispatcher = testDispatcher
        )

        controller.startListeningForIncoming("callee_1")
        runCurrent()
        controller.acceptIncomingCall()
        runCurrent()

        // Emit a status snapshot update while OFFER SDP is still applying.
        callDocFlow.emit(incomingDoc.copy(state = CallSignalingState.CONNECTING))
        runCurrent()

        // Release offer gate; collect (not collectLatest) must complete without cancelling or duplicating.
        offerGate.complete(Unit)
        runCurrent()

        assertEquals(1, remoteOfferCount)
        assertEquals(1, submittedAnswers)
    }

    @Test
    fun webRtcControllerRetriesRemoteAnswerAfterTransientFailure() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val callDocFlow = MutableSharedFlow<CallSessionDocument?>(replay = 1)
        var answerAttempts = 0

        val fakeSignaling = object : CallSignalingBackend {
            override fun currentUid(): String = "caller_1"
            override fun isServiceAvailable(): Boolean = true
            override suspend fun getIceServers(): IceFetchResult = IceFetchResult(emptyList(), false, null)
            override suspend fun createCall(calleeUid: String, type: CallKind): Result<String> = Result.success("call_retry")
            override suspend fun transitionState(callId: String, fromState: CallSignalingState?, toState: CallSignalingState) =
                Result.success(toState)
            override suspend fun submitOffer(callId: String, sdp: String, revision: Int) = Result.success(Unit)
            override suspend fun submitAnswer(callId: String, sdp: String, revision: Int, alsoMarkConnecting: Boolean) =
                Result.success(Unit)
            override suspend fun addIceCandidate(callId: String, payload: IceCandidatePayload) = Result.success(Unit)
            override suspend fun fetchCallDocument(callId: String): CallSessionDocument? = null
            override fun observeCallDocument(callId: String): Flow<CallSessionDocument?> = callDocFlow
            override fun observeRemoteCandidates(callId: String): Flow<IceCandidatePayload> = emptyFlow()
            override fun observeIncomingCalls(currentUid: String): Flow<CallSessionDocument?> = emptyFlow()
            override suspend fun fetchPeerDisplayName(uid: String): String = "Callee"
            override suspend fun cleanupCallDocuments(callId: String) = Result.success(Unit)
        }

        val fakeSession = object : PeerMediaSession {
            override val eglContext: EglBase.Context? = null
            override val localVideoTrack: VideoTrack? = null
            override fun isSignalingStable(): Boolean = true
            override suspend fun rollbackLocalDescription() = Unit
            override suspend fun createOffer(iceRestart: Boolean): String = "v=0\r\na=offer\r\n"
            override suspend fun createAnswer(): String = "v=0\r\na=answer\r\n"
            override suspend fun setRemoteSdp(type: SessionDescription.Type, sdp: String) {
                if (type == SessionDescription.Type.ANSWER) {
                    answerAttempts += 1
                    if (answerAttempts == 1) {
                        throw IllegalStateException("transient SDP error")
                    }
                }
            }
            override fun addRemoteIceCandidate(payload: IceCandidatePayload) = Unit
            override fun setMicEnabled(enabled: Boolean) = Unit
            override fun setCameraEnabled(enabled: Boolean) = Unit
            override fun setSpeakerphone(enabled: Boolean) = Unit
            override fun setAudioRoute(route: AudioRoute) = Unit
            override suspend fun readConnectionMetrics(): ConnectionMetrics = ConnectionMetrics()
            override fun switchCamera() = Unit
            override fun dispose() = Unit
        }

        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { MutableStateFlow(true) },
            enableAudioFeedback = false,
            peerSessionFactory = { _, _, _, _ -> fakeSession },
            dispatcher = testDispatcher
        )

        controller.startOutgoingCall(
            conversationId = "conv_retry",
            calleeUid = "callee_1",
            peerName = "Callee",
            kind = CallKind.AUDIO
        )
        runCurrent()

        val answerDoc = CallSessionDocument(
            callId = "call_retry",
            callerUid = "caller_1",
            calleeUid = "callee_1",
            type = CallKind.AUDIO,
            state = CallSignalingState.CONNECTING,
            offer = SdpPayload("offer", "v=0\r\na=offer\r\n", "caller_1", 0),
            answer = SdpPayload("answer", "v=0\r\na=answer\r\n", "callee_1", 0),
            createdAtMillis = System.currentTimeMillis(),
            conversationId = "conv_retry"
        )
        callDocFlow.emit(answerDoc)
        runCurrent()
        assertEquals(1, answerAttempts)

        // Emit same answer again: because attempt 1 failed, key was NOT prematurely committed.
        callDocFlow.emit(answerDoc.copy(state = CallSignalingState.CONNECTING))
        runCurrent()
        assertEquals(2, answerAttempts)

        // Third identical emit MUST be ignored because attempt 2 succeeded and committed the key.
        callDocFlow.emit(answerDoc.copy(state = CallSignalingState.CONNECTING))
        runCurrent()
        assertEquals(2, answerAttempts)
    }
}
