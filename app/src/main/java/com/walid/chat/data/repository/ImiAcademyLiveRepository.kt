package com.walid.chat.data.repository

import android.content.Context
import android.net.Uri
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.walid.chat.academy.live.AcademyLiveLimits
import com.walid.chat.academy.live.AcademyLiveWebRtcManager
import com.walid.chat.academy.live.AcademyReplayUploadParams
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.OperationType
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.data.model.ImiLiveSessionRecord
import com.walid.chat.data.model.ImiReplayVideoRecord
import com.walid.chat.data.model.ImiTeacherPageRecord
import com.walid.chat.webrtc.WebRtcSecurityValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.webrtc.PeerConnection
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Base64
import java.util.UUID

interface ImiAcademyLiveRepository {
    fun firestoreDbOrNull(): FirebaseFirestore? = null
    fun isSparkDirectMode(): Boolean = false
    fun observeActiveLives(): Flow<Result<List<ImiLiveSessionRecord>>>
    fun observeOwnPendingConsentSessions(ownerUid: String): Flow<Result<List<ImiLiveSessionRecord>>>
    fun observePublishedReplays(): Flow<Result<List<ImiReplayVideoRecord>>>
    fun observeTeacherPages(): Flow<Result<List<ImiTeacherPageRecord>>>
    suspend fun getTeacherPage(teacherUid: String): Result<ImiTeacherPageRecord?>
    suspend fun isCurrentUserVerifiedTeacher(): Boolean
    suspend fun upsertTeacherPage(
        teacherName: String,
        subjectId: String,
        photoUrl: String?
    ): Result<ImiTeacherPageRecord>

    suspend fun prepareLiveStart(
        title: String,
        levelId: String,
        trackId: String,
        lessonId: String?,
        streamUrl: String?,
        subjectId: String? = null
    ): Result<PrepareLiveResult>

    suspend fun markLiveConnected(sessionId: String, streamUrl: String?): Result<Unit>
    suspend fun markLiveConnectionFailed(sessionId: String): Result<Unit>
    suspend fun endLiveSession(sessionId: String, disconnected: Boolean): Result<EndLiveResult>
    suspend fun prepareReplayUpload(sessionId: String): Result<AcademyReplayUploadParams>
    suspend fun confirmReplayUpload(sessionId: String, videoUrl: String, durationSec: Int): Result<Unit>
    suspend fun publishRecordedReplay(
        session: ImiLiveSessionRecord,
        file: File,
        durationSec: Int,
        onProgress: (Int) -> Unit = {}
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Replay publishing is unavailable offline."))
    suspend fun resolveReplayPlayableUri(context: Context, mediaUrl: String): Result<String> =
        Result.success(mediaUrl)
    suspend fun recordLiveView(sessionId: String): Result<Unit> = Result.success(Unit)
    suspend fun recordReplayView(replayId: String): Result<Unit> = Result.success(Unit)
    suspend fun decideReplayConsent(sessionId: String, action: String): Result<Unit>
    suspend fun deleteOwnReplay(replayId: String): Result<Unit>
    suspend fun fetchIceConfig(): AcademyIceConfig = AcademyIceConfig(
        servers = listOf(
            PeerConnection.IceServer.builder(AcademyLiveLimits.DEFAULT_STUN_SERVERS).createIceServer()
        ),
        turnAvailable = false
    )
    suspend fun fetchIceServers(): List<PeerConnection.IceServer> = fetchIceConfig().servers
}

data class AcademyIceConfig(
    val servers: List<PeerConnection.IceServer>,
    val turnAvailable: Boolean
)

data class PrepareLiveResult(
    val sessionId: String,
    val broadcastMode: String,
    val recordingAvailable: Boolean,
    val notice: String
)

data class EndLiveResult(
    val workflowState: String,
    val recordingReady: Boolean
)

object OfflineImiAcademyLiveRepository : ImiAcademyLiveRepository {
    override fun observeActiveLives(): Flow<Result<List<ImiLiveSessionRecord>>> =
        flowOf(Result.success(emptyList()))

    override fun observeOwnPendingConsentSessions(ownerUid: String): Flow<Result<List<ImiLiveSessionRecord>>> =
        flowOf(Result.success(emptyList()))

    override fun observePublishedReplays(): Flow<Result<List<ImiReplayVideoRecord>>> =
        flowOf(Result.success(emptyList()))

    override fun observeTeacherPages(): Flow<Result<List<ImiTeacherPageRecord>>> =
        flowOf(Result.success(emptyList()))

    override suspend fun getTeacherPage(teacherUid: String): Result<ImiTeacherPageRecord?> =
        Result.success(null)

    override suspend fun isCurrentUserVerifiedTeacher(): Boolean = false

