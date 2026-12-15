package com.walid.chat.data.repository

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
                reactionsRepository = ApiBackedReactionsRepository(),
                socialRepository = socialRepository
            )
        }
    }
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
    ): Result<LiveSessionItem> = Result.failure(
        UnsupportedOperationException("إنشاء البث المباشر غير متاح حالياً لعدم توفر مسار الخادم في /api/v1.")
    )

    override suspend fun updateLiveSessionStatus(
        sessionId: String,
        currentStatus: LiveSessionStatus,
        nextStatus: LiveSessionStatus
    ): Result<LiveSessionItem> = Result.failure(
        UnsupportedOperationException("إدارة حالة البث المباشر غير متاحة حالياً لعدم توفر مسار الخادم في /api/v1.")
    )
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

    override suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem> =
        Result.failure(
            UnsupportedOperationException("حفظ أو إزالة تسجيلات البث غير متاح حالياً لعدم توفر مسار الخادم في /api/v1.")
        )

    override suspend fun publishRecordedVideo(
        title: String,
        description: String,
        sourceUrl: String,
        levelId: String,
        subjectId: String
    ): Result<TeacherVideoItem> = Result.failure(
        UnsupportedOperationException("نشر الفيديوهات المسجلة غير متاح حالياً لعدم توفر مسار الخادم في /api/v1.")
    )
}

internal class ApiBackedReactionsRepository : ReactionsRepository {
    override fun observeReactions(targetId: String, currentUid: String?): Flow<Result<ReactionSummary>> =
        callbackFlow {
            trySend(Result.success(ReactionSummary(targetId = targetId)))
            close()
        }

    override suspend fun toggleReaction(
        targetId: String,
        targetType: String,
        currentUserReaction: ReactionType?,
        selectedReaction: ReactionType
    ): Result<ReactionSummary> = Result.failure(
        UnsupportedOperationException("التفاعلات غير متاحة حالياً لعدم توفر مسار الخادم في /api/v1.")
    )
}
