package com.walid.chat.data.repository

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.OperationType
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.LiveSessionItem
import com.walid.chat.data.model.LiveSessionStatus
import com.walid.chat.data.model.ReactionSummary
import com.walid.chat.data.model.ReactionType
import com.walid.chat.data.model.TeacherApplicationItem
import com.walid.chat.data.model.TeacherProfileItem
import com.walid.chat.data.model.TeacherVideoItem
import com.walid.chat.data.model.TeacherVideoOrigin
import com.walid.chat.data.model.TeacherVideoState
import com.walid.chat.data.model.UserProfileData
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Pure hierarchy helpers for Moroccan curriculum navigation.
 * Only `status == "published" && !needsReview` nodes are exposed to Academy UI.
 */
object AcademyHierarchy {
    private val structuralTypes = setOf("level", "track", "subject")
    private val lessonTitleTypes = setOf("lesson", "unit")

    fun publishedOnly(nodes: List<CurriculumNode>): List<CurriculumNode> =
        nodes.filter { it.status == "published" && !it.needsReview }
            .sortedWith(compareBy<CurriculumNode> { it.order }.thenBy { it.nameAr })

    fun rootLevels(nodes: List<CurriculumNode>): List<CurriculumNode> =
        publishedOnly(nodes).filter { it.type == "level" && it.parentId == null }

    fun childrenFor(nodes: List<CurriculumNode>, parentId: String): List<CurriculumNode> =
        publishedOnly(nodes).filter { it.parentId == parentId && it.type in structuralTypes }

    fun lessonTitlesFor(nodes: List<CurriculumNode>, subjectId: String): List<CurriculumNode> =
        publishedOnly(nodes).filter { it.parentId == subjectId && it.type in lessonTitleTypes }

    fun allPublishedSubjects(nodes: List<CurriculumNode>): List<CurriculumNode> =
        publishedOnly(nodes).filter { it.type == "subject" }
}

sealed interface LiveBroadcastGate {
    data object NeedsTeacherPage : LiveBroadcastGate
    data object Allowed : LiveBroadcastGate
}

object AcademyRules {
    fun evaluateBroadcastGate(teacherPage: TeacherProfileItem?): LiveBroadcastGate {
        if (teacherPage == null || !teacherPage.published || teacherPage.displayName.isBlank()) {
            return LiveBroadcastGate.NeedsTeacherPage
        }
        return LiveBroadcastGate.Allowed
    }

    fun isValidTransition(from: LiveSessionStatus, to: LiveSessionStatus): Boolean = when (from) {
        LiveSessionStatus.SCHEDULED -> to == LiveSessionStatus.LIVE || to == LiveSessionStatus.ENDED
        LiveSessionStatus.LIVE -> to == LiveSessionStatus.ENDED
        LiveSessionStatus.ENDED -> false
    }

    fun filterSavedVideosForAudience(videos: List<TeacherVideoItem>): List<TeacherVideoItem> =
        videos.filter { it.state == TeacherVideoState.SAVED.wireValue }

    fun filterPendingDecisionForOwner(
        videos: List<TeacherVideoItem>,
        teacherUid: String
    ): List<TeacherVideoItem> = videos.filter {
        it.teacherUid == teacherUid && it.state == TeacherVideoState.PENDING_DECISION.wireValue
    }
}

object AcademyUrlHelper {
    fun isYouTubeUrl(rawUrl: String): Boolean {
        val url = rawUrl.trim().toHttpUrlOrNull() ?: return false
        val host = url.host.lowercase()
        return host == "youtu.be" ||
            host.endsWith(".youtu.be") ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }

    fun isValidHttpsMediaUrl(rawUrl: String): Boolean =
        InputSanitizer.isAllowedExternalHttpsUrl(rawUrl) && !isYouTubeUrl(rawUrl)

    fun isPlayableInAppMediaUrl(rawUrl: String): Boolean {
        val clean = rawUrl.trim()
        if (clean.startsWith("imi://firestore/replays/")) return true
        if (!isValidHttpsMediaUrl(clean)) return false
        val path = clean.toHttpUrlOrNull()?.encodedPath?.lowercase().orEmpty()
        return path.endsWith(".mp4") ||
            path.endsWith(".webm") ||
            path.endsWith(".m3u8")
    }
}

