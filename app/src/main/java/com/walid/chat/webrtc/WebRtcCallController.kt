package com.walid.chat.webrtc

import android.content.Context
import com.walid.chat.core.AudioRoutePreference
import com.walid.chat.core.CallPreferences
import com.walid.chat.core.CallSettings
import com.walid.chat.core.ImiNotificationHelper
import com.walid.chat.core.IncomingCallAlerts
import com.walid.chat.core.PrivacyPreferences
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LanguagePreferences
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ServerErrorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription

/**
 * Coordinates 1-to-1 WhatsApp-style WebRTC calls using Spark-free Firestore signaling:
 * - Perfect Negotiation (polite callee / impolite caller)
 * - Automatic ICE restart on network change or ICE failure
 * - 45-second outgoing ring expiration -> `missed`
 * - Scoped Firestore & network listeners active ONLY during an ongoing call
 * - Deterministic Firestore document cleanup on termination
 * - Crash-free behavior when offline or Firebase is uninitialized
 */
class WebRtcCallController(
    context: Context,
    private val signaling: CallSignalingBackend = CallSignalingRepository.create(context),
    private val isOnlineProvider: () -> Boolean = {
        runCatching { NetworkMonitor.isOnline(context.applicationContext) }.getOrDefault(true)
    },
    private val observeOnlineFlow: () -> Flow<Boolean> = {
        NetworkMonitor.observeOnline(context.applicationContext)
    },
    private val ringTimeoutMs: Long = DEFAULT_RING_TIMEOUT_MS,
    private val incomingStaleWindowMs: Long = CallStateMachine.STALE_RING_WINDOW_MS,
    private val cleanupGraceMs: Long = DEFAULT_CLEANUP_GRACE_MS,
    private val enableAudioFeedback: Boolean = true,
    private val audioFocusController: CallAudioFocusController = AndroidCallAudioFocusController(context),
    private val rateLimiter: OutgoingCallRateLimiter = OutgoingCallRateLimiter(),
    private val serverNowProvider: () -> Long? = { signaling.serverNowMillis() },
    private val fallbackSnapshotNowProvider: () -> Long? = { signaling.fallbackSnapshotNowMillis() },
    private val peerSessionFactory: ((
        callId: String,
        isCaller: Boolean,
        kind: CallKind,
        iceServers: List<IceServerConfig>
    ) -> PeerMediaSession)? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val audioFeedback: WebRtcAudioFeedback? =
        if (enableAudioFeedback) runCatching { WebRtcAudioFeedback(appContext) }.getOrNull() else null

    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private val _locallyMissedCallIds = MutableStateFlow<Set<String>>(emptySet())
    val locallyMissedCallIds: StateFlow<Set<String>> = _locallyMissedCallIds.asStateFlow()

    private val _isIncomingListenerActive = MutableStateFlow(false)
    val isIncomingListenerActive: StateFlow<Boolean> = _isIncomingListenerActive.asStateFlow()

    private var peerSession: PeerMediaSession? = null
    private var incomingJob: Job? = null
    private var listeningUid: String? = null
    private var incomingExpiryJob: Job? = null
    private var callDocJob: Job? = null
    private var candidatesJob: Job? = null
    private var networkJob: Job? = null
    private var timerJob: Job? = null
    private var statsJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var terminationJob: Job? = null
    private var pendingIncomingDoc: CallSessionDocument? = null

    private var currentSignalingState: CallSignalingState? = null
    private var sawCallDocument = false
    private var makingOffer = false
    private var localOfferRevision = 0
    private var appliedRemoteOfferKey: String? = null
    private var appliedRemoteAnswerKey: String? = null
    private var inFlightOfferKey: String? = null
    private var inFlightAnswerKey: String? = null
    private var localIceRestartsUsed = 0
    private var iceRestartInFlight = false
    private var isActiveCaller = true

    init {
        if (enableAudioFeedback) scope.launch {
            IncomingCallAlerts.remoteStops.collect { id ->
                val current = _state.value
                if (current.callId == id && current.phase == CallPhase.RINGING_INCOMING) resetToIdle()
            }
        }
    }

    fun startListeningForIncoming(currentUid: String) {
        if (!signaling.isServiceAvailable() || currentUid.isBlank()) {
            stopListeningForIncoming()
            return
        }
        if (incomingJob?.isActive == true && listeningUid == currentUid) {
            return
        }
        stopListeningForIncoming()
        listeningUid = currentUid
        _isIncomingListenerActive.value = true
        incomingJob = scope.launch {
            try {
                signaling.observeIncomingCalls(currentUid).collect { incoming ->
                    val currentPhase = _state.value.phase
                    if (incoming != null) {
                        if (incoming.callId in _locallyMissedCallIds.value) {
                            return@collect
                        }
                        val serverNow = serverNowProvider()
                        val fallbackNow = fallbackSnapshotNowProvider()
                        if (CallStateMachine.isIncomingCallStale(
                                doc = incoming,
                                serverNowMillis = serverNow,
                                fallbackSnapshotNowMillis = fallbackNow,
                                staleAfterMs = incomingStaleWindowMs
                            )
                        ) {
                            // Ignore stale ringing doc locally as missed without extra Firestore writes.
                            _locallyMissedCallIds.update { it + incoming.callId }
                            ImiNotificationHelper.cancelCallNotification(appContext, incoming.callId)
                            return@collect
                        }
                        if (currentPhase == CallPhase.IDLE) {
                            pendingIncomingDoc = incoming
                            val peerName = signaling.fetchPeerDisplayName(incoming.callerUid)
                            val initialRoute = resolveInitialAudioRoute(incoming.type)
                            if (enableAudioFeedback && IncomingCallAlerts.isClosed(incoming.callId)) return@collect
                            _state.value = CallUiState(
                                callId = incoming.callId,
                                conversationId = incoming.conversationId,
                                peerUid = incoming.callerUid,
                                peerName = peerName,
                                kind = incoming.type,
                                isOutgoing = false,
                                phase = CallPhase.RINGING_INCOMING,
                                isCameraEnabled = incoming.type == CallKind.VIDEO,
                                isSpeakerOn = initialRoute == AudioRoute.SPEAKER,
                                audioRoute = initialRoute,
                                isMinimized = false,
                                isControlsVisible = true
                            )
                            currentSignalingState = CallSignalingState.RINGING
                            startLocalIncomingExpiry(incoming, serverNow, fallbackNow)
                        }
                    } else if (currentPhase == CallPhase.RINGING_INCOMING) {
                        val activeId = _state.value.callId
                        if (pendingIncomingDoc?.callId == activeId) {
                            ImiNotificationHelper.cancelCallNotification(appContext, activeId)
                            resetToIdle()
                        }
                    }
                }
            } finally {
                _isIncomingListenerActive.value = false
            }
        }
    }

    fun stopListeningForIncoming() {
        incomingJob?.cancel()
        incomingJob = null
        listeningUid = null
        _isIncomingListenerActive.value = false
    }

    fun openIncomingCallById(callId: String) {
        if (callId.isBlank()) return
        val current = _state.value
        if (current.callId == callId && current.phase.isOngoingCall) {
            _state.value = current.copy(isMinimized = false)
            return
        }
        if (current.phase != CallPhase.IDLE) return
        scope.launch {
            val doc = signaling.fetchCallDocument(callId) ?: return@launch
            if (doc.state != CallSignalingState.RINGING) return@launch
            val myUid = signaling.currentUid() ?: return@launch
            if (doc.calleeUid != myUid) return@launch
            if (doc.callId in _locallyMissedCallIds.value) return@launch

            val serverNow = serverNowProvider()
            val fallbackNow = fallbackSnapshotNowProvider()
            if (CallStateMachine.isIncomingCallStale(
                    doc = doc,
                    serverNowMillis = serverNow,
                    fallbackSnapshotNowMillis = fallbackNow,
                    staleAfterMs = incomingStaleWindowMs
                )
            ) {
                _locallyMissedCallIds.update { it + doc.callId }
                ImiNotificationHelper.cancelCallNotification(appContext, doc.callId)
                return@launch
            }

            if (_state.value.phase == CallPhase.IDLE) {
                pendingIncomingDoc = doc
                val peerName = signaling.fetchPeerDisplayName(doc.callerUid)
                val initialRoute = resolveInitialAudioRoute(doc.type)
                if (enableAudioFeedback && IncomingCallAlerts.isClosed(doc.callId)) return@launch
                _state.value = CallUiState(
                    callId = doc.callId,
                    conversationId = doc.conversationId,
                    peerUid = doc.callerUid,
                    peerName = peerName,
                    kind = doc.type,
                    isOutgoing = false,
                    phase = CallPhase.RINGING_INCOMING,
                    isCameraEnabled = doc.type == CallKind.VIDEO,
                    isSpeakerOn = initialRoute == AudioRoute.SPEAKER,
                    audioRoute = initialRoute,
                    isMinimized = false,
                    isControlsVisible = true
                )
                currentSignalingState = CallSignalingState.RINGING
                startLocalIncomingExpiry(doc, serverNow, fallbackNow)
            }
        }
    }

    private fun startLocalIncomingExpiry(
        incoming: CallSessionDocument,
        serverNow: Long?,
        fallbackSnapshotNow: Long?
    ) {
        incomingExpiryJob?.cancel()
        val ringFor = CallStateMachine.remainingIncomingRingWindowMs(
            doc = incoming,
            serverNowMillis = serverNow,
            fallbackSnapshotNowMillis = fallbackSnapshotNow,
            staleAfterMs = minOf(incomingStaleWindowMs, IncomingCallAlerts.RING_LIMIT_MS),
            fallbackMarginMs = 0L
        )
        if (enableAudioFeedback && ringFor > 0L) {
            val alertsEnabled = PrivacyPreferences.read(appContext, incoming.calleeUid).pushCallsEnabled
            val posted = alertsEnabled && runCatching {
                IncomingCallAlerts.show(
                    appContext, incoming.conversationId, incoming.callId, incoming.type.wireValue,
                    _state.value.peerName, currentStrings().callsVoiceCallMode, ringFor
                )
            }.getOrDefault(false)
            if (!posted && !IncomingCallAlerts.isClosed(incoming.callId)) {
                audioFeedback?.startIncomingRingtone(vibrateEnabled = readCallSettingsSafe().vibrateOnIncoming)
            }
        }
        incomingExpiryJob = scope.launch {
            delay(ringFor)
            if (_state.value.callId == incoming.callId && _state.value.phase == CallPhase.RINGING_INCOMING) {
                _locallyMissedCallIds.update { it + incoming.callId }
                ImiNotificationHelper.cancelCallNotification(appContext, incoming.callId)
                resetToIdle()
            }
        }
    }

    fun startOutgoingCall(
        conversationId: String,
        calleeUid: String,
        peerName: String,
        kind: CallKind
    ) {
        if (_state.value.phase.isOngoingCall) return
        if (terminationJob?.isActive == true) {
            setErrorState(currentStrings().webrtcPreviousCallEnding)
            return
        }
        resetSessionArtifacts()

        val strings = currentStrings()
        val safeName = peerName.ifBlank { strings.notifDefaultSenderName }
        val initialRoute = resolveInitialAudioRoute(kind)
        _state.value = CallUiState(
            conversationId = conversationId,
            peerUid = calleeUid,
            peerName = safeName,
            kind = kind,
            isOutgoing = true,
            phase = CallPhase.CREATING,
            isCameraEnabled = kind == CallKind.VIDEO,
            isSpeakerOn = initialRoute == AudioRoute.SPEAKER,
            audioRoute = initialRoute
        )

        if (!signaling.isServiceAvailable() || signaling.currentUid() == null) {
            setErrorState(strings.webrtcServiceUnavailable)
            return
        }
        if (!isOnlineProvider()) {
            setErrorState(strings.webrtcNetworkError)
            return
        }
        if (!rateLimiter.tryAcquire(calleeUid)) {
            setErrorState(strings.webrtcRateLimitExceeded)
            return
        }

        isActiveCaller = true
        audioFocusController.requestCallFocus()
        audioFeedback?.startOutgoingRingback(scope)
        refreshProximityLock()

        scope.launch {
            val callId = signaling.createCall(calleeUid = calleeUid, type = kind)
                .getOrElse { err ->
                    setErrorState(sanitizeCallErrorMessage(err, currentStrings().webrtcCallGenericError))
                    return@launch
                }

            currentSignalingState = CallSignalingState.RINGING
            _state.update { it.copy(callId = callId, phase = CallPhase.RINGING_OUTGOING) }
            syncOngoingCallForegroundService()
            startOutgoingRingTimeout(callId)

            val iceResult = signaling.getIceServers()
            val prevStateBeforeSession = currentSignalingState
            val session = createPeerSession(callId, isCaller = true, kind = kind, iceServers = iceResult.iceServers)
                ?: run {
                    terminateAndCleanup(
                        callId = callId,
                        targetState = CallSignalingState.FAILED,
                        fromStateOverride = prevStateBeforeSession,
                        keepError = true
                    )
                    return@launch
                }

            _state.update {
                it.copy(
                    turnConfigured = iceResult.turnAvailable,
                    warningMessage = iceResult.warningMessage,
                    localVideoTrack = session.localVideoTrack,
                    eglContext = session.eglContext
                )
            }

            try {
                makingOffer = true
                localOfferRevision += 1
                val offerSdp = session.createOffer(iceRestart = false)
                signaling.submitOffer(callId, offerSdp, localOfferRevision).getOrThrow()
                makingOffer = false
                attachSignalingListeners(callId = callId, isCaller = true)
            } catch (e: CancellationException) {
                makingOffer = false
                throw e
            } catch (err: Exception) {
                makingOffer = false
                val prev = currentSignalingState
                setErrorState(sanitizeCallErrorMessage(err, currentStrings().webrtcNetworkError))
                terminateAndCleanup(
                    callId = callId,
                    targetState = CallSignalingState.FAILED,
                    fromStateOverride = prev,
                    keepError = true
                )
            }
        }
    }

    fun acceptIncomingCall() {
        val incoming = pendingIncomingDoc ?: return
        if (_state.value.phase != CallPhase.RINGING_INCOMING) return
        if (!signaling.isServiceAvailable()) {
            setErrorState(currentStrings().webrtcServiceUnavailable)
            return
        }
        if (!isOnlineProvider()) {
            setErrorState(currentStrings().webrtcNetworkError)
            return
        }

        val callId = incoming.callId
        pendingIncomingDoc = null
        incomingExpiryJob?.cancel()
        incomingExpiryJob = null
        isActiveCaller = false
        audioFocusController.requestCallFocus()
        audioFeedback?.stopRingingAndRingback()
        ImiNotificationHelper.cancelCallNotification(appContext, callId)
        _state.update { it.copy(phase = CallPhase.CONNECTING, isMinimized = false) }
        syncOngoingCallForegroundService()
        refreshProximityLock()

        scope.launch {
            val transitionResult = signaling.transitionState(
                callId = callId,
                fromState = CallSignalingState.RINGING,
                toState = CallSignalingState.CONNECTING
            )
            if (transitionResult.isFailure) {
                setErrorState(
                    sanitizeCallErrorMessage(
                        transitionResult.exceptionOrNull(),
                        currentStrings().webrtcAcceptFailed
                    )
                )
                return@launch
            }
            currentSignalingState = CallSignalingState.CONNECTING

            val iceResult = signaling.getIceServers()
            val prevStateBeforeSession = currentSignalingState
            val session = createPeerSession(callId, isCaller = false, kind = incoming.type, iceServers = iceResult.iceServers)
                ?: run {
                    terminateAndCleanup(
                        callId = callId,
                        targetState = CallSignalingState.FAILED,
                        fromStateOverride = prevStateBeforeSession,
                        keepError = true
                    )
                    return@launch
                }

            _state.update {
                it.copy(
                    turnConfigured = iceResult.turnAvailable,
                    warningMessage = iceResult.warningMessage,
                    localVideoTrack = session.localVideoTrack,
                    eglContext = session.eglContext
                )
            }
            attachSignalingListeners(callId = callId, isCaller = false)
            handleRemoteOfferIfReady(callId, isCaller = false, session = session, doc = incoming)
        }
    }

    fun rejectIncomingCall() {
        val callId = _state.value.callId ?: return
        audioFeedback?.stopAll()
        ImiNotificationHelper.cancelCallNotification(appContext, callId)
        val fromState = currentSignalingState ?: CallSignalingState.RINGING
        resetToIdle()
        terminationJob = scope.launch {
            withContext(NonCancellable) {
                if (CallStateMachine.canTransition(fromState, CallSignalingState.DECLINED)) {
                    signaling.transitionState(callId, fromState, CallSignalingState.DECLINED)
                }
                delay(cleanupGraceMs)
                signaling.cleanupCallDocuments(callId)
            }
        }
    }

    fun toggleMic() {
        val nextMuted = !_state.value.isMicMuted
        peerSession?.setMicEnabled(!nextMuted)
        _state.update { it.copy(isMicMuted = nextMuted) }
    }

    fun toggleCamera() {
        if (_state.value.kind != CallKind.VIDEO) return
        val nextEnabled = !_state.value.isCameraEnabled
        peerSession?.setCameraEnabled(nextEnabled)
        _state.update { it.copy(isCameraEnabled = nextEnabled) }
    }

    fun switchCamera() {
        if (_state.value.kind == CallKind.VIDEO) {
            peerSession?.switchCamera()
        }
    }

    fun toggleSpeakerphone() {
        val nextRoute = if (_state.value.isSpeakerOn) AudioRoute.EARPIECE else AudioRoute.SPEAKER
        selectAudioRoute(nextRoute)
    }

    fun selectAudioRoute(route: AudioRoute) {
        val btAvail = peerSession?.isBluetoothHeadsetAvailable() ?: _state.value.isBluetoothAvailable
        peerSession?.setAudioRoute(route)
        _state.update {
            it.copy(
                audioRoute = route,
                isSpeakerOn = route == AudioRoute.SPEAKER,
                isBluetoothAvailable = btAvail
            )
        }
        refreshProximityLock()
    }

    fun cycleAudioRoute() {
        val current = _state.value.audioRoute
        val btAvailable = peerSession?.isBluetoothHeadsetAvailable() ?: _state.value.isBluetoothAvailable
        val next = when (current) {
            AudioRoute.EARPIECE -> AudioRoute.SPEAKER
            AudioRoute.SPEAKER -> if (btAvailable) AudioRoute.BLUETOOTH else AudioRoute.EARPIECE
            AudioRoute.BLUETOOTH -> AudioRoute.EARPIECE
        }
        selectAudioRoute(next)
    }

    fun minimizeCall() {
        if (_state.value.phase in ACTIVE_MINIMIZABLE_PHASES) {
            _state.update { it.copy(isMinimized = true) }
        }
    }

    fun expandCall() {
        _state.update { it.copy(isMinimized = false, isControlsVisible = true) }
    }

    fun toggleControlsVisibility() {
        if (_state.value.kind == CallKind.VIDEO && _state.value.phase == CallPhase.CONNECTED) {
            _state.update { it.copy(isControlsVisible = !it.isControlsVisible) }
        }
    }

    fun callAgain() {
        val snapshot = _state.value
        if (snapshot.phase.isOngoingCall) return
        val conversationId = snapshot.conversationId.orEmpty()
        val peerUid = snapshot.peerUid.takeIf { it.isNotBlank() } ?: return
        val peerName = snapshot.peerName
        val kind = snapshot.kind
        resetToIdle()
        startOutgoingCall(conversationId, peerUid, peerName, kind)
    }

    fun endCurrentCall(keepErrorVisible: Boolean = false) {
        val callId = _state.value.callId
        val fromState = currentSignalingState
        ImiNotificationHelper.cancelCallNotification(appContext, callId)
        audioFeedback?.playCallEndedTone(scope)
        resetSessionArtifacts()
        if (!keepErrorVisible) {
            _state.value = CallUiState()
        } else {
            _state.update {
                it.copy(
                    isMinimized = false,
                    localVideoTrack = null,
                    remoteVideoTrack = null,
                    eglContext = null
                )
            }
        }
        if (!callId.isNullOrBlank()) {
            terminateAndCleanup(
                callId = callId,
                targetState = CallSignalingState.ENDED,
                fromStateOverride = fromState,
                keepError = keepErrorVisible
            )
        }
    }

    fun dismissErrorOrEnded() {
        resetToIdle()
    }

    fun release() {
        stopListeningForIncoming()
        endCurrentCall(keepErrorVisible = false)
        audioFocusController.abandonCallFocus()
        audioFeedback?.stopAll()
        scope.cancel()
    }

    private fun startOutgoingRingTimeout(callId: String) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = scope.launch {
            delay(ringTimeoutMs)
            if (_state.value.callId == callId && _state.value.phase == CallPhase.RINGING_OUTGOING) {
                audioFeedback?.playCallEndedTone(scope)
                val fromState = currentSignalingState ?: CallSignalingState.RINGING
                resetSessionArtifacts()
                _state.update {
                    it.copy(
                        phase = CallPhase.ENDED,
                        isMinimized = false,
                        errorMessage = currentStrings().webrtcNoAnswer,
                        localVideoTrack = null,
                        remoteVideoTrack = null,
                        eglContext = null
                    )
                }
                terminateAndCleanup(
                    callId = callId,
                    targetState = CallSignalingState.MISSED,
                    fromStateOverride = fromState,
                    keepError = true
                )
            }
        }
    }

    private fun createPeerSession(
        callId: String,
        isCaller: Boolean,
        kind: CallKind,
        iceServers: List<IceServerConfig>
    ): PeerMediaSession? {
        return try {
            val callPrefs = readCallSettingsSafe()
            val custom = peerSessionFactory?.invoke(callId, isCaller, kind, iceServers)
            val created = custom ?: WebRtcPeerSession(
                context = appContext,
                iceServers = iceServers,
                isVideoCall = kind == CallKind.VIDEO,
                initialAudioRoute = _state.value.audioRoute,
                lowDataMode = callPrefs.lowDataMode,
                onLocalIceCandidate = { payload ->
                    scope.launch { signaling.addIceCandidate(callId, payload) }
                },
                onIceConnectionChange = { iceState ->
                    handleIceStateChanged(callId = callId, isCaller = isCaller, iceState = iceState)
                },
                onRemoteVideoTrack = { track ->
                    _state.update { it.copy(remoteVideoTrack = track) }
                }
            )
            created.setAudioRoute(_state.value.audioRoute)
            val btAvail = created.isBluetoothHeadsetAvailable()
            _state.update { it.copy(isBluetoothAvailable = btAvail) }
            created.also { peerSession = it }
        } catch (_: Throwable) {
            setErrorState(currentStrings().webrtcAudioCameraInitFailed)
            null
        }
    }

    private fun attachSignalingListeners(callId: String, isCaller: Boolean) {
        callDocJob?.cancel()
        candidatesJob?.cancel()
        networkJob?.cancel()

        callDocJob = scope.launch {
            signaling.observeCallDocument(callId).collect { doc ->
                if (doc == null) {
                    if (sawCallDocument &&
                        _state.value.phase.isActiveSession &&
                        _state.value.phase !in setOf(CallPhase.ENDED, CallPhase.ERROR)
                    ) {
                        audioFeedback?.playCallEndedTone(scope)
                        resetToIdle()
                    }
                    return@collect
                }
                sawCallDocument = true
                currentSignalingState = doc.state
                when (doc.state) {
                    CallSignalingState.DECLINED -> {
                        audioFeedback?.playCallEndedTone(scope)
                        resetSessionArtifacts()
                        _state.update {
                            it.copy(
                                phase = CallPhase.ENDED,
                                isMinimized = false,
                                errorMessage = currentStrings().webrtcCallDeclined,
                                localVideoTrack = null,
                                remoteVideoTrack = null,
                                eglContext = null
                            )
                        }
                        return@collect
                    }
                    CallSignalingState.MISSED -> {
                        audioFeedback?.playCallEndedTone(scope)
                        resetSessionArtifacts()
                        _state.update {
                            it.copy(
                                phase = CallPhase.ENDED,
                                isMinimized = false,
                                errorMessage = currentStrings().webrtcNoAnswer,
                                localVideoTrack = null,
                                remoteVideoTrack = null,
                                eglContext = null
                            )
                        }
                        return@collect
                    }
                    CallSignalingState.FAILED -> {
                        setErrorState(currentStrings().webrtcPeerConnectionFailed)
                        return@collect
                    }
                    CallSignalingState.ENDED -> {
                        audioFeedback?.playCallEndedTone(scope)
                        resetToIdle()
                        return@collect
                    }
                    CallSignalingState.CONNECTING -> {
                        ringTimeoutJob?.cancel()
                        audioFeedback?.stopRingingAndRingback()
                        if (_state.value.phase == CallPhase.RINGING_OUTGOING) {
                            _state.update { it.copy(phase = CallPhase.CONNECTING) }
                            refreshProximityLock()
                        }
                    }
                    else -> Unit
                }

                val session = peerSession ?: return@collect
                handleRemoteOfferIfReady(callId, isCaller, session, doc)
                handleRemoteAnswerIfReady(session, doc)
            }
        }

        candidatesJob = scope.launch {
            signaling.observeRemoteCandidates(callId).collect { candidate ->
                peerSession?.addRemoteIceCandidate(candidate)
            }
        }

        networkJob = scope.launch {
            var sawOffline = !isOnlineProvider()
            observeOnlineFlow().collect { online ->
                if (!online) {
                    sawOffline = true
                    if (_state.value.phase == CallPhase.CONNECTED) {
                        _state.update {
                            it.copy(
                                phase = CallPhase.RECONNECTING,
                                warningMessage = currentStrings().webrtcNetworkReconnecting
                            )
                        }
                    }
                } else if (sawOffline) {
                    sawOffline = false
                    if (_state.value.phase in setOf(CallPhase.CONNECTED, CallPhase.RECONNECTING, CallPhase.CONNECTING)) {
                        triggerIceRestart(callId)
                    }
                }
            }
        }
    }

    private suspend fun handleRemoteOfferIfReady(
        callId: String,
        isCaller: Boolean,
        session: PeerMediaSession,
        doc: CallSessionDocument
    ) {
        val offer = doc.offer ?: return
        val myUid = signaling.currentUid()
        if (!myUid.isNullOrBlank() && offer.from == myUid) return
        val offerKey = "${offer.from}:${offer.revision}:${offer.sdp.hashCode()}"
        if (offerKey == appliedRemoteOfferKey || offerKey == inFlightOfferKey) return

        val isPolite = CallStateMachine.isPolitePeer(isCaller)
        if (CallStateMachine.shouldIgnoreIncomingOffer(isPolite, makingOffer, session.isSignalingStable())) {
            return
        }

        inFlightOfferKey = offerKey
        try {
            if (!session.isSignalingStable() && isPolite) {
                session.rollbackLocalDescription()
            }
            session.setRemoteSdp(SessionDescription.Type.OFFER, offer.sdp)
            val answerSdp = session.createAnswer()
            val shouldAdvanceToConnecting = !isCaller && currentSignalingState == CallSignalingState.RINGING
            signaling.submitAnswer(
                callId = callId,
                sdp = answerSdp,
                revision = offer.revision,
                alsoMarkConnecting = shouldAdvanceToConnecting
            ).getOrThrow()
            appliedRemoteOfferKey = offerKey
            if (shouldAdvanceToConnecting) {
                currentSignalingState = CallSignalingState.CONNECTING
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            setErrorState(currentStrings().webrtcNetworkError)
        } finally {
            if (inFlightOfferKey == offerKey) {
                inFlightOfferKey = null
            }
        }
    }

    private suspend fun handleRemoteAnswerIfReady(session: PeerMediaSession, doc: CallSessionDocument) {
        val answer = doc.answer ?: return
        val myUid = signaling.currentUid()
        if (!myUid.isNullOrBlank() && answer.from == myUid) return
        val answerKey = "${answer.from}:${answer.revision}:${answer.sdp.hashCode()}"
        if (answerKey == appliedRemoteAnswerKey || answerKey == inFlightAnswerKey) return

        inFlightAnswerKey = answerKey
        try {
            session.setRemoteSdp(SessionDescription.Type.ANSWER, answer.sdp)
            appliedRemoteAnswerKey = answerKey
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            _state.update { it.copy(warningMessage = currentStrings().webrtcResyncingConnection) }
        } finally {
            if (inFlightAnswerKey == answerKey) {
                inFlightAnswerKey = null
            }
        }
    }

    internal fun dispatchIceStateForTest(iceState: PeerConnection.IceConnectionState) {
        val callId = _state.value.callId ?: return
        handleIceStateChanged(callId = callId, isCaller = isActiveCaller, iceState = iceState)
    }

    private fun handleIceStateChanged(
        callId: String,
        isCaller: Boolean,
        iceState: PeerConnection.IceConnectionState
    ) {
        when (iceState) {
            PeerConnection.IceConnectionState.CONNECTED,
            PeerConnection.IceConnectionState.COMPLETED -> {
                iceRestartInFlight = false
                ringTimeoutJob?.cancel()
                audioFeedback?.stopRingingAndRingback()
                _state.update { it.copy(phase = CallPhase.CONNECTED, warningMessage = null) }
                syncOngoingCallForegroundService()
                refreshProximityLock()
                startCallMetersIfNeeded()

                val fromState = currentSignalingState
                if (isCaller && fromState != null && CallStateMachine.canTransition(fromState, CallSignalingState.CONNECTED)) {
                    currentSignalingState = CallSignalingState.CONNECTED
                    scope.launch {
                        signaling.transitionState(callId, fromState, CallSignalingState.CONNECTED)
                    }
                }
            }
            PeerConnection.IceConnectionState.DISCONNECTED -> {
                if (_state.value.phase == CallPhase.CONNECTED) {
                    _state.update { it.copy(phase = CallPhase.RECONNECTING) }
                }
            }
            PeerConnection.IceConnectionState.FAILED -> {
                if (localIceRestartsUsed < MAX_ICE_RESTARTS && !iceRestartInFlight && _state.value.phase.isActiveSession) {
                    triggerIceRestart(callId)
                } else {
                    val prev = currentSignalingState
                    setErrorState(currentStrings().webrtcNetworkError)
                    terminateAndCleanup(
                        callId = callId,
                        targetState = CallSignalingState.FAILED,
                        fromStateOverride = prev,
                        keepError = true
                    )
                }
            }
            PeerConnection.IceConnectionState.CLOSED -> {
                if (_state.value.phase != CallPhase.ERROR && _state.value.phase != CallPhase.ENDED) {
                    resetToIdle()
                }
            }
            else -> Unit
        }
    }

    private fun triggerIceRestart(callId: String) {
        val session = peerSession ?: return
        if (makingOffer || iceRestartInFlight || localIceRestartsUsed >= MAX_ICE_RESTARTS) return
        if (!isActiveCaller) {
            localIceRestartsUsed += 1
            _state.update { it.copy(phase = CallPhase.RECONNECTING, warningMessage = currentStrings().webrtcNetworkReconnecting) }
            return
        }
        iceRestartInFlight = true
        localIceRestartsUsed += 1
        _state.update { it.copy(phase = CallPhase.RECONNECTING) }
        scope.launch {
            val prevRevision = localOfferRevision
            try {
                makingOffer = true
                localOfferRevision = prevRevision + 1
                val restartOffer = session.createOffer(iceRestart = true)
                signaling.submitOffer(callId, restartOffer, localOfferRevision).getOrThrow()
            } catch (e: CancellationException) {
                localOfferRevision = prevRevision
                throw e
            } catch (_: Exception) {
                localOfferRevision = prevRevision
                iceRestartInFlight = false
            } finally {
                makingOffer = false
            }
        }
    }

    private fun startCallMetersIfNeeded() {
        if (timerJob?.isActive == true) return
        timerJob = scope.launch {
            while (true) {
                delay(1_000L)
                _state.update { it.copy(durationSeconds = it.durationSeconds + 1L) }
            }
        }
        statsJob = scope.launch {
            while (true) {
                delay(3_000L)
                val metrics = runCatching { peerSession?.readConnectionMetrics() ?: ConnectionMetrics() }
                    .getOrDefault(ConnectionMetrics())
                _state.update {
                    it.copy(
                        rttMs = metrics.rttMs,
                        isUsingRelay = metrics.isUsingRelay,
                        selectedCandidateType = metrics.selectedCandidateLabel
                    )
                }
            }
        }
    }

    private fun terminateAndCleanup(
        callId: String,
        targetState: CallSignalingState,
        fromStateOverride: CallSignalingState? = currentSignalingState,
        keepError: Boolean
    ) {
        terminationJob = scope.launch {
            withContext(NonCancellable) {
                if (fromStateOverride != null && CallStateMachine.canTransition(fromStateOverride, targetState)) {
                    signaling.transitionState(callId, fromStateOverride, targetState)
                }
                if (keepError || targetState != CallSignalingState.ENDED) {
                    delay(cleanupGraceMs)
                }
                signaling.cleanupCallDocuments(callId)
            }
        }
    }

    private fun setErrorState(message: String) {
        audioFeedback?.playCallEndedTone(scope)
        resetSessionArtifacts()
        _state.update {
            it.copy(
                phase = CallPhase.ERROR,
                isMinimized = false,
                errorMessage = message,
                localVideoTrack = null,
                remoteVideoTrack = null,
                eglContext = null
            )
        }
    }

    private fun refreshProximityLock() {
        val s = _state.value
        val activeEarCall = s.kind == CallKind.AUDIO &&
            s.audioRoute == AudioRoute.EARPIECE &&
            !s.isSpeakerOn &&
            s.phase in ACTIVE_MINIMIZABLE_PHASES
        audioFeedback?.updateProximityScreenOff(activeEarCall)
    }

    private fun resetSessionArtifacts() {
        if (_state.value.phase == CallPhase.RINGING_INCOMING) {
            ImiNotificationHelper.cancelCallNotification(appContext, _state.value.callId)
        }
        incomingExpiryJob?.cancel()
        callDocJob?.cancel()
        candidatesJob?.cancel()
        networkJob?.cancel()
        timerJob?.cancel()
        statsJob?.cancel()
        ringTimeoutJob?.cancel()
        incomingExpiryJob = null
        callDocJob = null
        candidatesJob = null
        networkJob = null
        timerJob = null
        statsJob = null
        ringTimeoutJob = null
        pendingIncomingDoc = null
        currentSignalingState = null
        sawCallDocument = false
        makingOffer = false
        localOfferRevision = 0
        appliedRemoteOfferKey = null
        appliedRemoteAnswerKey = null
        inFlightOfferKey = null
        inFlightAnswerKey = null
        iceRestartInFlight = false
        localIceRestartsUsed = 0
        audioFocusController.abandonCallFocus()
        audioFeedback?.stopAll()
        if (enableAudioFeedback) {
            CallForegroundService.setEndCallHandler(null)
            CallForegroundService.stop(appContext)
        }
        peerSession?.dispose()
        peerSession = null
    }

    private fun syncOngoingCallForegroundService() {
        if (!enableAudioFeedback) return
        val s = _state.value
        if (s.phase in ACTIVE_MINIMIZABLE_PHASES) {
            val strings = currentStrings()
            val statusLabel = when (s.phase) {
                CallPhase.CONNECTED -> strings.callsStatusConnected
                CallPhase.RECONNECTING -> strings.webrtcNetworkReconnecting
                CallPhase.RINGING_OUTGOING -> strings.callsStatusRinging
                else -> strings.callsStatusConnecting
            }
            CallForegroundService.setEndCallHandler { endCurrentCall() }
            CallForegroundService.startOrUpdate(
                context = appContext,
                peerName = s.peerName,
                isVideo = s.kind == CallKind.VIDEO,
                statusText = statusLabel
            )
        }
    }

    private fun resetToIdle() {
        resetSessionArtifacts()
        _state.value = CallUiState()
    }

    private fun readCallSettingsSafe(): CallSettings =
        runCatching { CallPreferences.read(appContext) }.getOrDefault(CallSettings())

    private fun resolveInitialAudioRoute(kind: CallKind): AudioRoute {
        val settings = readCallSettingsSafe()
        return when (settings.defaultRoute) {
            AudioRoutePreference.BLUETOOTH -> AudioRoute.BLUETOOTH
            AudioRoutePreference.SPEAKER -> AudioRoute.SPEAKER
            AudioRoutePreference.EARPIECE ->
                if (kind == CallKind.VIDEO) AudioRoute.SPEAKER else AudioRoute.EARPIECE
        }
    }

    private fun currentStrings(): ImiStrings =
        ImiTranslations.get(LanguagePreferences.read(appContext))

    private fun sanitizeCallErrorMessage(error: Throwable?, fallback: String): String {
        val activeLang = LanguagePreferences.read(appContext)
        return ServerErrorMapper.toLocalizedMessage(
            error = error,
            language = activeLang,
            fallback = fallback
        )
    }

    companion object {
        const val DEFAULT_RING_TIMEOUT_MS = 45_000L
        const val DEFAULT_CLEANUP_GRACE_MS = 1_200L
        private const val MAX_ICE_RESTARTS = 3
        private val ACTIVE_MINIMIZABLE_PHASES = setOf(
            CallPhase.CREATING,
            CallPhase.RINGING_OUTGOING,
            CallPhase.CONNECTING,
            CallPhase.CONNECTED,
            CallPhase.RECONNECTING
        )
    }
}