    override suspend fun upsertTeacherPage(
        teacherName: String,
        subjectId: String,
        photoUrl: String?
    ): Result<ImiTeacherPageRecord> =
        Result.failure(UnsupportedOperationException("Sign in to create a teacher page."))

    override suspend fun prepareLiveStart(
        title: String,
        levelId: String,
        trackId: String,
        lessonId: String?,
        streamUrl: String?,
        subjectId: String?
    ): Result<PrepareLiveResult> =
        Result.failure(UnsupportedOperationException("Live broadcast is unavailable offline."))

    override suspend fun markLiveConnected(sessionId: String, streamUrl: String?): Result<Unit> =
        Result.failure(UnsupportedOperationException("Live broadcast is unavailable offline."))

    override suspend fun markLiveConnectionFailed(sessionId: String): Result<Unit> = Result.success(Unit)

    override suspend fun endLiveSession(sessionId: String, disconnected: Boolean): Result<EndLiveResult> =
        Result.failure(UnsupportedOperationException("Live broadcast is unavailable offline."))

    override suspend fun prepareReplayUpload(sessionId: String): Result<AcademyReplayUploadParams> =
        Result.failure(UnsupportedOperationException("Replay upload is unavailable offline."))

    override suspend fun confirmReplayUpload(sessionId: String, videoUrl: String, durationSec: Int): Result<Unit> =
        Result.failure(UnsupportedOperationException("Replay upload is unavailable offline."))

    override suspend fun decideReplayConsent(sessionId: String, action: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Consent update is unavailable offline."))

    override suspend fun deleteOwnReplay(replayId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Delete is unavailable offline."))
}

internal class FirebaseImiAcademyLiveRepository(
    private val social: SocialAcademyRepository
) : ImiAcademyLiveRepository {

    override fun firestoreDbOrNull(): FirebaseFirestore = social.firestoreDb

    override fun observeActiveLives(): Flow<Result<List<ImiLiveSessionRecord>>> = callbackFlow {
        val reg: ListenerRegistration = social.firestoreDb.collection("teacherLiveSessions")
            .whereEqualTo("status", "live")
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "teacherLiveSessions")
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val items = snap.documents
                        .map { doc -> doc.toImiLiveSession() }
                        .sortedByDescending { it.startedAtMillis ?: 0L }
                    trySend(Result.success(items))
                }
            }
        awaitClose { reg.remove() }
    }