interface LevelsRepository {
    fun observePublishedNodes(): Flow<Result<List<CurriculumNode>>>
}

interface LiveSessionsRepository {
    fun observeLiveSessions(): Flow<Result<List<LiveSessionItem>>>
    fun observePublishedTeachers(): Flow<Result<List<TeacherProfileItem>>>
    fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>>
    suspend fun loadCurrentUserProfile(): Result<UserProfileData>
    suspend fun saveTeacherPage(
        displayName: String,
        bio: String,
        subjectIds: List<String>,
        levelIds: List<String>,
        contentAgreement: Boolean,
        childSafetyAgreement: Boolean
    ): Result<TeacherProfileItem>

    suspend fun createLiveSession(
        title: String,
        levelId: String,
        subjectId: String,
        subjectName: String,
        streamUrl: String,
        startsAtMillis: Long?
    ): Result<LiveSessionItem>

    suspend fun updateLiveSessionStatus(
        sessionId: String,
        currentStatus: LiveSessionStatus,
        nextStatus: LiveSessionStatus
    ): Result<LiveSessionItem>
}

interface TeacherVideosRepository {
    fun observeTeacherVideos(
        teacherUid: String,
        includePendingForOwner: Boolean
    ): Flow<Result<List<TeacherVideoItem>>>

    suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem>

    suspend fun publishRecordedVideo(
        title: String,
        description: String,
        sourceUrl: String,
        levelId: String,
        subjectId: String
    ): Result<TeacherVideoItem>
}

interface ReactionsRepository {
    fun observeReactions(targetId: String, currentUid: String?): Flow<Result<ReactionSummary>>
    suspend fun toggleReaction(
        targetId: String,
        targetType: String,
        currentUserReaction: ReactionType?,
        selectedReaction: ReactionType
    ): Result<ReactionSummary>
}

data class AcademyRepositories(
    val levelsRepository: LevelsRepository,
    val liveSessionsRepository: LiveSessionsRepository,
    val teacherVideosRepository: TeacherVideosRepository,
    val reactionsRepository: ReactionsRepository,
    val socialRepository: SocialAcademyRepository? = null
) {
    companion object {
        fun from(socialRepository: SocialAcademyRepository): AcademyRepositories {
            return AcademyRepositories(
                levelsRepository = FirestoreLevelsRepository(socialRepository),
                liveSessionsRepository = ApiBackedLiveSessionsRepository(socialRepository),
                teacherVideosRepository = ApiBackedTeacherVideosRepository(socialRepository),
                reactionsRepository = ApiBackedReactionsRepository(socialRepository),
                socialRepository = socialRepository
            )
        }

        fun localOfflinePreview(): AcademyRepositories {
            return AcademyRepositories(
                levelsRepository = LocalPreviewLevelsRepository,
                liveSessionsRepository = LocalPreviewLiveSessionsRepository,
                teacherVideosRepository = LocalPreviewTeacherVideosRepository,
                reactionsRepository = ApiBackedReactionsRepository(null),
                socialRepository = null
            )
        }
    }
}

private object LocalPreviewLevelsRepository : LevelsRepository {
    override fun observePublishedNodes(): Flow<Result<List<CurriculumNode>>> =
        flowOf(Result.success(emptyList()))
}

private object LocalPreviewLiveSessionsRepository : LiveSessionsRepository {
    override fun observeLiveSessions(): Flow<Result<List<LiveSessionItem>>> =
        flowOf(Result.success(emptyList()))

    override fun observePublishedTeachers(): Flow<Result<List<TeacherProfileItem>>> =
        flowOf(Result.success(emptyList()))

    override fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>> =
        flowOf(Result.success(null))

    override suspend fun loadCurrentUserProfile(): Result<UserProfileData> =
        Result.success(UserProfileData(uid = "", displayName = ""))

    override suspend fun saveTeacherPage(
        displayName: String,
        bio: String,
        subjectIds: List<String>,
        levelIds: List<String>,
        contentAgreement: Boolean,
        childSafetyAgreement: Boolean
    ): Result<TeacherProfileItem> = Result.failure(
        UnsupportedOperationException("إنشاء صفحة الأستاذ غير متاح في المعاينة المحلية.")
    )

