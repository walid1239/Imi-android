package com.walid.chat.webrtc

import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.LanguagePreferences
import com.walid.chat.core.IncomingCallAlerts
import com.walid.chat.core.ImiNotificationHelper
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.ui.ChatCallOptionsDialog
import com.walid.chat.ui.FirstCallDisclosureDialog
import com.walid.chat.ui.MinimizedCallBanner
import com.walid.chat.ui.WebRtcCallOverlay
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.webrtc.PeerConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebRtcCallingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUpArabicLocale() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LanguagePreferences.write(context, AppLanguage.ARABIC)
    }

    @After
    fun tearDownLocale() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LanguagePreferences.writeSelection(context, null)
    }

    @Test
    fun incomingAlertStopsOnDeclineAnswerAndRemoteHangupWithoutRestarting() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = app.getSystemService(android.app.NotificationManager::class.java)
        for (action in listOf("hangup", "decline", "answer")) {
            val id = "call_alert_$action"
            val signaling = FakeSignalingBackend("callee", true)
            val controller = WebRtcCallController(
                context = app, signaling = signaling, isOnlineProvider = { true },
                observeOnlineFlow = { flowOf(true) }, dispatcher = Dispatchers.Unconfined,
                peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() }
            )
            try {
                controller.startListeningForIncoming("callee")
                val call = CallSessionDocument(
                    callId = id, callerUid = "caller", calleeUid = "callee", type = CallKind.VIDEO,
                    state = CallSignalingState.RINGING, conversationId = "demo"
                )
                signaling.incomingCallsFlow.emit(call)
                assertEquals(CallPhase.RINGING_INCOMING, controller.state.value.phase)
                val notificationId = ImiNotificationHelper.callNotificationId(id, id)
                assertTrue(notifications.activeNotifications.any { it.id == notificationId })
                when (action) {
                    "hangup" -> {
                        controller.stopListeningForIncoming()
                        IncomingCallAlerts.dismissFromOutside(app, id)
                    }
                    "decline" -> controller.rejectIncomingCall()
                    "answer" -> controller.acceptIncomingCall()
                }
                assertFalse(notifications.activeNotifications.any { it.id == notificationId })
                assertFalse(controller.state.value.phase == CallPhase.RINGING_INCOMING)
                assertFalse(IncomingCallAlerts.show(app, "demo", id, "video", "Caller", "call", 41_000))
            } finally {
                controller.release()
            }
        }
    }

    @Test
    fun securityValidatorEnforcesRulesParityForSdpAndIce() {
        assertTrue(WebRtcSecurityValidator.isValidSdp("v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n"))
        assertFalse(WebRtcSecurityValidator.isValidSdp(""))
        assertFalse(WebRtcSecurityValidator.isValidSdp("x".repeat(WebRtcSecurityValidator.MAX_SDP_LENGTH + 1)))

        assertTrue(WebRtcSecurityValidator.isValidIceCandidate("candidate:1 1 UDP 2122252543 192.0.2.1 54400 typ host", "0", 0))
        assertFalse(WebRtcSecurityValidator.isValidIceCandidate("", "0", 0))
        assertFalse(WebRtcSecurityValidator.isValidIceCandidate("cand", "0", -1))
        assertFalse(WebRtcSecurityValidator.isValidIceCandidate("cand", "0", WebRtcSecurityValidator.MAX_SDP_MLINE_INDEX + 1))
        assertFalse(WebRtcSecurityValidator.isValidIceCandidate("cand", "m".repeat(300), 0))

        assertTrue(WebRtcSecurityValidator.isAllowedIceUrl("stun:stun.l.google.com:19302"))
        assertTrue(WebRtcSecurityValidator.isAllowedIceUrl("turns:turn.example.com:5349?transport=tcp"))
        assertFalse(WebRtcSecurityValidator.isAllowedIceUrl("https://evil.example.com"))
        assertFalse(WebRtcSecurityValidator.isAllowedIceUrl("javascript:alert(1)"))

        val parsed = WebRtcSecurityValidator.parseIceServersPayload(
            listOf(
                mapOf("urls" to listOf("stun:stun.l.google.com:19302", "http://bad.local")),
                mapOf(
                    "urls" to listOf("turn:coturn.example.com:3478?transport=udp"),
                    "username" to "1700000:uid1",
                    "credential" to "hmac_secret_token"
                )
            )
        )
        assertEquals(2, parsed.size)
        assertEquals(listOf("stun:stun.l.google.com:19302"), parsed[0].urls)
        assertEquals("1700000:uid1", parsed[1].username)
        assertEquals("hmac_secret_token", parsed[1].credential)
    }

    @Test
    fun callStateMachineValidAndInvalidTransitions() {
        assertTrue(CallStateMachine.canTransition(null, CallSignalingState.RINGING))
        assertFalse(CallStateMachine.canTransition(null, CallSignalingState.CONNECTED))

        assertTrue(CallStateMachine.canTransition(CallSignalingState.RINGING, CallSignalingState.CONNECTING))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.RINGING, CallSignalingState.DECLINED))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.RINGING, CallSignalingState.MISSED))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.RINGING, CallSignalingState.ENDED))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.CONNECTING, CallSignalingState.CONNECTED))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.CONNECTED, CallSignalingState.CONNECTING))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.CONNECTED, CallSignalingState.ENDED))
        assertTrue(CallStateMachine.canTransition(CallSignalingState.CONNECTED, CallSignalingState.FAILED))

        val terminalStates = listOf(
            CallSignalingState.ENDED,
            CallSignalingState.DECLINED,
            CallSignalingState.MISSED,
            CallSignalingState.FAILED
        )
        for (terminal in terminalStates) {
            for (target in CallSignalingState.entries) {
                assertFalse(
                    "Terminal state ${terminal.wireValue} must not transition to ${target.wireValue}",
                    CallStateMachine.canTransition(terminal, target)
                )
            }
        }

        val failed = runCatching {
            CallStateMachine.transition(CallSignalingState.DECLINED, CallSignalingState.CONNECTED)
        }
        assertTrue(failed.isFailure)
    }

    @Test
    fun perfectNegotiationGlareHandlingRespectsPoliteVsImpoliteRoles() {
        assertFalse(CallStateMachine.isPolitePeer(isCaller = true))
        assertTrue(CallStateMachine.isPolitePeer(isCaller = false))

        assertTrue(
            CallStateMachine.shouldIgnoreIncomingOffer(
                isPolite = false,
                makingOffer = true,
                isSignalingStable = true
            )
        )
        assertTrue(
            CallStateMachine.shouldIgnoreIncomingOffer(
                isPolite = false,
                makingOffer = false,
                isSignalingStable = false
            )
        )
        assertFalse(
            CallStateMachine.shouldIgnoreIncomingOffer(
                isPolite = true,
                makingOffer = true,
                isSignalingStable = false
            )
        )
    }

    @Test
    fun ringTimeoutTransitionsToMissedAndCleansUpCallDocuments() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeSignaling = FakeSignalingBackend(uid = "caller_1", available = true)
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            ringTimeoutMs = 40L,
            cleanupGraceMs = 10L,
            enableAudioFeedback = false,
            peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() },
            dispatcher = Dispatchers.Unconfined
        )

        controller.startOutgoingCall(
            conversationId = "conv_1",
            calleeUid = "callee_2",
            peerName = "وليد",
            kind = CallKind.AUDIO
        )

        val deadline = System.currentTimeMillis() + 3_000L
        while (fakeSignaling.cleanedCallIds.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L)
        }

        assertEquals(CallPhase.ENDED, controller.state.value.phase)
        assertTrue(controller.state.value.errorMessage?.contains("غير متاح") == true)
        assertTrue(fakeSignaling.transitions.any { it.first == "call_fake_1" && it.second == CallSignalingState.MISSED })
        assertTrue(fakeSignaling.cleanedCallIds.contains("call_fake_1"))
        controller.release()
    }

    @Test
    fun endCallAndRejectIncomingTriggerDocumentCleanup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeSignaling = FakeSignalingBackend(uid = "callee_2", available = true)
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            ringTimeoutMs = 45_000L,
            cleanupGraceMs = 10L,
            enableAudioFeedback = false,
            peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() },
            dispatcher = Dispatchers.Unconfined
        )

        controller.startListeningForIncoming("callee_2")
        fakeSignaling.incomingCallsFlow.emit(
            CallSessionDocument(
                callId = "call_in_77",
                callerUid = "caller_1",
                calleeUid = "callee_2",
                type = CallKind.VIDEO,
                state = CallSignalingState.RINGING,
                conversationId = "conv_12"
            )
        )
        assertEquals(CallPhase.RINGING_INCOMING, controller.state.value.phase)

        controller.rejectIncomingCall()
        val deadline = System.currentTimeMillis() + 3_000L
        while (!fakeSignaling.cleanedCallIds.contains("call_in_77") && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L)
        }
        assertEquals(CallPhase.IDLE, controller.state.value.phase)
        assertTrue(fakeSignaling.transitions.any { it.first == "call_in_77" && it.second == CallSignalingState.DECLINED })
        assertTrue(fakeSignaling.cleanedCallIds.contains("call_in_77"))
        controller.release()
    }

    @Test
    fun missingFirebaseAndOfflineFailGracefullyWithoutCrash() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val noFirebaseRepo = CallSignalingRepository(
            auth = null,
            firestore = null,
            apiClient = ImiApiClient(baseUrl = ""),
            isOnlineProvider = { false }
        )
        assertFalse(noFirebaseRepo.isServiceAvailable())
        assertNull(noFirebaseRepo.currentUid())
        assertTrue(noFirebaseRepo.createCall("u2", CallKind.AUDIO).isFailure)
        assertTrue(noFirebaseRepo.cleanupCallDocuments("any").isSuccess)

        val controller = WebRtcCallController(
            context = context,
            signaling = noFirebaseRepo,
            isOnlineProvider = { false },
            observeOnlineFlow = { flowOf(false) },
            enableAudioFeedback = false,
            dispatcher = Dispatchers.Unconfined
        )
        controller.startListeningForIncoming("u1")
        controller.startOutgoingCall("conv_1", "u2", "صديق", CallKind.VIDEO)

        assertEquals(CallPhase.ERROR, controller.state.value.phase)
        assertTrue(controller.state.value.errorMessage?.contains("تعذر الاتصال") == true)
        controller.release()
    }

    @Test
    fun callSignalingAllowsRealTurnRouteAndFallsBackToPublicStunWhenUnauthenticated() = runBlocking {
        assertTrue(ImiApiClient.CALLS_BACKEND_SUPPORTED)
        val turnRequest = com.walid.chat.data.repository.ImiApiHttp.buildRequest(
            "https://imi-api-preview.vercel.app",
            "/api/v1/calls/turn-credentials",
            "fake-jwt",
            "{}"
        )
        assertEquals("https://imi-api-preview.vercel.app/api/v1/calls/turn-credentials", turnRequest.url.toString())

        val repo = CallSignalingRepository(
            auth = null,
            firestore = null,
            apiClient = ImiApiClient("https://imi-api-preview.vercel.app")
        )
        val ice = repo.getIceServers()
        assertFalse(ice.turnAvailable)
        assertEquals(WebRtcSecurityValidator.DEFAULT_PUBLIC_STUN, ice.iceServers)
    }

    @Test
    fun incomingCallOverlayDisplaysCallerAndTriggersReject() {
        var rejected = false
        composeRule.setContent {
            IMITheme {
                WebRtcCallOverlay(
                    state = CallUiState(
                        callId = "call_123",
                        peerUid = "u2",
                        peerName = "وليد",
                        kind = CallKind.VIDEO,
                        isOutgoing = false,
                        phase = CallPhase.RINGING_INCOMING
                    ),
                    onAcceptIncoming = {},
                    onRejectIncoming = { rejected = true },
                    onToggleMic = {},
                    onToggleCamera = {},
                    onSwitchCamera = {},
                    onToggleSpeaker = {},
                    onEndCall = {},
                    onDismissEnded = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("webrtc_call_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("وليد").assertIsDisplayed()
        composeRule.onNodeWithText("مكالمة فيديو واردة").assertIsDisplayed()
        composeRule.onNodeWithTag("webrtc_accept_call_button").assertIsDisplayed()
        composeRule.onNodeWithTag("webrtc_reject_call_button").assertIsDisplayed().performClick()
        assertTrue(rejected)
    }

    @Test
    fun connectedCallOverlayShowsMinimizeAndControlsAndEndsCall() {
        var ended = false
        var micToggled = false
        var minimized = false
        composeRule.setContent {
            IMITheme {
                WebRtcCallOverlay(
                    state = CallUiState(
                        callId = "call_456",
                        peerUid = "u3",
                        peerName = "أحمد",
                        kind = CallKind.AUDIO,
                        isOutgoing = true,
                        phase = CallPhase.CONNECTED,
                        durationSeconds = 65L,
                        rttMs = 34L
                    ),
                    onAcceptIncoming = {},
                    onRejectIncoming = {},
                    onToggleMic = { micToggled = true },
                    onToggleCamera = {},
                    onSwitchCamera = {},
                    onToggleSpeaker = {},
                    onMinimize = { minimized = true },
                    onEndCall = { ended = true },
                    onDismissEnded = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("أحمد").assertIsDisplayed()
        composeRule.onNodeWithText("01:05 • 34ms").assertIsDisplayed()
        composeRule.onNodeWithTag("webrtc_minimize_call_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("webrtc_toggle_mic_button").performClick()
        composeRule.onNodeWithTag("webrtc_end_call_button").performClick()
        assertTrue(minimized)
        assertTrue(micToggled)
        assertTrue(ended)
    }

    @Test
    fun minimizedCallBannerDisplaysReturnBannerAndExpandsOnClick() {
        var expanded = false
        composeRule.setContent {
            IMITheme {
                MinimizedCallBanner(
                    state = CallUiState(
                        callId = "call_789",
                        peerUid = "u4",
                        peerName = "ليلى",
                        kind = CallKind.AUDIO,
                        isOutgoing = true,
                        phase = CallPhase.CONNECTED,
                        durationSeconds = 12L,
                        isMinimized = true
                    ),
                    onExpand = { expanded = true },
                    onToggleMic = {},
                    onEndCall = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("webrtc_minimized_banner").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("اضغط للعودة إلى المكالمة • ليلى").assertIsDisplayed()
        assertTrue(expanded)
    }

    @Test
    fun endedCallOverlayShowsCallAgainAndDismissButtons() {
        var calledAgain = false
        composeRule.setContent {
            IMITheme {
                WebRtcCallOverlay(
                    state = CallUiState(
                        callId = "call_999",
                        conversationId = "conv_1",
                        peerUid = "u5",
                        peerName = "عمر",
                        kind = CallKind.AUDIO,
                        isOutgoing = true,
                        phase = CallPhase.ENDED,
                        errorMessage = "رُفضت المكالمة"
                    ),
                    onAcceptIncoming = {},
                    onRejectIncoming = {},
                    onToggleMic = {},
                    onToggleCamera = {},
                    onSwitchCamera = {},
                    onToggleSpeaker = {},
                    onCallAgain = { calledAgain = true },
                    onEndCall = {},
                    onDismissEnded = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("رُفضت المكالمة").assertIsDisplayed()
        composeRule.onNodeWithTag("webrtc_dismiss_call_button").assertIsDisplayed()
        composeRule.onNodeWithTag("webrtc_call_again_button").assertIsDisplayed().performClick()
        assertTrue(calledAgain)
    }

    @Test
    fun errorOverlayDisplaysRetryButtonAndUnavailableText() {
        var retried = false
        composeRule.setContent {
            IMITheme {
                WebRtcCallOverlay(
                    state = CallUiState(
                        callId = "call_err",
                        conversationId = "conv_1",
                        peerUid = "u5",
                        peerName = "سليم",
                        kind = CallKind.VIDEO,
                        isOutgoing = true,
                        phase = CallPhase.ERROR,
                        errorMessage = "غير متاح: تعذر الاتصال بالشبكة"
                    ),
                    onAcceptIncoming = {},
                    onRejectIncoming = {},
                    onToggleMic = {},
                    onToggleCamera = {},
                    onSwitchCamera = {},
                    onToggleSpeaker = {},
                    onCallAgain = { retried = true },
                    onEndCall = {},
                    onDismissEnded = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تعذر الاتصال").assertIsDisplayed()
        composeRule.onNodeWithText("إعادة المحاولة").assertIsDisplayed().performClick()
        assertTrue(retried)
    }

    @Test
    fun chatCallOptionsDialogTriggersWebRtcCall() {
        var started = false
        composeRule.setContent {
            IMITheme {
                ChatCallOptionsDialog(
                    contactTitle = "سارة",
                    mode = "video",
                    onStartWebRtcCall = { started = true },
                    onDialPhone = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_start_webrtc_call_button").assertIsDisplayed().performClick()
        assertTrue(started)
    }

    @Test
    fun staleIncomingRingingOver60SecondsPerServerClockIsIgnoredWithoutWrites() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val serverNowMs = 1_750_000_120_000L
        var currentElapsedMs = 10_000L
        val clock = ServerClock(
            elapsedRealtimeProvider = { currentElapsedMs },
            fetchRemoteEpochMs = { serverNowMs }
        )
        assertEquals(serverNowMs, clock.ensureSynced())
        currentElapsedMs += 5_000L
        assertEquals(serverNowMs + 5_000L, clock.currentServerTimeMillis())

        val fakeSignaling = FakeSignalingBackend(
            uid = "callee_2",
            available = true,
            serverNowProvider = { clock.currentServerTimeMillis() }
        )
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            enableAudioFeedback = false,
            audioFocusController = FakeAudioFocusController(),
            peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() },
            dispatcher = Dispatchers.Unconfined
        )

        controller.startListeningForIncoming("callee_2")
        fakeSignaling.incomingCallsFlow.emit(
            CallSessionDocument(
                callId = "call_stale_65s",
                callerUid = "caller_1",
                calleeUid = "callee_2",
                type = CallKind.AUDIO,
                state = CallSignalingState.RINGING,
                createdAtMillis = serverNowMs - 65_000L,
                conversationId = "conv_stale"
            )
        )

        assertEquals(CallPhase.IDLE, controller.state.value.phase)
        assertTrue(controller.locallyMissedCallIds.value.contains("call_stale_65s"))
        assertTrue(fakeSignaling.transitions.isEmpty())
        assertTrue(fakeSignaling.cleanedCallIds.isEmpty())
        controller.release()

        // Also verify ImiApiClient.fetchServerTimeMillis parses server HTTP Date header
        val dateClient = ImiApiClient(
            baseUrl = "https://imi-api-preview.vercel.app",
            httpClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Date", "Sat, 29 Nov 2025 10:00:00 GMT")
                        .body("".toResponseBody())
                        .build()
                }
                .build()
        )
        val parsedServerEpoch = dateClient.fetchServerTimeMillis()
        assertTrue(parsedServerEpoch.isSuccess)
        assertTrue((parsedServerEpoch.getOrNull() ?: 0L) > 1_700_000_000_000L)
    }

    @Test
    fun outgoingRateLimiterEnforcesMaxThreeCallsPerMinutePerCallee() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var fakeElapsedMs = 1_000L
        val limiter = OutgoingCallRateLimiter(elapsedRealtimeProvider = { fakeElapsedMs })
        val fakeSignaling = FakeSignalingBackend(uid = "caller_1", available = true)
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            cleanupGraceMs = 0L,
            enableAudioFeedback = false,
            audioFocusController = FakeAudioFocusController(),
            rateLimiter = limiter,
            peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() },
            dispatcher = Dispatchers.Unconfined
        )

        repeat(3) {
            controller.startOutgoingCall("conv_1", "callee_A", "وليد", CallKind.AUDIO)
            assertEquals(CallPhase.RINGING_OUTGOING, controller.state.value.phase)
            controller.endCurrentCall()
            fakeElapsedMs += 5_000L
        }
        assertEquals(3, fakeSignaling.createdCallsCount)

        // 4th call within 60 seconds to same callee must be blocked
        controller.startOutgoingCall("conv_1", "callee_A", "وليد", CallKind.AUDIO)
        assertEquals(CallPhase.ERROR, controller.state.value.phase)
        assertTrue(controller.state.value.errorMessage?.contains("3 مكالمات") == true)
        assertEquals(3, fakeSignaling.createdCallsCount)
        controller.dismissErrorOrEnded()

        // Different callee in same minute is allowed
        controller.startOutgoingCall("conv_2", "callee_B", "عمر", CallKind.AUDIO)
        assertEquals(CallPhase.RINGING_OUTGOING, controller.state.value.phase)
        assertEquals(4, fakeSignaling.createdCallsCount)
        controller.endCurrentCall()

        // Advancing beyond 60s window re-allows callee_A
        fakeElapsedMs += 65_000L
        controller.startOutgoingCall("conv_1", "callee_A", "وليد", CallKind.AUDIO)
        assertEquals(CallPhase.RINGING_OUTGOING, controller.state.value.phase)
        assertEquals(5, fakeSignaling.createdCallsCount)
        controller.release()
    }

    @Test
    fun cannotStartNewCallWhilePreviousCallIsStillOngoing() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeSignaling = FakeSignalingBackend(uid = "caller_1", available = true)
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            enableAudioFeedback = false,
            audioFocusController = FakeAudioFocusController(),
            peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() },
            dispatcher = Dispatchers.Unconfined
        )

        controller.startOutgoingCall("conv_1", "callee_1", "وليد", CallKind.AUDIO)
        assertEquals(CallPhase.RINGING_OUTGOING, controller.state.value.phase)
        assertEquals(1, fakeSignaling.createdCallsCount)

        controller.startOutgoingCall("conv_2", "callee_2", "عمر", CallKind.VIDEO)
        assertEquals("callee_1", controller.state.value.peerUid)
        assertEquals(1, fakeSignaling.createdCallsCount)
        controller.release()
    }

    @Test
    fun callSignalingRejectsInventedStartCallRouteAndRefusesDirectFirestoreCreate() = runBlocking {
        assertTrue(ImiApiClient.CALLS_BACKEND_SUPPORTED)
        try {
            com.walid.chat.data.repository.ImiApiHttp.buildRequest(
                "https://imi-api-preview.vercel.app",
                "/api/v1/calls/start",
                "fake-jwt",
                "{}"
            )
            org.junit.Assert.fail("Expected non-existent /api/v1/calls/start to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected rejection
        }

        val repo = CallSignalingRepository(
            auth = null,
            firestore = null,
            apiClient = ImiApiClient("https://imi-api-preview.vercel.app")
        )
        val createRes = repo.createCall("u2", CallKind.AUDIO)
        assertTrue(createRes.isFailure)
        val transitionRes = repo.transitionState("call_1", CallSignalingState.RINGING, CallSignalingState.DECLINED)
        assertTrue(transitionRes.isFailure)
    }

    @Test
    fun iceFailureShowsFriendlyNetworkArabicErrorWithRetryButton() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeSignaling = FakeSignalingBackend(uid = "caller_1", available = true)
        val fakeSession = FakePeerMediaSession()
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            cleanupGraceMs = 5L,
            enableAudioFeedback = false,
            audioFocusController = FakeAudioFocusController(),
            peerSessionFactory = { _, _, _, _ -> fakeSession },
            dispatcher = Dispatchers.Unconfined
        )

        controller.startOutgoingCall("conv_1", "callee_2", "وليد", CallKind.VIDEO)
        assertTrue(fakeSignaling.createdCallsCount == 1)

        // Trigger ICE FAILED beyond MAX_ICE_RESTARTS (3) -> 4th FAILED transitions to ERROR
        repeat(4) {
            controller.dispatchIceStateForTest(PeerConnection.IceConnectionState.FAILED)
        }

        assertEquals(CallPhase.ERROR, controller.state.value.phase)
        assertEquals("تعذر الاتصال بسبب الشبكة", controller.state.value.errorMessage)

        composeRule.setContent {
            IMITheme {
                val overlayState by controller.state.collectAsStateWithLifecycle()
                WebRtcCallOverlay(
                    state = overlayState,
                    onAcceptIncoming = {},
                    onRejectIncoming = {},
                    onToggleMic = {},
                    onToggleCamera = {},
                    onSwitchCamera = {},
                    onToggleSpeaker = {},
                    onCallAgain = { controller.callAgain() },
                    onEndCall = {},
                    onDismissEnded = { controller.dismissErrorOrEnded() }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تعذر الاتصال بسبب الشبكة").assertIsDisplayed()
        composeRule.onNodeWithText("إعادة المحاولة").assertIsDisplayed()
        controller.release()
    }

    @Test
    fun firstCallDisclosureDialogDisplaysHonestArabicNoticeAndPersistsAck() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testUid = "uid_disclosure_test"
        assertFalse(CallDisclosurePreferences.hasAcknowledgedFirstCallNotice(context, testUid))
        var confirmed = false

        composeRule.setContent {
            IMITheme {
                FirstCallDisclosureDialog(
                    onConfirmContinue = {
                        CallDisclosurePreferences.markFirstCallNoticeAcknowledged(context, testUid)
                        confirmed = true
                    },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("webrtc_first_call_disclosure_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(
            "تعمل المكالمات الصوتية والمرئية حالياً والتطبيق مفتوح عند الطرفين فقط، وقد تمنع بعض الشبكات المقيدة الاتصال المباشر."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("webrtc_first_call_acknowledge_button").performClick()

        assertTrue(confirmed)
        assertTrue(CallDisclosurePreferences.hasAcknowledgedFirstCallNotice(context, testUid))
    }

    @Test
    fun audioFocusRequestedOnAcceptAbandonedOnEndAndSpeakerAndCameraDisposed() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val shadowAudio = Shadows.shadowOf(audioManager)
        val realFocus = AndroidCallAudioFocusController(context)
        assertTrue(realFocus.requestCallFocus())
        assertTrue(shadowAudio.lastAudioFocusRequest != null)
        realFocus.abandonCallFocus()
        assertTrue(shadowAudio.lastAbandonedAudioFocusRequest != null)

        val focusTracker = FakeAudioFocusController()
        val fakeSession = FakePeerMediaSession()
        val fakeSignaling = FakeSignalingBackend(uid = "callee_2", available = true)
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            cleanupGraceMs = 5L,
            enableAudioFeedback = false,
            audioFocusController = focusTracker,
            peerSessionFactory = { _, _, _, _ -> fakeSession },
            dispatcher = Dispatchers.Unconfined
        )

        controller.startListeningForIncoming("callee_2")
        fakeSignaling.incomingCallsFlow.emit(
            CallSessionDocument(
                callId = "call_accept_9",
                callerUid = "caller_1",
                calleeUid = "callee_2",
                type = CallKind.VIDEO,
                state = CallSignalingState.RINGING,
                conversationId = "conv_9"
            )
        )
        assertEquals(CallPhase.RINGING_INCOMING, controller.state.value.phase)
        assertEquals(0, focusTracker.requestCount)

        controller.acceptIncomingCall()
        assertEquals(CallPhase.CONNECTING, controller.state.value.phase)
        assertEquals(1, focusTracker.requestCount)

        controller.toggleSpeakerphone()
        assertFalse(controller.state.value.isSpeakerOn)
        controller.toggleSpeakerphone()
        assertTrue(controller.state.value.isSpeakerOn)
        assertTrue(fakeSession.speakerStates.containsAll(listOf(true, false, true)))

        controller.endCurrentCall()
        assertEquals(CallPhase.IDLE, controller.state.value.phase)
        assertTrue(focusTracker.abandonCount >= 1)
        assertEquals(1, fakeSession.disposeCount)
        controller.release()
    }

    @Test
    fun webRtcCallViewModelPreservesControllerAcrossRotationAndReleasesOnClear() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val createdSessions = mutableListOf<FakePeerMediaSession>()
        val vm = WebRtcCallViewModel(app) { ctx ->
            WebRtcCallController(
                context = ctx,
                signaling = FakeSignalingBackend(uid = "u1", available = true),
                isOnlineProvider = { true },
                observeOnlineFlow = { flowOf(true) },
                cleanupGraceMs = 5L,
                enableAudioFeedback = false,
                audioFocusController = FakeAudioFocusController(),
                peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession().also { createdSessions.add(it) } },
                dispatcher = Dispatchers.Unconfined
            )
        }

        val controllerBeforeRotation = vm.getOrCreateController("u1")
        controllerBeforeRotation.startOutgoingCall("conv_1", "u2", "وليد", CallKind.VIDEO)
        assertEquals(1, createdSessions.size)
        assertEquals(0, createdSessions.first().disposeCount)

        // Simulate Activity recreation on screen rotation returning same ViewModel controller
        val controllerAfterRotation = vm.getOrCreateController("u1")
        assertSame(controllerBeforeRotation, controllerAfterRotation)
        assertEquals(0, createdSessions.first().disposeCount)

        // Simulate Activity finishing / Back exit calling ViewModel.onCleared()
        vm.onCleared()
        assertEquals(1, createdSessions.first().disposeCount)
    }

    @Test
    fun serverClockFallbackUsesSnapshotTimeWithMarginOnHttp302AndDisconnect() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val redirectClient = ImiApiClient(
            baseUrl = "https://imi-api-preview.vercel.app",
            httpClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://portal.example.com")
                        .header("Date", "Sat, 29 Nov 2025 10:00:00 GMT")
                        .body("".toResponseBody())
                        .build()
                }
                .build()
        )
        assertTrue(redirectClient.fetchServerTimeMillis().isFailure)

        val offlineClient = ImiApiClient(
            baseUrl = "https://imi-api-preview.vercel.app",
            httpClient = OkHttpClient.Builder()
                .addInterceptor { throw IOException("No network") }
                .build()
        )
        assertTrue(offlineClient.fetchServerTimeMillis().isFailure)

        var elapsedMs = 10_000L
        val clock = ServerClock(
            elapsedRealtimeProvider = { elapsedMs },
            fetchRemoteEpochMs = { redirectClient.fetchServerTimeMillis().getOrNull() }
        )
        assertNull(clock.ensureSynced())
        assertNull(clock.currentServerTimeMillis())

        val baseSnapshotTs = 1_750_000_000_000L
        clock.recordFirestoreSnapshotTime(baseSnapshotTs)
        elapsedMs += 20_000L // Fallback time is now baseSnapshotTs + 20_000ms

        val fakeSignaling = FakeSignalingBackend(
            uid = "callee_2",
            available = true,
            serverNowProvider = { clock.currentServerTimeMillis() },
            fallbackSnapshotNowProvider = { clock.currentFallbackSnapshotTimeMillis() }
        )
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            enableAudioFeedback = false,
            audioFocusController = FakeAudioFocusController(),
            peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() },
            dispatcher = Dispatchers.Unconfined
        )

        controller.startListeningForIncoming("callee_2")

        // Old call (age = 90s > 60s + 15s margin) MUST be rejected locally without writes
        fakeSignaling.incomingCallsFlow.emit(
            CallSessionDocument(
                callId = "call_old_fallback",
                callerUid = "caller_1",
                calleeUid = "callee_2",
                type = CallKind.AUDIO,
                state = CallSignalingState.RINGING,
                createdAtMillis = baseSnapshotTs - 70_000L,
                conversationId = "conv_1"
            )
        )
        assertEquals(CallPhase.IDLE, controller.state.value.phase)
        assertTrue(controller.locallyMissedCallIds.value.contains("call_old_fallback"))
        assertTrue(fakeSignaling.transitions.isEmpty())

        // Fresh call (age = 30s <= 60s + 15s margin) MUST still be accepted (not ignored)
        fakeSignaling.incomingCallsFlow.emit(
            CallSessionDocument(
                callId = "call_fresh_fallback",
                callerUid = "caller_1",
                calleeUid = "callee_2",
                type = CallKind.AUDIO,
                state = CallSignalingState.RINGING,
                createdAtMillis = baseSnapshotTs - 10_000L,
                conversationId = "conv_2"
            )
        )
        assertEquals(CallPhase.RINGING_INCOMING, controller.state.value.phase)
        assertEquals("call_fresh_fallback", controller.state.value.callId)
        controller.release()
    }

    @Test
    fun incomingListenerOpensSingleInstanceInForegroundAndClosesOnBackgroundOrSignOut() = runBlocking {
        assertEquals(1L, CallSignalingRepository.INCOMING_QUERY_LIMIT)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeSignaling = FakeSignalingBackend(uid = "callee_2", available = true)
        val controller = WebRtcCallController(
            context = context,
            signaling = fakeSignaling,
            isOnlineProvider = { true },
            observeOnlineFlow = { flowOf(true) },
            enableAudioFeedback = false,
            audioFocusController = FakeAudioFocusController(),
            peerSessionFactory = { _, _, _, _ -> FakePeerMediaSession() },
            dispatcher = Dispatchers.Unconfined
        )

        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        owner.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> controller.startListeningForIncoming("callee_2")
                    Lifecycle.Event.ON_STOP -> controller.stopListeningForIncoming()
                    else -> Unit
                }
            }
        )

        assertEquals(0, fakeSignaling.activeIncomingListeners)
        assertFalse(controller.isIncomingListenerActive.value)

        // Foreground ON_START opens exactly 1 listener
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertEquals(1, fakeSignaling.activeIncomingListeners)
        assertTrue(controller.isIncomingListenerActive.value)

        // Duplicate start call for same UID does not open a 2nd listener
        controller.startListeningForIncoming("callee_2")
        assertEquals(1, fakeSignaling.activeIncomingListeners)

        // Moving to background ON_STOP closes the listener immediately
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        assertEquals(0, fakeSignaling.activeIncomingListeners)
        assertFalse(controller.isIncomingListenerActive.value)

        // Returning to foreground ON_START re-opens 1 listener; release (sign-out) closes it
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertEquals(1, fakeSignaling.activeIncomingListeners)
        controller.release()
        assertEquals(0, fakeSignaling.activeIncomingListeners)
        assertFalse(controller.isIncomingListenerActive.value)
    }

    @Test
    fun frenchLocaleEmitsZeroArabicCharactersInControllerErrors() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LanguagePreferences.write(context, AppLanguage.FRENCH)
        val arabicRegex = Regex("[\\u0600-\\u06FF]")
        val offlineController = WebRtcCallController(
            context = context,
            signaling = FakeSignalingBackend(uid = "caller_fr", available = true),
            isOnlineProvider = { false },
            observeOnlineFlow = { flowOf(false) },
            enableAudioFeedback = false,
            audioFocusController = FakeAudioFocusController(),
            dispatcher = Dispatchers.Unconfined
        )

        offlineController.startOutgoingCall("conv_fr", "callee_fr", "", CallKind.AUDIO)
        assertEquals(CallPhase.ERROR, offlineController.state.value.phase)
        val errMsg = offlineController.state.value.errorMessage.orEmpty()
        assertTrue(errMsg.isNotBlank())
        assertFalse("Expected French error message without Arabic characters: $errMsg", arabicRegex.containsMatchIn(errMsg))
        assertFalse(arabicRegex.containsMatchIn(offlineController.state.value.peerName))
        offlineController.release()
    }
}

private class FakeSignalingBackend(
    private val uid: String,
    private val available: Boolean,
    private val serverNowProvider: () -> Long? = { null },
    private val fallbackSnapshotNowProvider: () -> Long? = { null }
) : CallSignalingBackend {
    val transitions = mutableListOf<Pair<String, CallSignalingState>>()
    val cleanedCallIds = mutableListOf<String>()
    val incomingCallsFlow = MutableSharedFlow<CallSessionDocument?>(replay = 1)
    private val callDocsFlow = MutableStateFlow<CallSessionDocument?>(null)
    var createdCallsCount = 0
    var activeIncomingListeners = 0
    var failSubmitOffer = false

    override fun currentUid(): String? = uid
    override fun isServiceAvailable(): Boolean = available
    override fun serverNowMillis(): Long? = serverNowProvider()
    override fun fallbackSnapshotNowMillis(): Long? = fallbackSnapshotNowProvider()

    override suspend fun getIceServers(): IceFetchResult =
        IceFetchResult(iceServers = WebRtcSecurityValidator.DEFAULT_PUBLIC_STUN, turnAvailable = false)

    override suspend fun createCall(calleeUid: String, type: CallKind): Result<String> {
        createdCallsCount += 1
        val newCallId = "call_fake_$createdCallsCount"
        callDocsFlow.value = CallSessionDocument(
            callId = newCallId,
            callerUid = uid,
            calleeUid = calleeUid,
            type = type,
            state = CallSignalingState.RINGING,
            conversationId = "conv_1"
        )
        return Result.success(newCallId)
    }

    override suspend fun transitionState(
        callId: String,
        fromState: CallSignalingState?,
        toState: CallSignalingState
    ): Result<CallSignalingState> {
        val next = CallStateMachine.transition(fromState, toState)
        transitions.add(callId to next)
        callDocsFlow.value = callDocsFlow.value?.takeIf { it.callId == callId }?.copy(state = next)
        return Result.success(next)
    }

    override suspend fun submitOffer(callId: String, sdp: String, revision: Int): Result<Unit> {
        if (failSubmitOffer) return Result.failure(IllegalStateException("فشل إرسال العرض"))
        callDocsFlow.value = callDocsFlow.value?.takeIf { it.callId == callId }?.copy(
            offer = SdpPayload(type = "offer", sdp = sdp, from = uid, revision = revision)
        )
        return Result.success(Unit)
    }

    override suspend fun submitAnswer(
        callId: String,
        sdp: String,
        revision: Int,
        alsoMarkConnecting: Boolean
    ): Result<Unit> {
        callDocsFlow.value = callDocsFlow.value?.takeIf { it.callId == callId }?.copy(
            answer = SdpPayload(type = "answer", sdp = sdp, from = uid, revision = revision),
            state = if (alsoMarkConnecting) CallSignalingState.CONNECTING else (callDocsFlow.value?.state ?: CallSignalingState.CONNECTING)
        )
        return Result.success(Unit)
    }

    override suspend fun addIceCandidate(callId: String, payload: IceCandidatePayload): Result<Unit> =
        Result.success(Unit)

    override fun observeCallDocument(callId: String): Flow<CallSessionDocument?> = callDocsFlow
    override fun observeRemoteCandidates(callId: String): Flow<IceCandidatePayload> = flowOf()
    override fun observeIncomingCalls(currentUid: String): Flow<CallSessionDocument?> = flow {
        activeIncomingListeners += 1
        try {
            incomingCallsFlow.collect { emit(it) }
        } finally {
            activeIncomingListeners -= 1
        }
    }
    override suspend fun fetchPeerDisplayName(uid: String): String = "وليد"

    override suspend fun cleanupCallDocuments(callId: String): Result<Unit> {
        cleanedCallIds.add(callId)
        if (callDocsFlow.value?.callId == callId) {
            callDocsFlow.value = null
        }
        return Result.success(Unit)
    }
}

private class FakeAudioFocusController : CallAudioFocusController {
    var requestCount = 0
    var abandonCount = 0

    override fun requestCallFocus(): Boolean {
        requestCount += 1
        return true
    }

    override fun abandonCallFocus() {
        abandonCount += 1
    }
}

private class FakePeerMediaSession(
    val onIceChange: ((PeerConnection.IceConnectionState) -> Unit)? = null
) : PeerMediaSession {
    var disposeCount = 0
    val speakerStates = mutableListOf<Boolean>()
    override val eglContext: org.webrtc.EglBase.Context? = null
    override val localVideoTrack: org.webrtc.VideoTrack? = null
    override fun isSignalingStable(): Boolean = true
    override suspend fun rollbackLocalDescription() = Unit
    override suspend fun createOffer(iceRestart: Boolean): String = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\n"
    override suspend fun createAnswer(): String = "v=0\r\no=- 2 2 IN IP4 127.0.0.1\r\n"
    override suspend fun setRemoteSdp(type: org.webrtc.SessionDescription.Type, sdp: String) = Unit
    override fun addRemoteIceCandidate(payload: IceCandidatePayload) = Unit
    override fun setMicEnabled(enabled: Boolean) = Unit
    override fun setCameraEnabled(enabled: Boolean) = Unit
    override fun switchCamera() = Unit
    override fun setSpeakerphone(enabled: Boolean) {
        speakerStates.add(enabled)
    }
    override fun setAudioRoute(route: AudioRoute) {
        speakerStates.add(route == AudioRoute.SPEAKER)
    }
    override suspend fun readConnectionMetrics(): ConnectionMetrics = ConnectionMetrics(rttMs = 20L, localCandidateType = "host")
    override fun dispose() {
        disposeCount += 1
    }
}