    override fun observeOwnPendingConsentSessions(ownerUid: String): Flow<Result<List<ImiLiveSessionRecord>>> =
        callbackFlow {
            if (!InputSanitizer.isSafeDocumentId(ownerUid)) {
                trySend(Result.success(emptyList()))
                close()
                return@callbackFlow
            }
            val reg = social.firestoreDb.collection("teacherLiveSessions")
                .whereEqualTo("teacherUid", ownerUid)
                .limit(30)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        val pending = snap.documents
                            .map { it.toImiLiveSession() }
                            .filter {
                                it.workflowState == "awaiting_consent" || it.workflowState == "save_failed"
                            }
                            .sortedByDescending { it.endedAtMillis ?: 0L }
                        trySend(Result.success(pending))
                    }
                }
            awaitClose { reg.remove() }
        }

    override fun observePublishedReplays(): Flow<Result<List<ImiReplayVideoRecord>>> = callbackFlow {
        val reg = social.firestoreDb.collection("teacherContent")
            .whereEqualTo("origin", "live_replay")
            .whereEqualTo("published", true)
            .limit(80)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "teacherContent")
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val raw = snap.documents.map { doc -> doc.toImiReplayVideo() }
                    trySend(Result.success(ImiAcademyCatalogRepository.filterPublishedLiveReplays(raw)))
                }
            }
        awaitClose { reg.remove() }
    }

    override fun observeTeacherPages(): Flow<Result<List<ImiTeacherPageRecord>>> = callbackFlow {
        val reg = social.firestoreDb.collection("teacherPages")
            .limit(60)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val items = snap.documents.map { doc -> doc.toImiTeacherPage() }
                    trySend(Result.success(items))
                }
            }
        awaitClose { reg.remove() }
    }

    override suspend fun getTeacherPage(teacherUid: String): Result<ImiTeacherPageRecord?> = runCatching {
        if (!InputSanitizer.isSafeDocumentId(teacherUid)) return@runCatching null
        val snap = social.firestoreDb.collection("teacherPages").document(teacherUid).get().await()
        if (!snap.exists()) null else snap.toImiTeacherPage()
    }

    override suspend fun isCurrentUserVerifiedTeacher(): Boolean = try {
        social.hasTeacherClaim(refresh = true)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    override fun isSparkDirectMode(): Boolean = !social.imiApi.isConfigured()

    override suspend fun upsertTeacherPage(
        teacherName: String,
        subjectId: String,
        photoUrl: String?
    ): Result<ImiTeacherPageRecord> = runCatching {
        val cleanName = teacherName.trim()
        val cleanSubject = subjectId.trim().uppercase()
        val cleanPhoto = photoUrl?.trim()?.takeIf { it.isNotBlank() }
        require(cleanName.length in 2..80) { "اسم الأستاذ يجب أن يكون بين حرفين و80 حرفاً." }
        require(cleanSubject in setOf("MATH", "FR", "EN", "PC", "SVT")) {
            "اختر مادة صالحة من مواد الأكاديمية الخمس."
        }
        if (cleanPhoto != null) {
            require(InputSanitizer.isAllowedExternalHttpsUrl(cleanPhoto)) {
                "رابط صورة الأستاذ يجب أن يكون HTTPS صالحاً."
            }
        }
        val ownerUid = social.currentUid()?.takeIf { it.isNotBlank() }
            ?: error("يجب تسجيل الدخول أولاً.")
        saveOwnerRecord(
            uid = ownerUid,
            currentUid = social::currentUid,
            apiConfigured = social.imiApi.isConfigured(),
            apiWrite = {
                val payload = buildMap<String, Any> {
                    put("teacherName", cleanName)
                    put("subjectId", cleanSubject)
                    put("photoUrl", cleanPhoto.orEmpty())
                }
                val data = social.imiApi.postWithTokenRefresh(
                    path = "/api/v1/academy/teacher-page",
                    payloadJson = social.gson.toJson(payload),
                    fetchToken = { force -> social.fetchIdToken(force) }
                )
                fun value(key: String) = data.get(key)?.takeUnless { it.isJsonNull }?.asString
                check(social.currentUid() == ownerUid && value("teacherUid") == ownerUid &&
                    value("teacherName") == cleanName && value("subjectId") == cleanSubject
                ) { "تعذّر تأكيد حفظ الاسم والمادة. حدّث صفحة الأستاذ قبل إعادة المحاولة." }
                ImiTeacherPageRecord(
                    teacherUid = ownerUid,
                    teacherName = cleanName,
                    subjectId = cleanSubject,
                    photoUrl = data.get("photoUrl")?.takeIf { !it.isJsonNull }?.asString,
                    verified = data.get("verified")?.takeIf { !it.isJsonNull }?.asBoolean == true
                )
            },
            firestoreWrite = {
                social.requireVerifiedOwner(ownerUid)
                val db = social.firestoreDb
                val ref = db.collection("teacherPages").document(ownerUid)
                db.runTransaction { tx ->
                    val existing = tx.get(ref)
                    val now = FieldValue.serverTimestamp()
                    val fields = mapOf(
                        "teacherName" to cleanName, "subjectId" to cleanSubject,
                        "photoUrl" to cleanPhoto, "updatedAt" to now
                    )
                    if (existing.exists()) {
                        tx.update(ref, fields)
                    } else {
                        tx.set(ref, fields + mapOf(
                            "teacherUid" to ownerUid, "verified" to false, "createdAt" to now
                        ))
                    }
                    ImiTeacherPageRecord(
                        teacherUid = ownerUid, teacherName = cleanName, subjectId = cleanSubject,
                        photoUrl = cleanPhoto, verified = existing.getBoolean("verified") == true
                    )
                }.await()
            }
        )
    }

    override suspend fun prepareLiveStart(
        title: String,
        levelId: String,
        trackId: String,
        lessonId: String?,
        streamUrl: String?,
        subjectId: String?
    ): Result<PrepareLiveResult> = runCatching {
        val cleanTitle = title.trim()
        val cleanLevel = levelId.trim().uppercase()
        val cleanTrack = trackId.trim().uppercase()
        val cleanLesson = lessonId?.trim()?.takeIf { it.isNotBlank() }
        val cleanStream = streamUrl?.trim().orEmpty()
        val requestedSubject = subjectId?.trim()?.uppercase()?.takeIf {
            it in setOf("MATH", "FR", "EN", "PC", "SVT")
        }
        if (!social.imiApi.isConfigured()) {
            val uid = social.currentUid()?.takeIf { it.isNotBlank() }
                ?: error("يجب تسجيل الدخول أولاً.")
            require(cleanTitle.length in 3..120) { "عنوان الحصة يجب أن يكون بين 3 و120 حرفاً." }
            require(cleanLevel.isNotBlank()) { "اختر المستوى الدراسي أولاً." }
            val effectiveTrack = cleanTrack.ifBlank { cleanLevel }
            if (cleanStream.isNotBlank()) {
                require(InputSanitizer.isAllowedExternalHttpsUrl(cleanStream)) {
                    "رابط البث يجب أن يكون HTTPS صالحاً."
                }
            }
            val pageSnap = social.firestoreDb.collection("teacherPages").document(uid).get().await()
            if (!pageSnap.exists()) {
                error("أنشئ صفحة الأستاذ أولاً قبل بدء البث المباشر.")
            }
            val pageSubject = pageSnap.getString("subjectId")?.trim()?.uppercase().orEmpty()
            val resolvedSubjectId = requestedSubject ?: pageSubject
            require(resolvedSubjectId in setOf("MATH", "FR", "EN", "PC", "SVT")) {
                "اختر مادة دراسية صالحة أولاً."
            }
            val teacherName = pageSnap.getString("teacherName")?.trim().orEmpty()
            val teacherPhotoUrl = pageSnap.getString("photoUrl")?.takeIf { it.isNotBlank() }
            val hasCustomStream = cleanStream.isNotBlank()
            val broadcastMode = if (hasCustomStream) "external_https" else "webrtc_p2p"
            val maxViewers = if (hasCustomStream) null else AcademyLiveLimits.MAX_P2P_VIEWERS
            val sessionRef = social.firestoreDb.collection("teacherLiveSessions").document()
            val now = com.google.firebase.firestore.FieldValue.serverTimestamp()
            sessionRef.set(
                hashMapOf<String, Any?>(
                    "id" to sessionRef.id,
                    "title" to cleanTitle,
                    "teacherUid" to uid,
                    "teacherName" to teacherName,
                    "teacherPhotoUrl" to teacherPhotoUrl,
                    "subjectId" to resolvedSubjectId,
                    "subject" to resolvedSubjectId,
                    "levelId" to cleanLevel,
                    "trackId" to effectiveTrack,
                    "lessonId" to cleanLesson,
                    "status" to "connecting",
                    "workflowState" to "connecting",
                    "broadcastMode" to broadcastMode,
                    "maxViewers" to maxViewers,
                    "streamUrl" to cleanStream,
                    "recordingAvailable" to !hasCustomStream,
                    "recordingUploadConfigured" to false,
                    "recordingMode" to if (hasCustomStream) "none" else "local_temporary_private",
                    "consentState" to "none",
                    "viewerCount" to 0,
                    "startedAt" to null,
                    "endedAt" to null,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            return@runCatching PrepareLiveResult(
                sessionId = sessionRef.id,
                broadcastMode = broadcastMode,
                recordingAvailable = !hasCustomStream,
                notice = ""
            )
        }
        val payload = buildMap<String, Any> {
            put("action", "prepare_start")
            put("title", cleanTitle)
            put("levelId", cleanLevel)
            put("trackId", cleanTrack)
            if (requestedSubject != null) put("subjectId", requestedSubject)
            if (cleanLesson != null) put("lessonId", cleanLesson)
            if (cleanStream.isNotBlank()) put("streamUrl", cleanStream)
        }
        val data = social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/live-lifecycle",
            payloadJson = social.gson.toJson(payload),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
        PrepareLiveResult(
            sessionId = data.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            broadcastMode = data.get("broadcastMode")?.takeIf { !it.isJsonNull }?.asString ?: "webrtc_p2p",
            recordingAvailable = data.get("recordingAvailable")?.takeIf { !it.isJsonNull }?.asBoolean == true,
            notice = data.get("notice")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        )
    }

    override suspend fun markLiveConnected(sessionId: String, streamUrl: String?): Result<Unit> = runCatching<Unit> {
        if (!social.imiApi.isConfigured()) {
            val cleanStream = streamUrl?.trim().orEmpty()
            val broadcastMode = if (cleanStream.isNotBlank()) "external_https" else "webrtc_p2p"
            val now = com.google.firebase.firestore.FieldValue.serverTimestamp()
            social.firestoreDb.collection("teacherLiveSessions").document(sessionId)
                .update(
                    mapOf(
                        "status" to "live",
                        "workflowState" to "live",
                        "broadcastMode" to broadcastMode,
                        "maxViewers" to if (cleanStream.isNotBlank()) null else AcademyLiveLimits.MAX_P2P_VIEWERS,
                        "streamUrl" to cleanStream,
                        "startedAt" to now,
                        "updatedAt" to now
                    )
                ).await()
            return@runCatching
        }
        val payload = buildMap<String, Any> {
            put("action", "mark_connected")
            put("sessionId", sessionId)
            if (!streamUrl.isNullOrBlank()) put("streamUrl", streamUrl.trim())
        }
        social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/live-lifecycle",
            payloadJson = social.gson.toJson(payload),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
    }

    override suspend fun markLiveConnectionFailed(sessionId: String): Result<Unit> = runCatching<Unit> {
        if (!social.imiApi.isConfigured()) {
            social.firestoreDb.collection("teacherLiveSessions").document(sessionId)
                .update(
                    mapOf(
                        "status" to "failed",
                        "workflowState" to "connection_failed",
                        "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                    )
                ).await()
            return@runCatching
        }
        social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/live-lifecycle",
            payloadJson = social.gson.toJson(mapOf("action" to "connection_failed", "sessionId" to sessionId)),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
    }

    override suspend fun endLiveSession(sessionId: String, disconnected: Boolean): Result<EndLiveResult> = runCatching {
        if (!social.imiApi.isConfigured()) {
            val now = com.google.firebase.firestore.FieldValue.serverTimestamp()
            social.firestoreDb.collection("teacherLiveSessions").document(sessionId)
                .update(
                    mapOf(
                        "status" to "ended",
                        "workflowState" to "ended",
                        "endedAt" to now,
                        "updatedAt" to now
                    )
                ).await()
            return@runCatching EndLiveResult(
                workflowState = "ended",
                recordingReady = false
            )
        }
        val data = social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/live-lifecycle",
            payloadJson = social.gson.toJson(
                mapOf(
                    "action" to if (disconnected) "disconnected" else "end",
                    "sessionId" to sessionId
                )
            ),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
        EndLiveResult(
            workflowState = data.get("workflowState")?.takeIf { !it.isJsonNull }?.asString ?: "ended",
            recordingReady = data.get("recordingReady")?.takeIf { !it.isJsonNull }?.asBoolean == true
        )
    }

    override suspend fun prepareReplayUpload(sessionId: String): Result<AcademyReplayUploadParams> = runCatching {
        val data = social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/replays/prepare-upload",
            payloadJson = social.gson.toJson(mapOf("sessionId" to sessionId)),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
        val paramsObj = data.getAsJsonObject("uploadParams")
            ?: error("لم يُرجع الخادم بيانات الرفع الموقّعة.")
        AcademyReplayUploadParams(
            uploadUrl = paramsObj.get("uploadUrl").asString,
            apiKey = paramsObj.get("apiKey").asString,
            timestamp = paramsObj.get("timestamp").asLong,
            folder = paramsObj.get("folder").asString,
            publicId = paramsObj.get("publicId").asString,
            signature = paramsObj.get("signature").asString
        )
    }

    override suspend fun confirmReplayUpload(
        sessionId: String,
        videoUrl: String,
        durationSec: Int
    ): Result<Unit> = runCatching<Unit> {
        social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/replays/confirm-upload",
            payloadJson = social.gson.toJson(
                mapOf(
                    "sessionId" to sessionId,
                    "videoUrl" to videoUrl,
                    "durationSec" to durationSec
                )
            ),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
    }

    override suspend fun publishRecordedReplay(
        session: ImiLiveSessionRecord,
        file: File,
        durationSec: Int,
        onProgress: (Int) -> Unit
    ): Result<Unit> = runCatching<Unit> {
        if (social.imiApi.isConfigured()) {
            val params = prepareReplayUpload(session.id).getOrThrow()
            val url = AcademyLiveWebRtcManager.uploadReplayFileWithProgress(
                file = file,
                params = params,
                onProgress = onProgress
            ).getOrThrow()
            confirmReplayUpload(session.id, url, durationSec).getOrThrow()
            decideReplayConsent(session.id, "consent_approve").getOrThrow()
            return@runCatching
        }

        val uid = social.currentUid()?.takeIf { it.isNotBlank() }
            ?: error("يجب تسجيل الدخول أولاً.")
        require(file.exists() && file.length() > 0L) { "ملف التسجيل فارغ أو غير موجود." }
        val byteSize = file.length()
        require(byteSize <= SPARK_MAX_REPLAY_BYTES) {
            "حجم التسجيل يتجاوز حد الخطة المجانية للنشر المباشر (12 MB)."
        }

        val chunkCount = ((byteSize + SPARK_CHUNK_SIZE_BYTES - 1L) / SPARK_CHUNK_SIZE_BYTES)
            .toInt()
            .coerceAtLeast(1)
        require(chunkCount <= SPARK_MAX_CHUNKS) {
            "حجم التسجيل يتجاوز عدد الأجزاء المسموح به في الخطة المجانية."
        }

        val replayRef = social.firestoreDb.collection("teacherContent").document()
        val replayId = replayRef.id
        val pageSnap = runCatching {
            social.firestoreDb.collection("teacherPages").document(uid).get().await()
        }.getOrNull()
        val resolvedTeacherName = session.teacherName.trim()
            .ifBlank { pageSnap?.getString("teacherName")?.trim().orEmpty() }
            .take(80)
        val resolvedPhotoUrl = (session.teacherPhotoUrl?.trim()
            ?: pageSnap?.getString("photoUrl")?.trim())
            ?.takeIf { it.startsWith("https://") }
        val resolvedSubject = session.subjectId.trim().uppercase()
            .takeIf { it in VALID_SUBJECTS }
            ?: pageSnap?.getString("subjectId")?.trim()?.uppercase()?.takeIf { it in VALID_SUBJECTS }
            ?: "MATH"
        val resolvedLevel = session.levelId.trim().ifBlank { "1AC" }.take(40)
        val resolvedTrack = session.trackId.trim().ifBlank { resolvedLevel }.take(40)
        val resolvedTitle = session.title.trim().take(120).let {
            if (it.length < 3) "$resolvedSubject • $resolvedLevel" else it
        }
        val safeLesson = session.lessonId?.trim()?.takeIf { it.isNotBlank() }?.take(128)
        val now = FieldValue.serverTimestamp()

        replayRef.set(
            hashMapOf<String, Any?>(
                "liveSessionId" to session.id,
                "ownerUid" to uid,
                "teacherName" to resolvedTeacherName,
                "teacherPhotoUrl" to resolvedPhotoUrl,
                "title" to resolvedTitle,
                "subjectId" to resolvedSubject,
                "levelId" to resolvedLevel,
                "trackId" to resolvedTrack,
                "lessonId" to safeLesson,
                "mediaUrl" to "$SPARK_REPLAY_URI_PREFIX$replayId",
                "thumbnailUrl" to null,
                "durationSec" to durationSec.coerceIn(0, 7200),
                "origin" to "live_replay",
                "state" to "uploading",
                "published" to false,
                "storageMode" to "firestore_chunks",
                "chunkCount" to chunkCount,
                "byteSize" to byteSize.toInt(),
                "publishedAt" to now,
                "createdAt" to now,
                "updatedAt" to now
            )
        ).await()

        try {
            val encoder = Base64.getEncoder()
            withContext(Dispatchers.IO) {
                FileInputStream(file).use { input ->
                    val buffer = ByteArray(SPARK_CHUNK_SIZE_BYTES)
                    for (index in 0 until chunkCount) {
                        var filled = 0
                        while (filled < buffer.size) {
                            val read = input.read(buffer, filled, buffer.size - filled)
                            if (read <= 0) break
                            filled += read
                        }
                        if (filled <= 0) break
                        val slice = if (filled == buffer.size) buffer else buffer.copyOf(filled)
                        val encoded = encoder.encodeToString(slice)
                        replayRef.collection("chunks")
                            .document("chunk_$index")
                            .set(mapOf("index" to index, "data" to encoded))
                            .await()
                        onProgress((((index + 1) * 95) / chunkCount).coerceIn(1, 95))
                    }
                }
            }
            val publishTime = FieldValue.serverTimestamp()
            replayRef.update(
                mapOf(
                    "state" to "saved",
                    "published" to true,
                    "publishedAt" to publishTime,
                    "updatedAt" to publishTime
                )
            ).await()
            runCatching {
                social.firestoreDb.collection("teacherLiveSessions").document(session.id)
                    .update(
                        mapOf(
                            "consentState" to "approved_temp",
                            "workflowState" to "approved_temp",
                            "updatedAt" to publishTime
                        )
                    ).await()
            }
            onProgress(100)
        } catch (err: Throwable) {
            withContext(NonCancellable) {
                deleteReplayChunksAndDoc(replayRef)
            }
            throw err
        }
    }

    override suspend fun resolveReplayPlayableUri(context: Context, mediaUrl: String): Result<String> = runCatching {
        val clean = mediaUrl.trim()
        val replayId = parseSparkReplayId(clean) ?: return@runCatching clean
        val appCtx = context.applicationContext
        val cacheDir = File(appCtx.cacheDir, SPARK_REPLAY_STREAM_CACHE_DIR).apply {
            if (!exists()) mkdirs()
        }
        val finalFile = File(cacheDir, "$replayId.mp4")
        if (finalFile.exists() && finalFile.length() >= 32L) {
            return@runCatching Uri.fromFile(finalFile).toString()
        }
        if (finalFile.exists()) {
            runCatching { finalFile.delete() }
        }

        val replayRef = social.firestoreDb.collection("teacherContent").document(replayId)
        val chunksSnap = replayRef.collection("chunks")
            .orderBy("index", Query.Direction.ASCENDING)
            .get()
            .await()
        val docs = chunksSnap.documents
        require(docs.isNotEmpty()) { "ملف إعادة البث غير متوفر." }

        val decoder = Base64.getDecoder()
        val tmpFile = File(cacheDir, "$replayId.${UUID.randomUUID()}.tmp")
        withContext(Dispatchers.IO) {
            try {
                BufferedOutputStream(FileOutputStream(tmpFile)).use { out ->
                    var total = 0L
                    for (doc in docs) {
                        val b64 = doc.getString("data")?.takeIf { it.isNotBlank() }
                            ?: error("أجزاء الفيديو غير مكتملة.")
                        val bytes = decoder.decode(b64)
                        out.write(bytes)
                        total += bytes.size
                    }
                    require(total > 0L) { "بيانات الفيديو فارغة." }
                    out.flush()
                }
                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }
            } catch (e: Throwable) {
                runCatching { if (tmpFile.exists()) tmpFile.delete() }
                throw e
            }
        }
        Uri.fromFile(finalFile).toString()
    }

    override suspend fun decideReplayConsent(sessionId: String, action: String): Result<Unit> = runCatching<Unit> {
        if (!social.imiApi.isConfigured()) {
            val nextConsent = when (action) {
                "consent_approve" -> "approved_temp"
                "consent_decline" -> "rejected"
                else -> "none"
            }
            social.firestoreDb.collection("teacherLiveSessions").document(sessionId)
                .update(
                    mapOf(
                        "consentState" to nextConsent,
                        "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                    )
                ).await()
            return@runCatching
        }
        social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/live-lifecycle",
            payloadJson = social.gson.toJson(mapOf("action" to action, "sessionId" to sessionId)),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
    }

    override suspend fun deleteOwnReplay(replayId: String): Result<Unit> = runCatching<Unit> {
        require(InputSanitizer.isSafeDocumentId(replayId)) { "معرّف التسجيل غير صالح." }
        if (!social.imiApi.isConfigured()) {
            val replayRef = social.firestoreDb.collection("teacherContent").document(replayId)
            deleteReplayChunksAndDoc(replayRef)
            runCatching { social.firestoreDb.app.applicationContext }.getOrNull()?.let { ctx ->
                runCatching {
                    File(ctx.cacheDir, "$SPARK_REPLAY_STREAM_CACHE_DIR/$replayId.mp4").delete()
                }
            }
            return@runCatching
        }
        social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/replays/delete",
            payloadJson = social.gson.toJson(mapOf("replayId" to replayId)),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
    }

    private suspend fun deleteReplayChunksAndDoc(replayRef: DocumentReference) {
        val chunks = runCatching { replayRef.collection("chunks").get().await().documents }.getOrDefault(emptyList())
        chunks.chunked(20).forEach { group ->
            val batch = social.firestoreDb.batch()
            group.forEach { batch.delete(it.reference) }
            runCatching { batch.commit().await() }
        }
        runCatching { replayRef.delete().await() }
    }

    override suspend fun fetchIceConfig(): AcademyIceConfig {
        val defaultServers = listOf(
            PeerConnection.IceServer.builder(AcademyLiveLimits.DEFAULT_STUN_SERVERS).createIceServer()
        )
        return try {
            val data = social.imiApi.postWithTokenRefresh(
                path = "/api/v1/calls/turn-credentials",
                payloadJson = "{}",
                fetchToken = { force -> social.fetchIdToken(force) }
            )
            val serversJson = data.getAsJsonArray("iceServers")
                ?: return AcademyIceConfig(defaultServers, turnAvailable = false)
            val parsed = mutableListOf<PeerConnection.IceServer>()
            var hasRelayUrl = false
            serversJson.forEach { elem ->
                val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val urlsElem = obj.get("urls")
                val rawUrls = when {
                    urlsElem == null || urlsElem.isJsonNull -> emptyList()
                    urlsElem.isJsonArray -> urlsElem.asJsonArray
                        .mapNotNull { it.takeIf { u -> u.isJsonPrimitive }?.asString?.trim() }
                    urlsElem.isJsonPrimitive -> listOf(urlsElem.asString.trim())
                    else -> emptyList()
                }
                val urls = rawUrls.filter { WebRtcSecurityValidator.isAllowedIceUrl(it) }
                if (urls.any { it.startsWith("turn:", ignoreCase = true) || it.startsWith("turns:", ignoreCase = true) }) {
                    hasRelayUrl = true
                }
                if (urls.isNotEmpty()) {
                    val builder = PeerConnection.IceServer.builder(urls)
                    val user = obj.get("username")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() }
                    val cred = obj.get("credential")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotEmpty() }
                    if (user != null) builder.setUsername(user)
                    if (cred != null) builder.setPassword(cred)
                    parsed += builder.createIceServer()
                }
            }
            val serverReportedRelay = data.get("turnAvailable")?.takeIf { !it.isJsonNull }?.asBoolean == true ||
                data.get("relayConfigured")?.takeIf { !it.isJsonNull }?.asBoolean == true
            AcademyIceConfig(
                servers = parsed.ifEmpty { defaultServers },
                turnAvailable = serverReportedRelay && hasRelayUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            AcademyIceConfig(defaultServers, turnAvailable = false)
        }
    }

    private fun DocumentSnapshot.toImiTeacherPage() = ImiTeacherPageRecord(
        teacherUid = getString("teacherUid")?.takeIf { it.isNotBlank() } ?: id,
        teacherName = getString("teacherName").orEmpty(),
        subjectId = getString("subjectId").orEmpty(),
        photoUrl = getString("photoUrl"),
        verified = getBoolean("verified") == true
    )

    private fun DocumentSnapshot.toImiLiveSession() = ImiLiveSessionRecord(
        id = id,
        title = getString("title").orEmpty(),
        teacherUid = getString("teacherUid").orEmpty(),
        teacherName = getString("teacherName").orEmpty(),
        teacherPhotoUrl = getString("teacherPhotoUrl"),
        subjectId = getString("subjectId")?.takeIf { it.isNotBlank() } ?: getString("subject").orEmpty(),
        levelId = getString("levelId").orEmpty(),
        trackId = getString("trackId").orEmpty(),
        lessonId = getString("lessonId"),
        status = getString("status").orEmpty(),
        workflowState = getString("workflowState").orEmpty(),
        broadcastMode = getString("broadcastMode").orEmpty(),
        maxViewers = getLong("maxViewers")?.toInt(),
        consentState = getString("consentState").orEmpty().ifBlank { "none" },
        consentExpiresAtMillis = getLong("consentExpiresAtMillis"),
        recordingAvailable = getBoolean("recordingAvailable") == true,
        streamUrl = getString("streamUrl").orEmpty(),
        viewerCount = getLong("viewerCount")?.toInt()?.coerceAtLeast(0) ?: 0,
        startedAtMillis = getTimestamp("startedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time,
        endedAtMillis = getTimestamp("endedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
    )

    override suspend fun recordLiveView(sessionId: String): Result<Unit> = runCatching {
        val uid = social.currentUid()?.takeIf { it.isNotBlank() } ?: return@runCatching
        if (!InputSanitizer.isSafeDocumentId(sessionId)) return@runCatching
        val sessionRef = social.firestoreDb.collection("teacherLiveSessions").document(sessionId)
        val viewRef = sessionRef.collection("viewLog").document(uid)
        if (viewRef.get().await().exists()) return@runCatching
        social.firestoreDb.runBatch { batch ->
            batch.set(viewRef, mapOf("viewerUid" to uid, "createdAt" to FieldValue.serverTimestamp()))
            batch.update(sessionRef, "viewerCount", FieldValue.increment(1L))
        }.await()
    }

    override suspend fun recordReplayView(replayId: String): Result<Unit> = runCatching {
        val uid = social.currentUid()?.takeIf { it.isNotBlank() } ?: return@runCatching
        if (!InputSanitizer.isSafeDocumentId(replayId)) return@runCatching
        val replayRef = social.firestoreDb.collection("teacherContent").document(replayId)
        val viewRef = replayRef.collection("views").document(uid)
        if (viewRef.get().await().exists()) return@runCatching
        social.firestoreDb.runBatch { batch ->
            batch.set(viewRef, mapOf("viewerUid" to uid, "createdAt" to FieldValue.serverTimestamp()))
            batch.update(replayRef, "viewsCount", FieldValue.increment(1L))
        }.await()
    }

    private fun DocumentSnapshot.toImiReplayVideo() = ImiReplayVideoRecord(
        id = id,
        liveSessionId = getString("liveSessionId").orEmpty(),
        ownerUid = getString("ownerUid").orEmpty(),
        teacherName = getString("teacherName").orEmpty(),
        teacherPhotoUrl = getString("teacherPhotoUrl"),
        title = getString("title").orEmpty(),
        subjectId = getString("subjectId")?.takeIf { it.isNotBlank() } ?: getString("subjectNodeId").orEmpty(),
        levelId = getString("levelId").orEmpty(),
        trackId = getString("trackId").orEmpty(),
        lessonId = getString("lessonId"),
        mediaUrl = getString("mediaUrl").orEmpty(),
        thumbnailUrl = getString("thumbnailUrl"),
        durationSec = (getLong("durationSec") ?: 0L).toInt(),
        origin = getString("origin").orEmpty(),
        state = getString("state").orEmpty(),
        published = getBoolean("published") == true,
        publishedAtMillis = getTimestamp("publishedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time
            ?: getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
            ?: 0L,
        viewsCount = (getLong("viewsCount") ?: 0L).toInt().coerceAtLeast(0)
    )

    companion object {
        private const val SPARK_REPLAY_URI_PREFIX = "imi://firestore/replays/"
        private const val SPARK_REPLAY_STREAM_CACHE_DIR = "imi_replays_stream"
        private const val SPARK_MAX_REPLAY_BYTES = 12L * 1024L * 1024L
        private const val SPARK_CHUNK_SIZE_BYTES = 500_000
        private const val SPARK_MAX_CHUNKS = 30
        private val VALID_SUBJECTS = setOf("MATH", "FR", "EN", "PC", "SVT")

        internal fun parseSparkReplayId(mediaUrl: String): String? {
            if (!mediaUrl.startsWith(SPARK_REPLAY_URI_PREFIX)) return null
            val id = mediaUrl.removePrefix(SPARK_REPLAY_URI_PREFIX).trim()
            return id.takeIf { InputSanitizer.isSafeDocumentId(it) }
        }
    }
}
