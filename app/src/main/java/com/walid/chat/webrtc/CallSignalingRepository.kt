package com.walid.chat.webrtc

import android.content.Context
import com.google.gson.JsonObject
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import java.util.concurrent.ConcurrentHashMap
import com.walid.chat.core.FirestoreProvider
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.OperationType
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.data.repository.DirectConversationId
import com.walid.chat.data.repository.ImiApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Spark-free direct Firestore WebRTC signaling repository (zero Cloud Functions).
 *
 * Schema:
 * - `calls/{callId}`: callerUid, calleeUid, type (audio|video),
 *   status (ringing|accepted|ended|declined|missed|failed), kind (audio|video), offer, answer, createdAt
 * - `calls/{callId}/candidates/{candidateId}`: from, candidate, sdpMid, sdpMLineIndex
 */
class CallSignalingRepository(
    private val auth: FirebaseAuth?,
    private val firestore: FirebaseFirestore?,
    private val apiClient: ImiApiClient? = null,
    private val isOnlineProvider: () -> Boolean = { true },
    private val serverClock: ServerClock = ServerClock {
        apiClient?.fetchServerTimeMillis()?.getOrNull()
    }
) : CallSignalingBackend {
    private val participantsByCallId = ConcurrentHashMap<String, Pair<String, String>>()

    override fun currentUid(): String? = auth?.currentUser?.takeIf { !it.isAnonymous }?.uid

    override fun isServiceAvailable(): Boolean = auth != null && firestore != null

    override fun serverNowMillis(): Long? = serverClock.currentServerTimeMillis()

    override fun fallbackSnapshotNowMillis(): Long? = serverClock.currentFallbackSnapshotTimeMillis()

    private fun requireDb(): FirebaseFirestore =
        firestore ?: throw IllegalStateException("تعذر الاتصال: خدمة المكالمات غير متاحة حالياً.")

    private fun requireUid(): String =
        currentUid() ?: throw IllegalStateException("يجب تسجيل الدخول بحساب فعلي لإجراء المكالمات.")

    override suspend fun getIceServers(): IceFetchResult {
        val fallback = IceFetchResult(
            iceServers = WebRtcSecurityValidator.DEFAULT_PUBLIC_STUN,
            turnAvailable = false,
            warningMessage = "خادم TURN غير مضبوط؛ قد لا تعمل المكالمة عبر بعض الشبكات."
        )
        return try {
            val data = unwrapCallApiData(postCallApi("/api/v1/calls/turn-credentials", JsonObject()))
            val rawServers = data.getAsJsonArray("iceServers") ?: return fallback
            val parsed = rawServers.mapNotNull { item ->
                if (!item.isJsonObject) return@mapNotNull null
                val server = item.asJsonObject
                val rawUrls = server.get("urls")
                val urls = when {
                    rawUrls == null || rawUrls.isJsonNull -> emptyList()
                    rawUrls.isJsonArray -> rawUrls.asJsonArray.mapNotNull { value ->
                        value.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                    }
                    rawUrls.isJsonPrimitive && rawUrls.asJsonPrimitive.isString -> listOf(rawUrls.asString)
                    else -> emptyList()
                }.filter { WebRtcSecurityValidator.isAllowedIceUrl(it) }
                if (urls.isEmpty()) return@mapNotNull null
                IceServerConfig(
                    urls = urls,
                    username = server.get("username")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString,
                    credential = server.get("credential")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                )
            }
            val turnAvailable = data.get("turnAvailable")?.takeIf { it.isJsonPrimitive }?.asBoolean == true &&
                parsed.any { config -> config.urls.any { it.startsWith("turn:", true) || it.startsWith("turns:", true) } &&
                    !config.username.isNullOrBlank() && !config.credential.isNullOrBlank() }
            if (parsed.isEmpty()) fallback else IceFetchResult(
                iceServers = parsed,
                turnAvailable = turnAvailable,
                warningMessage = if (turnAvailable) null else "خادم TURN غير متاح؛ قد لا تعمل المكالمة عبر بعض الشبكات."
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            fallback
        }
    }

    override suspend fun createCall(calleeUid: String, type: CallKind): Result<String> = runCatching {
        requireDb()
        val uid = requireUid()
        if (!isOnlineProvider()) {
            throw IllegalStateException("تعذر الاتصال: لا يوجد اتصال بالإنترنت.")
        }
        require(calleeUid.isNotBlank() && calleeUid != uid) { "معرّف الطرف الآخر غير صالح." }
        val conversationId = DirectConversationId.forUsers(uid, calleeUid)
        val payload = JsonObject().apply {
            addProperty("conversationId", conversationId)
            addProperty("calleeUid", calleeUid)
            addProperty("kind", type.wireValue)
        }
        val response = unwrapCallApiData(postCallApi("/api/v1/calls/start", payload))
        response.get("callId")?.takeIf { it.isJsonPrimitive }?.asString
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("لم يُرجع الخادم معرّف المكالمة.")
    }

    override suspend fun transitionState(
        callId: String,
        fromState: CallSignalingState?,
        toState: CallSignalingState
    ): Result<CallSignalingState> = runCatching {
        requireDb()
        requireUid()
        require(callId.isNotBlank()) { "معرّف المكالمة غير صالح." }
        if (fromState == toState) return@runCatching toState
        CallStateMachine.transition(fromState, toState)
        require(fromState != null) { "حالة المكالمة السابقة غير معروفة." }
        val payload = JsonObject().apply {
            addProperty("callId", callId)
            addProperty("fromState", fromState.wireValue)
            addProperty("toState", toState.wireValue)
        }
        postCallApi("/api/v1/calls/transition", payload)
        toState
    }

    override suspend fun submitOffer(callId: String, sdp: String, revision: Int): Result<Unit> = runCatching {
        requireUid()
        require(callId.isNotBlank()) { "معرّف المكالمة غير صالح." }
        require(revision > 0) { "نسخة عرض الاتصال غير صالحة." }
        require(WebRtcSecurityValidator.isValidSdp(sdp)) { "SDP غير صالح." }
        val payload = JsonObject().apply {
            addProperty("callId", callId)
            addProperty("sdp", sdp)
            addProperty("revision", revision)
        }
        unwrapCallApiData(postCallApi("/api/v1/calls/offer", payload))
        Unit
    }

    override suspend fun submitAnswer(
        callId: String,
        sdp: String,
        revision: Int,
        alsoMarkConnecting: Boolean
    ): Result<Unit> = runCatching {
        val db = requireDb()
        requireUid()
        require(callId.isNotBlank()) { "معرّف المكالمة غير صالح." }
        require(revision > 0) { "نسخة إجابة الاتصال غير صالحة." }
        require(WebRtcSecurityValidator.isValidSdp(sdp)) { "SDP غير صالح." }
        val updates = mapOf<String, Any>(
            "answer" to mapOf(
                "type" to "answer",
                "sdp" to sdp
            ),
            "answerRevision" to revision
        )
        withTimeout(WRITE_TIMEOUT_MS) {
            db.collection("calls")
                .document(callId)
                .update(updates)
                .await()
        }
        Unit
    }.onFailure { err ->
        handleFirestoreError(err, OperationType.UPDATE, "calls/$callId")
    }

    override suspend fun addIceCandidate(
        callId: String,
        payload: IceCandidatePayload
    ): Result<Unit> = runCatching {
        val db = requireDb()
        val uid = requireUid()
        require(callId.isNotBlank()) { "معرّف المكالمة غير صالح." }
        require(payload.revision > 0) { "نسخة مرشح ICE غير صالحة." }
        require(
            WebRtcSecurityValidator.isValidIceCandidate(
                candidate = payload.candidate,
                sdpMid = payload.sdpMid,
                sdpMLineIndex = payload.sdpMLineIndex
            )
        ) { "مرشح ICE غير صالح." }

        val participants = resolveCallParticipants(db, callId)
        val subcollection = if (participants?.first == uid) "callerCandidates" else "calleeCandidates"
        withTimeout(WRITE_TIMEOUT_MS) {
            db.collection("calls")
                .document(callId)
                .collection(subcollection)
                .add(
                    mapOf(
                        "candidate" to payload.candidate,
                        "sdpMid" to payload.sdpMid.take(WebRtcSecurityValidator.MAX_SDP_MID_LENGTH),
                        "sdpMLineIndex" to payload.sdpMLineIndex,
                        "revision" to payload.revision
                    )
                )
                .await()
        }
        Unit
    }.onFailure { err ->
        handleFirestoreError(err, OperationType.CREATE, "calls/$callId/candidates")
    }

    override fun observeCallDocument(callId: String): Flow<CallSessionDocument?> {
        val db = firestore ?: return flowOf(null)
        val uid = currentUid() ?: return flowOf(null)
        if (callId.isBlank()) return flowOf(null)
        return callbackFlow {
            val reg: ListenerRegistration = db.collection("calls")
                .document(callId)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.GET, "calls/$callId")
                        return@addSnapshotListener
                    }
                    if (snap == null || !snap.exists()) {
                        trySend(null)
                    } else {
                        val parsed = parseCallDocument(snap)
                        if (CallStateMachine.isTwoPartyCall(parsed, uid)) {
                            trySend(parsed)
                        }
                    }
                }
            awaitClose { reg.remove() }
        }
    }

    override fun observeRemoteCandidates(callId: String): Flow<IceCandidatePayload> {
        val db = firestore ?: return flowOf()
        val myUid = currentUid() ?: return flowOf()
        if (callId.isBlank()) return flowOf()
        return callbackFlow {
            var reg: ListenerRegistration? = null
            launch {
                val participants = resolveCallParticipants(db, callId)
                val isCaller = participants?.first == myUid
                val remoteSubcollection = if (isCaller) "calleeCandidates" else "callerCandidates"
                val peerUid = if (isCaller) participants?.second.orEmpty() else participants?.first.orEmpty()
                reg = db.collection("calls")
                    .document(callId)
                    .collection(remoteSubcollection)
                    .addSnapshotListener { snap, err ->
                        if (err != null || snap == null) return@addSnapshotListener
                        for (change in snap.documentChanges) {
                            if (change.type == DocumentChange.Type.ADDED) {
                                val doc = change.document
                                val from = doc.getString("from").orEmpty().ifBlank { peerUid }
                                if (from == myUid) continue
                                val revision = (doc.get("revision") as? Number)?.toInt() ?: 0
                                if (revision <= 0) continue
                                val candidate = doc.getString("candidate").orEmpty()
                                val sdpMid = doc.getString("sdpMid").orEmpty()
                                val sdpMLineIndex = (doc.get("sdpMLineIndex") as? Number)?.toInt() ?: -1
                                if (WebRtcSecurityValidator.isValidIceCandidate(candidate, sdpMid, sdpMLineIndex)) {
                                    trySend(
                                        IceCandidatePayload(
                                            from = from,
                                            candidate = candidate,
                                            sdpMid = sdpMid,
                                            sdpMLineIndex = sdpMLineIndex,
                                            revision = revision
                                        )
                                    )
                                }
                            }
                        }
                    }
            }
            awaitClose { reg?.remove() }
        }
    }

    override fun observeIncomingCalls(currentUid: String): Flow<CallSessionDocument?> {
        val db = firestore ?: return flowOf(null)
        if (currentUid.isBlank()) return flowOf(null)
        return callbackFlow {
            var latestDocs: List<CallSessionDocument> = emptyList()
            fun emitFreshCandidate(serverNow: Long?) {
                val activeIncoming = selectFreshIncomingCall(
                    docs = latestDocs,
                    currentUid = currentUid,
                    serverNowMillis = serverNow,
                    fallbackSnapshotNowMillis = serverClock.currentFallbackSnapshotTimeMillis()
                )
                trySend(activeIncoming)
            }

            launch {
                val syncedNow = serverClock.ensureSynced()
                if (syncedNow != null && latestDocs.isNotEmpty()) {
                    emitFreshCandidate(syncedNow)
                }
            }

            val reg = db.collection("calls")
                .whereEqualTo("calleeUid", currentUid)
                .whereEqualTo("status", CallSignalingState.RINGING.wireValue)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(INCOMING_QUERY_LIMIT)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "calls")
                        return@addSnapshotListener
                    }
                    latestDocs = snap?.documents?.mapNotNull { parseCallDocument(it) }.orEmpty()
                    if (snap != null && !snap.metadata.isFromCache) {
                        val newestTimestamp = latestDocs.maxOfOrNull { it.createdAtMillis } ?: 0L
                        if (newestTimestamp > 0L) {
                            serverClock.recordFirestoreSnapshotTime(newestTimestamp)
                        }
                    }
                    val serverNow = serverClock.currentServerTimeMillis()
                    if (serverNow == null && latestDocs.any { it.createdAtMillis > 0L }) {
                        launch {
                            val synced = serverClock.ensureSynced()
                            emitFreshCandidate(synced)
                        }
                    } else {
                        emitFreshCandidate(serverNow)
                    }
                }
            awaitClose { reg.remove() }
        }
    }

    internal fun selectFreshIncomingCall(
        docs: List<CallSessionDocument>,
        currentUid: String,
        serverNowMillis: Long?,
        fallbackSnapshotNowMillis: Long? = serverClock.currentFallbackSnapshotTimeMillis()
    ): CallSessionDocument? = docs.firstOrNull { doc ->
        CallStateMachine.isTwoPartyCall(doc, currentUid) &&
            !CallStateMachine.isIncomingCallStale(
                doc = doc,
                serverNowMillis = serverNowMillis,
                fallbackSnapshotNowMillis = fallbackSnapshotNowMillis,
                staleAfterMs = STALE_RING_WINDOW_MS
            )
    }

    override suspend fun fetchPeerDisplayName(uid: String): String {
        val db = firestore ?: return "مستخدم IMI"
        if (uid.isBlank()) return "مستخدم IMI"
        return runCatching {
            withTimeoutOrNull(3_000L) {
                val snap = db.collection("publicProfiles").document(uid).get().await()
                snap.getString("displayName")?.takeIf { it.isNotBlank() }
            } ?: "مستخدم IMI"
        }.getOrDefault("مستخدم IMI")
    }

    override suspend fun cleanupCallDocuments(callId: String): Result<Unit> = Result.success(Unit)

    suspend fun declineCallFromNotification(callId: String): Result<Unit> =
        transitionState(callId, CallSignalingState.RINGING, CallSignalingState.DECLINED).map { Unit }

    private suspend fun postCallApi(path: String, payload: JsonObject): JsonObject {
        val user = auth?.currentUser?.takeIf { !it.isAnonymous }
            ?: throw IllegalStateException("يجب تسجيل الدخول بحساب فعلي لإجراء المكالمات.")
        val client = apiClient
            ?: throw IllegalStateException("خادم IMI غير مضبوط؛ أعد البناء مع IMI_API_BASE_URL.")
        return client.postWithTokenRefresh(path, payload.toString()) { forceRefresh ->
            auth?.currentUser?.takeIf { it.uid == user.uid }?.getIdToken(forceRefresh)?.await()?.token
        }
    }

    private suspend fun resolveCallParticipants(db: FirebaseFirestore, callId: String): Pair<String, String>? {
        participantsByCallId[callId]?.let { return it }
        return runCatching {
            withTimeoutOrNull(3_000L) {
                val doc = db.collection("calls").document(callId).get().await()
                val caller = doc.getString("callerUid").orEmpty()
                val callee = doc.getString("calleeUid").orEmpty()
                if (caller.isNotBlank() && callee.isNotBlank()) {
                    (caller to callee).also { participantsByCallId[callId] = it }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun parseCallDocument(doc: DocumentSnapshot): CallSessionDocument {
        val callerUid = doc.getString("callerUid").orEmpty()
        val calleeUid = doc.getString("calleeUid").orEmpty()
        if (callerUid.isNotBlank() && calleeUid.isNotBlank()) {
            participantsByCallId[doc.id] = callerUid to calleeUid
        }
        val typeWire = doc.getString("type") ?: doc.getString("kind") ?: doc.getString("mode")
        val stateWire = doc.getString("state") ?: doc.getString("status")
        val offerMap = doc.get("offer") as? Map<*, *>
        val answerMap = doc.get("answer") as? Map<*, *>
        val fallbackOfferRev = (doc.get("offerRevision") as? Number)?.toInt() ?: 0
        val fallbackAnswerRev = (doc.get("answerRevision") as? Number)?.toInt() ?: 0

        val offer = (offerMap?.get("sdp") as? String)?.takeIf { it.isNotBlank() }?.let { sdp ->
            SdpPayload(
                type = (offerMap["type"] as? String) ?: "offer",
                sdp = sdp,
                from = (offerMap["from"] as? String).orEmpty().ifBlank { callerUid },
                revision = (offerMap["revision"] as? Number)?.toInt() ?: fallbackOfferRev
            )
        }
        val answer = (answerMap?.get("sdp") as? String)?.takeIf { it.isNotBlank() }?.let { sdp ->
            SdpPayload(
                type = (answerMap["type"] as? String) ?: "answer",
                sdp = sdp,
                from = (answerMap["from"] as? String).orEmpty().ifBlank { calleeUid },
                revision = (answerMap["revision"] as? Number)?.toInt() ?: fallbackAnswerRev
            )
        }
        val convId = doc.getString("conversationId")
            ?.takeIf { it.isNotBlank() }
            ?: if (callerUid.isNotBlank() && calleeUid.isNotBlank()) {
                DirectConversationId.forUsers(callerUid, calleeUid)
            } else {
                ""
            }

        return CallSessionDocument(
            callId = doc.id,
            callerUid = callerUid,
            calleeUid = calleeUid,
            type = CallKind.fromWire(typeWire),
            state = CallSignalingState.fromWire(stateWire),
            offer = offer,
            answer = answer,
            createdAtMillis = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            conversationId = convId
        )
    }

    companion object {
        private const val WRITE_TIMEOUT_MS = 10_000L
        private const val STALE_RING_WINDOW_MS = 60_000L
        internal const val INCOMING_QUERY_LIMIT = 1L

        fun create(context: Context): CallSignalingRepository {
            val appContext = context.applicationContext
            val firebaseApp = runCatching {
                FirebaseApp.getApps(appContext).firstOrNull() ?: FirebaseApp.initializeApp(appContext)
            }.getOrNull()
            if (firebaseApp == null) {
                return CallSignalingRepository(
                    auth = null,
                    firestore = null,
                    apiClient = ImiApiClient(),
                    isOnlineProvider = { runCatching { NetworkMonitor.isOnline(appContext) }.getOrDefault(false) }
                )
            }
            val auth = runCatching { FirebaseAuth.getInstance(firebaseApp) }.getOrNull()
            val firestore = runCatching { FirestoreProvider.get(appContext) }.getOrNull()
            return CallSignalingRepository(
                auth = auth,
                firestore = firestore,
                apiClient = ImiApiClient(),
                isOnlineProvider = { runCatching { NetworkMonitor.isOnline(appContext) }.getOrDefault(true) }
            )
        }
    }
}


/**
 * IMI API success responses consistently wrap route payloads in `{ ok: true, data: ... }`.
 * Keep Android call signaling aligned with that server contract.
 */
internal fun unwrapCallApiData(response: JsonObject): JsonObject =
    response.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
        ?: throw IllegalStateException("استجابة خادم IMI لا تحتوي على بيانات المكالمة المطلوبة.")
