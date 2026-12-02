package com.walid.chat.webrtc

import android.content.Context
import com.walid.chat.core.ImiNotificationHelper
import com.walid.chat.core.NetworkMonitor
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
    @Volatile private var activeIceRevision = 0
    private val localIceLock = Any()
    private val pendingLocalIceCandidates = mutableListOf<IceCandidatePayload>()
    private var isLocalIceRevisionPublished = false
    private var appliedRemoteOfferKey: String? = null
    private var appliedRemoteAnswerKey: String? = null
    private var localIceRestartsUsed = 0
    private var iceRestartInFlight = false
    private var isActiveCaller = true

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
                signaling.observeIncomingCalls(currentUid).collectLatest { incoming ->
                    val currentPhase = _state.value.phase
                    if (incoming != null) {
                        if (incoming.callId in _locallyMissedCallIds.value) {
                            return@collectLatest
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
                            return@collectLatest
                        }
                        if (currentPhase == CallPhase.IDLE) {
                            pendingIncomingDoc = incoming
                            val peerName = signaling.fetchPeerDisplayName(incoming.callerUid)
                            _state.value = CallUiState(
                                callId = incoming.callId,
                                conversationId = incoming.conversationId,
                                peerUid = incoming.callerUid,
                                peerName = peerName,
                                kind = incoming.type,
                                isOutgoing = false,
                                phase = CallPhase.RINGING_INCOMING,
                                isCameraEnabled = incoming.type == CallKind.VIDEO,
                                isSpeakerOn = incoming.type == CallKind.VIDEO,
                                isMinimized = false,
                                isControlsVisible = true
                            )
                            currentSignalingState = CallSignalingState.RINGING
                            audioFeedback?.startIncomingRingtone()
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

    private fun startLocalIncomingExpiry(
        incoming: CallSessionDocument,
        serverNow: Long?,
        fallbackSnapshotNow: Long?
    ) {
        incomingExpiryJob?.cancel()
        val remainingMs = CallStateMachine.remainingIncomingRingWindowMs(
            doc = incoming,
            serverNowMillis = serverNow,
            fallbackSnapshotNowMillis = fallbackSnapshotNow,
            staleAfterMs = incomingStaleWindowMs
        )
        incomingExpiryJob = scope.launch {
            delay(remainingMs)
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
            setErrorState("المكالمة السابقة لم تنتهِ بعد؛ انتظر لحظة ثم أعد المحاولة.")
            return
        }
        resetSessionArtifacts()

        val safeName = peerName.ifBlank { "مستخدم IMI" }
        _state.value = CallUiState(
            conversationId = conversationId,
            peerUid = calleeUid,
            peerName = safeName,
            kind = kind,
            isOutgoing = true,
            phase = CallPhase.CREATING,
            isCameraEnabled = kind == CallKind.VIDEO,
            isSpeakerOn = kind == CallKind.VIDEO
        )

        if (!signaling.isServiceAvailable() || signaling.currentUid() == null) {
            setErrorState("تعذر الاتصال: خدمة المكالمات غير متاحة حالياً.")
            return
        }
        if (!isOnlineProvider()) {
            setErrorState("تعذر الاتصال بسبب الشبكة")
            return
        }
        if (!rateLimiter.tryAcquire(calleeUid)) {
            setErrorState("تجاوزت الحد المسموح: 3 مكالمات كحد أقصى في الدقيقة لنفس الشخص.")
            return
        }

        isActiveCaller = true
        audioFocusController.requestCallFocus()
        audioFeedback?.startOutgoingRingback(scope)
        refreshProximityLock()

        scope.launch {
            val callId = signaling.createCall(calleeUid = calleeUid, type = kind)
                .getOrElse { err ->
                    setErrorState(sanitizeCallErrorMessage(err.message, "تعذر الاتصال؛ حاول لاحقاً."))
                    return@launch
                }

            currentSignalingState = CallSignalingState.RINGING
            _state.update { it.copy(callId = callId, phase = CallPhase.RINGING_OUTGOING) }
            startOutgoingRingTimeout(callId)

            val iceResult = signaling.getIceServers()
            beginLocalIceRevision(1)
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
                beginLocalIceRevision(localOfferRevision)
                val offerSdp = session.createOffer(iceRestart = false)
                signaling.submitOffer(callId, offerSdp, localOfferRevision).getOrThrow()
                publishLocalIceRevision(callId, localOfferRevision)
                makingOffer = false
                attachSignalingListeners(callId = callId, isCaller = true)
            } catch (e: CancellationException) {
                makingOffer = false
                throw e
            } catch (err: Exception) {
                makingOffer = false
                val prev = currentSignalingState
                setErrorState(sanitizeCallErrorMessage(err.message, "تعذر الاتصال بسبب الشبكة"))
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
            setErrorState("تعذر الاتصال: خدمة المكالمات غير متاحة حالياً.")
            return
        }
        if (!isOnlineProvider()) {
            setErrorState("تعذر الاتصال بسبب الشبكة")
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
        refreshProximityLock()

        scope.launch {
            val transitionResult = signaling.transitionState(
                callId = callId,
                fromState = CallSignalingState.RINGING,
                toState = CallSignalingState.CONNECTING
            )
            if (transitionResult.isFailure) {
                setErrorState(sanitizeCallErrorMessage(transitionResult.exceptionOrNull()?.message, "تعذر قبول المكالمة."))
                return@launch
            }
            currentSignalingState = CallSignalingState.CONNECTING

            val iceResult = signaling.getIceServers()
            beginLocalIceRevision(incoming.offer?.revision?.takeIf { it > 0 } ?: 1)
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
        val nextSpeaker = !_state.value.isSpeakerOn
        peerSession?.setSpeakerphone(nextSpeaker)
        _state.update { it.copy(isSpeakerOn = nextSpeaker) }
        refreshProximityLock()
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
                        errorMessage = "غير متاح — لم يرد الطرف الآخر.",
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
            val custom = peerSessionFactory?.invoke(callId, isCaller, kind, iceServers)
            val created = custom ?: WebRtcPeerSession(
                context = appContext,
                iceServers = iceServers,
                isVideoCall = kind == CallKind.VIDEO,
                onLocalIceCandidate = { payload ->
                    enqueueLocalIceCandidate(callId, payload)
                },
                onIceConnectionChange = { iceState ->
                    handleIceStateChanged(callId = callId, isCaller = isCaller, iceState = iceState)
                },
                onRemoteVideoTrack = { track ->
                    _state.update { it.copy(remoteVideoTrack = track) }
                }
            )
            created.setSpeakerphone(_state.value.isSpeakerOn)
            created.also { peerSession = it }
        } catch (_: Throwable) {
            setErrorState("تعذر تهيئة الصوت أو الكاميرا للمكالمة.")
            null
        }
    }

    private fun beginLocalIceRevision(revision: Int) {
        synchronized(localIceLock) {
            activeIceRevision = revision
            isLocalIceRevisionPublished = false
            pendingLocalIceCandidates.clear()
        }
    }

    private fun publishLocalIceRevision(callId: String, revision: Int) {
        val ready = synchronized(localIceLock) {
            activeIceRevision = revision
            isLocalIceRevisionPublished = true
            pendingLocalIceCandidates.filter { it.revision == revision }.also {
                pendingLocalIceCandidates.clear()
            }
        }
        ready.forEach { candidate ->
            scope.launch { signaling.addIceCandidate(callId, candidate) }
        }
    }

    private fun enqueueLocalIceCandidate(callId: String, payload: IceCandidatePayload) {
        val candidateToSend = synchronized(localIceLock) {
            val candidate = payload.copy(revision = activeIceRevision)
            if (isLocalIceRevisionPublished && candidate.revision > 0 && candidate.revision == activeIceRevision) {
                candidate
            } else {
                if (candidate.revision > 0) pendingLocalIceCandidates.add(candidate)
                null
            }
        }
        candidateToSend?.let { candidate ->
            scope.launch { signaling.addIceCandidate(callId, candidate) }
        }
    }

    private fun attachSignalingListeners(callId: String, isCaller: Boolean) {
        callDocJob?.cancel()
        candidatesJob?.cancel()
        networkJob?.cancel()

        callDocJob = scope.launch {
            signaling.observeCallDocument(callId).collectLatest { doc ->
                if (doc == null) {
                    if (sawCallDocument &&
                        _state.value.phase.isActiveSession &&
                        _state.value.phase !in setOf(CallPhase.ENDED, CallPhase.ERROR)
                    ) {
                        audioFeedback?.playCallEndedTone(scope)
                        resetToIdle()
                    }
                    return@collectLatest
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
                                errorMessage = "رُفضت المكالمة",
                                localVideoTrack = null,
                                remoteVideoTrack = null,
                                eglContext = null
                            )
                        }
                        return@collectLatest
                    }
                    CallSignalingState.MISSED -> {
                        audioFeedback?.playCallEndedTone(scope)
                        resetSessionArtifacts()
                        _state.update {
                            it.copy(
                                phase = CallPhase.ENDED,
                                isMinimized = false,
                                errorMessage = "غير متاح — لم يرد الطرف الآخر.",
                                localVideoTrack = null,
                                remoteVideoTrack = null,
                                eglContext = null
                            )
                        }
                        return@collectLatest
                    }
                    CallSignalingState.FAILED -> {
                        setErrorState("تعذر الاتصال بالطرف الآخر.")
                        return@collectLatest
                    }
                    CallSignalingState.ENDED -> {
                        audioFeedback?.playCallEndedTone(scope)
                        resetToIdle()
                        return@collectLatest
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

                val session = peerSession ?: return@collectLatest
                handleRemoteOfferIfReady(callId, isCaller, session, doc)
                handleRemoteAnswerIfReady(session, doc)
            }
        }

        candidatesJob = scope.launch {
            signaling.observeRemoteCandidates(callId).collect { candidate ->
                if (isCurrentIceCandidateRevision(candidate.revision, activeIceRevision)) {
                    peerSession?.addRemoteIceCandidate(candidate)
                }
            }
        }

        networkJob = scope.launch {
            var sawOffline = !isOnlineProvider()
            observeOnlineFlow().collectLatest { online ->
                if (!online) {
                    sawOffline = true
                    if (_state.value.phase == CallPhase.CONNECTED) {
                        _state.update {
                            it.copy(
                                phase = CallPhase.RECONNECTING,
                                warningMessage = "انقطع الاتصال بالشبكة؛ جارٍ إعادة المحاولة..."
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
        if (offer.revision <= 0 || offer.revision < activeIceRevision) return
        if (offer.revision != activeIceRevision) beginLocalIceRevision(offer.revision)
        val myUid = signaling.currentUid()
        if (!myUid.isNullOrBlank() && offer.from == myUid) return
        val offerKey = "${offer.from}:${offer.revision}:${offer.sdp.hashCode()}"
        if (offerKey == appliedRemoteOfferKey) return

        val isPolite = CallStateMachine.isPolitePeer(isCaller)
        if (CallStateMachine.shouldIgnoreIncomingOffer(isPolite, makingOffer, session.isSignalingStable())) {
            return
        }

        runCatching {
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
            if (shouldAdvanceToConnecting) {
                currentSignalingState = CallSignalingState.CONNECTING
            }
            appliedRemoteOfferKey = offerKey
            publishLocalIceRevision(callId, offer.revision)
        }.onFailure {
            setErrorState("تعذر الاتصال بسبب الشبكة")
        }
    }

    private suspend fun handleRemoteAnswerIfReady(session: PeerMediaSession, doc: CallSessionDocument) {
        val answer = doc.answer ?: return
        if (answer.revision <= 0 || answer.revision != activeIceRevision) return
        val myUid = signaling.currentUid()
        if (!myUid.isNullOrBlank() && answer.from == myUid) return
        val answerKey = "${answer.from}:${answer.revision}:${answer.sdp.hashCode()}"
        if (answerKey == appliedRemoteAnswerKey) return

        appliedRemoteAnswerKey = answerKey
        runCatching {
            session.setRemoteSdp(SessionDescription.Type.ANSWER, answer.sdp)
        }.onFailure {
            _state.update { it.copy(warningMessage = "جارٍ إعادة مزامنة الاتصال...") }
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
                    setErrorState("تعذر الاتصال بسبب الشبكة")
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
        iceRestartInFlight = true
        localIceRestartsUsed += 1
        _state.update { it.copy(phase = CallPhase.RECONNECTING) }
        scope.launch {
            try {
                makingOffer = true
                localOfferRevision += 1
                beginLocalIceRevision(localOfferRevision)
                val restartOffer = session.createOffer(iceRestart = true)
                signaling.submitOffer(callId, restartOffer, localOfferRevision).getOrThrow()
                publishLocalIceRevision(callId, localOfferRevision)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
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
            !s.isSpeakerOn &&
            s.phase in ACTIVE_MINIMIZABLE_PHASES
        audioFeedback?.updateProximityScreenOff(activeEarCall)
    }

    private fun resetSessionArtifacts() {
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
        activeIceRevision = 0
        synchronized(localIceLock) {
            isLocalIceRevisionPublished = false
            pendingLocalIceCandidates.clear()
        }
        appliedRemoteOfferKey = null
        appliedRemoteAnswerKey = null
        iceRestartInFlight = false
        localIceRestartsUsed = 0
        audioFocusController.abandonCallFocus()
        audioFeedback?.stopAll()
        peerSession?.dispose()
        peerSession = null
    }

    private fun resetToIdle() {
        resetSessionArtifacts()
        _state.value = CallUiState()
    }

    private fun sanitizeCallErrorMessage(raw: String?, fallback: String): String {
        val text = raw?.trim().orEmpty()
        return if (text.isNotEmpty() && Regex("[\\u0600-\\u06FF]").containsMatchIn(text)) {
            text
        } else {
            fallback
        }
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