    override suspend fun createLiveSession(
        title: String,
        levelId: String,
        subjectId: String,
        subjectName: String,
        streamUrl: String,
        startsAtMillis: Long?
    ): Result<LiveSessionItem> = Result.failure(
        UnsupportedOperationException("البث المباشر غير متاح في المعاينة المحلية.")
    )

    override suspend fun updateLiveSessionStatus(
        sessionId: String,
        currentStatus: LiveSessionStatus,
        nextStatus: LiveSessionStatus
    ): Result<LiveSessionItem> = Result.failure(
        UnsupportedOperationException("البث المباشر غير متاح في المعاينة المحلية.")
    )
}

private object LocalPreviewTeacherVideosRepository : TeacherVideosRepository {
    override fun observeTeacherVideos(
        teacherUid: String,
        includePendingForOwner: Boolean
    ): Flow<Result<List<TeacherVideoItem>>> = flowOf(Result.success(emptyList()))

    override suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem> =
        Result.failure(UnsupportedOperationException("إدارة الفيديوهات غير متاحة في المعاينة المحلية."))

    override suspend fun publishRecordedVideo(
        title: String,
        description: String,
        sourceUrl: String,
        levelId: String,
        subjectId: String
    ): Result<TeacherVideoItem> =
        Result.failure(UnsupportedOperationException("نشر الفيديوهات غير متاح في المعاينة المحلية."))
}

private class FirestoreLevelsRepository(
    private val social: SocialAcademyRepository
) : LevelsRepository {
    override fun observePublishedNodes(): Flow<Result<List<CurriculumNode>>> =
        social.observeCurriculumNodes(includeHiddenForAdmin = false)
}

