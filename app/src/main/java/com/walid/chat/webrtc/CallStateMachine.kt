package com.walid.chat.webrtc

import android.os.SystemClock
import kotlinx.coroutines.flow.Flow

/**
 * Pure call state machine and Perfect Negotiation rules for 1-to-1 calls.
 */
object CallStateMachine {
    const val STALE_RING_WINDOW_MS = 60_000L
    const val FALLBACK_SNAPSHOT_MARGIN_MS = 15_000L

    private val validTransitions: Map<CallSignalingState, Set<CallSignalingState>> = mapOf(
        CallSignalingState.RINGING to setOf(
            CallSignalingState.CONNECTING,
            CallSignalingState.CONNECTED,
            CallSignalingState.DECLINED,
            CallSignalingState.MISSED,
            CallSignalingState.ENDED,
            CallSignalingState.FAILED
        ),
        CallSignalingState.CONNECTING to setOf(
            CallSignalingState.CONNECTED,
            CallSignalingState.ENDED,
            CallSignalingState.FAILED
        ),
        CallSignalingState.CONNECTED to setOf(
            CallSignalingState.CONNECTING,
            CallSignalingState.ENDED,
            CallSignalingState.FAILED
        ),
        CallSignalingState.ENDED to emptySet(),
        CallSignalingState.DECLINED to emptySet(),
        CallSignalingState.MISSED to emptySet(),
        CallSignalingState.FAILED to emptySet()
    )

    fun canTransition(from: CallSignalingState?, to: CallSignalingState): Boolean {
        if (from == null) return to == CallSignalingState.RINGING
        if (from == to) return false
        return validTransitions[from]?.contains(to) == true
    }

    fun transition(from: CallSignalingState?, to: CallSignalingState): CallSignalingState {
        if (!canTransition(from, to)) {
            throw IllegalStateException(
                "انتقال حالة المكالمة غير صالح: من ${from?.wireValue ?: "none"} إلى ${to.wireValue}"
            )
        }
        return to
    }

    fun isTwoPartyCall(doc: CallSessionDocument, viewerUid: String?): Boolean {
        if (viewerUid.isNullOrBlank()) return false
        if (doc.callerUid.isBlank() || doc.calleeUid.isBlank()) return false
        if (doc.callerUid == doc.calleeUid) return false
        return viewerUid == doc.callerUid || viewerUid == doc.calleeUid
    }

    /**
     * Checks whether an incoming `ringing` call document is older than [staleAfterMs]
     * according to authoritative server time (`serverNowMillis - createdAtMillis`), or if
     * unavailable, compared against the latest Firestore snapshot anchor plus [fallbackMarginMs].
     * Does NOT read the device wall clock.
     */
    fun isIncomingCallStale(
        doc: CallSessionDocument,
        serverNowMillis: Long?,
        fallbackSnapshotNowMillis: Long? = null,
        staleAfterMs: Long = STALE_RING_WINDOW_MS,
        fallbackMarginMs: Long = FALLBACK_SNAPSHOT_MARGIN_MS
    ): Boolean {
        if (doc.state != CallSignalingState.RINGING) return false
        if (doc.createdAtMillis <= 0L) return false
        if (serverNowMillis != null) {
            return (serverNowMillis - doc.createdAtMillis) > staleAfterMs
        }
        if (fallbackSnapshotNowMillis != null) {
            return (fallbackSnapshotNowMillis - doc.createdAtMillis) > (staleAfterMs + fallbackMarginMs)
        }
        return false
    }

    /**
     * Computes remaining local ring validity window in milliseconds based on server time
     * (or snapshot fallback time with margin).
     */
    fun remainingIncomingRingWindowMs(
        doc: CallSessionDocument,
        serverNowMillis: Long?,
        fallbackSnapshotNowMillis: Long? = null,
        staleAfterMs: Long = STALE_RING_WINDOW_MS,
        fallbackMarginMs: Long = FALLBACK_SNAPSHOT_MARGIN_MS
    ): Long {
        if (doc.createdAtMillis <= 0L) return staleAfterMs
        val refNow = serverNowMillis ?: fallbackSnapshotNowMillis ?: return staleAfterMs
        val window = if (serverNowMillis != null) staleAfterMs else staleAfterMs + fallbackMarginMs
        val ageMs = (refNow - doc.createdAtMillis).coerceAtLeast(0L)
        return (window - ageMs).coerceAtLeast(0L)
    }

    /**
     * Deterministic Perfect Negotiation role: callee is polite (rolls back on glare),
     * caller is impolite (ignores colliding incoming offers while making one).
     */
    fun isPolitePeer(isCaller: Boolean): Boolean = !isCaller

    fun shouldIgnoreIncomingOffer(
        isPolite: Boolean,
        makingOffer: Boolean,
        isSignalingStable: Boolean
    ): Boolean {
        val offerCollision = makingOffer || !isSignalingStable
        return !isPolite && offerCollision
    }
}

/**
 * Enforces the client anti-spam rule: at most [maxCallsPerWindow] outgoing calls
 * per [windowMs] (1 minute) to the same `calleeUid`, measured via monotonic uptime.
 */
class OutgoingCallRateLimiter(
    private val maxCallsPerWindow: Int = MAX_CALLS_PER_MINUTE,
    private val windowMs: Long = WINDOW_MS,
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val lock = Any()
    private val timestampsByCallee = mutableMapOf<String, ArrayDeque<Long>>()

    fun tryAcquire(calleeUid: String): Boolean {
        if (calleeUid.isBlank()) return false
        synchronized(lock) {
            val now = elapsedRealtimeProvider()
            val queue = timestampsByCallee.getOrPut(calleeUid) { ArrayDeque() }
            while (queue.isNotEmpty() && now - queue.first() >= windowMs) {
                queue.removeFirst()
            }
            if (queue.size >= maxCallsPerWindow) {
                return false
            }
            queue.addLast(now)
            return true
        }
    }

    companion object {
        const val MAX_CALLS_PER_MINUTE = 3
        const val WINDOW_MS = 60_000L
    }
}

interface CallSignalingBackend {
    fun currentUid(): String?
    fun isServiceAvailable(): Boolean
    fun serverNowMillis(): Long? = null
    fun fallbackSnapshotNowMillis(): Long? = null
    suspend fun getIceServers(): IceFetchResult
    suspend fun createCall(calleeUid: String, type: CallKind): Result<String>
    suspend fun transitionState(
        callId: String,
        fromState: CallSignalingState?,
        toState: CallSignalingState
    ): Result<CallSignalingState>

    suspend fun fetchCallDocument(callId: String): CallSessionDocument? = null
    suspend fun submitOffer(callId: String, sdp: String, revision: Int): Result<Unit>
    suspend fun submitAnswer(
        callId: String,
        sdp: String,
        revision: Int,
        alsoMarkConnecting: Boolean = false
    ): Result<Unit>

    suspend fun addIceCandidate(callId: String, payload: IceCandidatePayload): Result<Unit>
    fun observeCallDocument(callId: String): Flow<CallSessionDocument?>
    fun observeRemoteCandidates(callId: String): Flow<IceCandidatePayload>
    fun observeIncomingCalls(currentUid: String): Flow<CallSessionDocument?>
    suspend fun fetchPeerDisplayName(uid: String): String
    suspend fun cleanupCallDocuments(callId: String): Result<Unit>
}