internal class ApiBackedLiveSessionsRepository(
    private val social: SocialAcademyRepository
) : LiveSessionsRepository {
    override fun observeLiveSessions(): Flow<Result<List<LiveSessionItem>>> = callbackFlow {
        val reg: ListenerRegistration = social.firestoreDb.collection("teacherLiveSessions")
            .whereIn("status", listOf("scheduled", "live"))
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "teacherLiveSessions")
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val items = snap.documents.map { doc ->
                        LiveSessionItem(
                            id = doc.id,
                            title = doc.getString("title").orEmpty(),
                            teacherUid = doc.getString("teacherUid").orEmpty(),
                            status = doc.getString("status") ?: LiveSessionStatus.SCHEDULED.wireValue,
                            subject = doc.getString("subject").orEmpty(),
                            levelId = doc.getString("levelId").orEmpty(),
                            subjectId = doc.getString("subjectId").orEmpty(),
                            streamUrl = doc.getString("streamUrl").orEmpty(),
                            startsAtMillis = doc.getLong("startsAt")
                                ?: doc.getTimestamp("startsAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time,
                            teacherName = doc.getString("teacherName").orEmpty()
                        )
                    }
                    trySend(Result.success(items))
                }
            }
        awaitClose { reg.remove() }
    }

    override fun observePublishedTeachers(): Flow<Result<List<TeacherProfileItem>>> =
        social.observePublishedTeachers()

    override fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>> =
        social.observeOwnTeacherApplication()

    override suspend fun loadCurrentUserProfile(): Result<UserProfileData> =
        social.loadUserProfile()

    override suspend fun saveTeacherPage(
        displayName: String,
        bio: String,
        subjectIds: List<String>,
        levelIds: List<String>,
        contentAgreement: Boolean,
        childSafetyAgreement: Boolean
    ): Result<TeacherProfileItem> = runCatching {
        val cleanBio = bio.trim()
        require(cleanBio.length in 30..1200) { "النبذة التعريفية يجب أن تكون بين 30 و1200 حرف." }
        require(subjectIds.isNotEmpty() && levelIds.isNotEmpty()) {
            "اختر مستوى دراسياً ومادة منشورة واحدة على الأقل."
        }
        require(contentAgreement && childSafetyAgreement) {
            "يجب الموافقة على اتفاقية المحتوى وحماية القاصرين."
        }
        social.saveTeacherProfile(
            bio = cleanBio,
            subjectIds = subjectIds,
            levelIds = levelIds,
            contentAgreement = contentAgreement,
            childSafetyAgreement = childSafetyAgreement
        ).getOrThrow()
        TeacherProfileItem(
            uid = social.currentUid().orEmpty(),
            displayName = displayName.trim().ifBlank { "أستاذ IMI" },
            headline = "أستاذ موثّق",
            subjects = subjectIds,
            bio = cleanBio,
            photoUrl = null,
            coverUrl = null,
            published = true
        )
    }

    override suspend fun createLiveSession(
        title: String,
        levelId: String,
        subjectId: String,
        subjectName: String,
        streamUrl: String,
        startsAtMillis: Long?
    ): Result<LiveSessionItem> = runCatching {
        val uid = social.currentUid().orEmpty()
        require(uid.isNotBlank()) { "يجب تسجيل الدخول أولاً." }
        val cleanTitle = title.trim()
        require(cleanTitle.length in 3..120) { "عنوان الحصة يجب أن يكون بين 3 و120 حرفاً." }
        val payload = buildMap<String, Any> {
            put("title", cleanTitle)
            put("levelId", levelId)
            put("subjectId", subjectId)
            put("subjectName", subjectName)
            put("streamUrl", streamUrl.trim())
            if (startsAtMillis != null) put("startsAtMillis", startsAtMillis)
        }
        val data = social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/live-sessions",
            payloadJson = social.gson.toJson(payload),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
        LiveSessionItem(
            id = data.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            title = data.get("title")?.takeIf { !it.isJsonNull }?.asString ?: cleanTitle,
            teacherUid = data.get("teacherUid")?.takeIf { !it.isJsonNull }?.asString ?: uid,
            status = data.get("status")?.takeIf { !it.isJsonNull }?.asString ?: LiveSessionStatus.SCHEDULED.wireValue,
            subject = data.get("subject")?.takeIf { !it.isJsonNull }?.asString ?: subjectName,
            levelId = data.get("levelId")?.takeIf { !it.isJsonNull }?.asString ?: levelId,
            subjectId = data.get("subjectId")?.takeIf { !it.isJsonNull }?.asString ?: subjectId,
            streamUrl = data.get("streamUrl")?.takeIf { !it.isJsonNull }?.asString ?: streamUrl.trim(),
            startsAtMillis = data.get("startsAtMillis")?.takeIf { !it.isJsonNull }?.asLong ?: startsAtMillis,
            teacherName = data.get("teacherName")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        )
    }

    override suspend fun updateLiveSessionStatus(
        sessionId: String,
        currentStatus: LiveSessionStatus,
        nextStatus: LiveSessionStatus
    ): Result<LiveSessionItem> = runCatching {
        val uid = social.currentUid().orEmpty()
        require(uid.isNotBlank()) { "يجب تسجيل الدخول أولاً." }
        require(AcademyRules.isValidTransition(currentStatus, nextStatus)) {
            "انتقال حالة البث غير مسموح به."
        }
        val data = social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/live-sessions/status",
            payloadJson = social.gson.toJson(
                mapOf(
                    "sessionId" to sessionId,
                    "nextStatus" to nextStatus.wireValue
                )
            ),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
        LiveSessionItem(
            id = data.get("id")?.takeIf { !it.isJsonNull }?.asString ?: sessionId,
            title = data.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            teacherUid = data.get("teacherUid")?.takeIf { !it.isJsonNull }?.asString ?: uid,
            status = data.get("status")?.takeIf { !it.isJsonNull }?.asString ?: nextStatus.wireValue,
            subject = data.get("subject")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            levelId = data.get("levelId")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            subjectId = data.get("subjectId")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            streamUrl = data.get("streamUrl")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            startsAtMillis = data.get("startsAtMillis")?.takeIf { !it.isJsonNull }?.asLong,
            teacherName = data.get("teacherName")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        )
    }
}

internal class ApiBackedTeacherVideosRepository(
    private val social: SocialAcademyRepository
) : TeacherVideosRepository {
    override fun observeTeacherVideos(
        teacherUid: String,
        includePendingForOwner: Boolean
    ): Flow<Result<List<TeacherVideoItem>>> = callbackFlow {
        if (!InputSanitizer.isSafeDocumentId(teacherUid)) {
            trySend(Result.failure(IllegalArgumentException("معرّف الأستاذ غير صالح.")))
            close()
            return@callbackFlow
        }
        val base = social.firestoreDb.collection("teacherContent")
            .whereEqualTo("ownerUid", teacherUid)
        val query = if (includePendingForOwner) {
            base.limit(50)
        } else {
            base.whereEqualTo("published", true).limit(50)
        }
        val reg = query.addSnapshotListener { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.LIST, "teacherContent")
                trySend(Result.failure(err))
            } else if (snap != null) {
                val items = snap.documents.map { doc ->
                    val isPublished = doc.getBoolean("published") == true
                    TeacherVideoItem(
                        id = doc.id,
                        teacherUid = doc.getString("ownerUid").orEmpty(),
                        title = doc.getString("title").orEmpty(),
                        description = doc.getString("summary").orEmpty(),
                        sourceUrl = doc.getString("mediaUrl").orEmpty(),
                        origin = TeacherVideoOrigin.UPLOAD.wireValue,
                        state = if (isPublished) TeacherVideoState.SAVED.wireValue else TeacherVideoState.PENDING_DECISION.wireValue,
                        liveSessionId = null,
                        levelId = doc.getString("levelId").orEmpty(),
                        subjectId = doc.getString("subjectNodeId").orEmpty(),
                        createdAtMillis = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.toDate()?.time ?: 0L
                    )
                }.sortedByDescending { it.createdAtMillis }
                trySend(Result.success(items))
            }
        }
        awaitClose { reg.remove() }
    }

    override suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem> = runCatching {
        val uid = social.currentUid().orEmpty()
        require(uid.isNotBlank()) { "يجب تسجيل الدخول أولاً." }
        val data = social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/videos/decision",
            payloadJson = social.gson.toJson(
                mapOf(
                    "videoId" to videoId,
                    "saveToPage" to saveToPage
                )
            ),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
        val fallbackState = if (saveToPage) TeacherVideoState.SAVED.wireValue else TeacherVideoState.REMOVED.wireValue
        TeacherVideoItem(
            id = data.get("id")?.takeIf { !it.isJsonNull }?.asString ?: videoId,
            teacherUid = data.get("teacherUid")?.takeIf { !it.isJsonNull }?.asString ?: uid,
            title = data.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            description = data.get("description")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            sourceUrl = data.get("sourceUrl")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            origin = data.get("origin")?.takeIf { !it.isJsonNull }?.asString ?: TeacherVideoOrigin.UPLOAD.wireValue,
            state = data.get("state")?.takeIf { !it.isJsonNull }?.asString ?: fallbackState,
            liveSessionId = data.get("liveSessionId")?.takeIf { !it.isJsonNull }?.asString,
            levelId = data.get("levelId")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            subjectId = data.get("subjectId")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            createdAtMillis = data.get("createdAtMillis")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
        )
    }

    override suspend fun publishRecordedVideo(
        title: String,
        description: String,
        sourceUrl: String,
        levelId: String,
        subjectId: String
    ): Result<TeacherVideoItem> = runCatching {
        val uid = social.currentUid().orEmpty()
        require(uid.isNotBlank()) { "يجب تسجيل الدخول أولاً." }
        val data = social.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/videos",
            payloadJson = social.gson.toJson(
                mapOf(
                    "title" to title.trim(),
                    "description" to description.trim(),
                    "sourceUrl" to sourceUrl.trim(),
                    "levelId" to levelId,
                    "subjectId" to subjectId
                )
            ),
            fetchToken = { force -> social.fetchIdToken(force) }
        )
        TeacherVideoItem(
            id = data.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            teacherUid = data.get("teacherUid")?.takeIf { !it.isJsonNull }?.asString ?: uid,
            title = data.get("title")?.takeIf { !it.isJsonNull }?.asString ?: title.trim(),
            description = data.get("description")?.takeIf { !it.isJsonNull }?.asString ?: description.trim(),
            sourceUrl = data.get("sourceUrl")?.takeIf { !it.isJsonNull }?.asString ?: sourceUrl.trim(),
            origin = data.get("origin")?.takeIf { !it.isJsonNull }?.asString ?: TeacherVideoOrigin.UPLOAD.wireValue,
            state = data.get("state")?.takeIf { !it.isJsonNull }?.asString ?: TeacherVideoState.SAVED.wireValue,
            liveSessionId = data.get("liveSessionId")?.takeIf { !it.isJsonNull }?.asString,
            levelId = data.get("levelId")?.takeIf { !it.isJsonNull }?.asString ?: levelId,
            subjectId = data.get("subjectId")?.takeIf { !it.isJsonNull }?.asString ?: subjectId,
            createdAtMillis = data.get("createdAtMillis")?.takeIf { !it.isJsonNull }?.asLong ?: System.currentTimeMillis()
        )
    }
}

internal class ApiBackedReactionsRepository(
    private val social: SocialAcademyRepository? = null
) : ReactionsRepository {
    override fun observeReactions(targetId: String, currentUid: String?): Flow<Result<ReactionSummary>> = callbackFlow {
        val db = social?.firestoreDb
        val reg = if (db != null) {
            runCatching {
                db.collection("reactions")
                    .document(targetId)
                    .addSnapshotListener { snap, err ->
                    if (err != null) {
                        trySend(Result.success(ReactionSummary(targetId = targetId)))
                    } else if (snap != null && snap.exists()) {
                        val rawCounts = snap.get("counts") as? Map<String, Any> ?: emptyMap()
                        val counts = mutableMapOf<ReactionType, Int>()
                        for ((k, v) in rawCounts) {
                            val type = ReactionType.fromWire(k)
                            val cnt = (v as? Number)?.toInt() ?: 0
                            if (type != null) counts[type] = cnt
                        }
                        val userReactions = (snap.get("userReactions") as? Map<*, *>)?.mapKeys { it.key.toString() }?.mapValues { it.value.toString() } ?: emptyMap()
                        val myReact = currentUid?.let { userReactions[it] }?.let { r ->
                            ReactionType.fromWire(r)
                        }
                        trySend(Result.success(ReactionSummary(targetId = targetId, counts = counts, userReaction = myReact)))
                    } else {
                        trySend(Result.success(ReactionSummary(targetId = targetId)))
                    }
                }
            }.getOrNull()
        } else {
            null
        }
        trySend(Result.success(ReactionSummary(targetId = targetId)))
        awaitClose { reg?.remove() }
    }

    override suspend fun toggleReaction(
        targetId: String,
        targetType: String,
        currentUserReaction: ReactionType?,
        selectedReaction: ReactionType
    ): Result<ReactionSummary> = runCatching {
        val repo = social ?: error("التفاعل غير متاح في المعاينة المحلية.")
        val uid = repo.currentUid().orEmpty()
        require(uid.isNotBlank()) { "يجب تسجيل الدخول للتفاعل." }
        val data = repo.imiApi.postWithTokenRefresh(
            path = "/api/v1/academy/reactions",
            payloadJson = repo.gson.toJson(
                mapOf(
                    "targetId" to targetId,
                    "targetType" to targetType,
                    "selectedReaction" to selectedReaction.wireValue
                )
            ),
            fetchToken = { force -> repo.fetchIdToken(force) }
        )
        val countsObj = data.get("counts")?.takeIf { it.isJsonObject }?.asJsonObject
        val counts = mutableMapOf<ReactionType, Int>()
        countsObj?.entrySet()?.forEach { (k, v) ->
            val type = ReactionType.fromWire(k)
            val cnt = runCatching { v.asInt }.getOrDefault(0)
            if (type != null && cnt > 0) counts[type] = cnt
        }
        val myReact = data.get("userReaction")?.takeIf { !it.isJsonNull }?.asString?.let(ReactionType::fromWire)
        ReactionSummary(
            targetId = data.get("targetId")?.takeIf { !it.isJsonNull }?.asString ?: targetId,
            counts = counts,
            userReaction = myReact
        )
    }
}
