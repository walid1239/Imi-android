package com.walid.chat.data.repository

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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

enum class PreviewUserMode(val labelAr: String, val role: String, val uid: String) {
    WITH_TEACHER_PAGE("حساب بصفحة أستاذ", "teacher", "preview-teacher-1"),
    NEW_USER("حساب بلا صفحة أستاذ", "student", "preview-user-new")
}

/**
 * Debug / Compose-@Preview in-memory state holder so the user can inspect all Academy screens
 * interactively before full backend live/video endpoints and published curriculum nodes go live.
 * Disabled by default in normal app flow and never shown in Release builds (`BuildConfig.DEBUG == false`).
 */
internal class PreviewAcademySession(
    initialMode: PreviewUserMode = PreviewUserMode.WITH_TEACHER_PAGE
) {
    private val modeFlow = MutableStateFlow(initialMode)
    val currentMode: PreviewUserMode get() = modeFlow.value

    private val nodesFlow = MutableStateFlow(
        listOf(
            CurriculumNode(id = "primary", parentId = null, type = "level", nameAr = "التعليم الابتدائي", nameFr = "Enseignement primaire", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "middle", parentId = null, type = "level", nameAr = "التعليم الإعدادي", nameFr = "Enseignement collégial", order = 2, status = "published", needsReview = false),
            CurriculumNode(id = "high", parentId = null, type = "level", nameAr = "التعليم الثانوي التأهيلي", nameFr = "Enseignement qualifiant", order = 3, status = "published", needsReview = false),

            CurriculumNode(id = "high-exp", parentId = "high", type = "track", nameAr = "مسلك العلوم التجريبية", nameFr = "Sciences expérimentales", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "high-math", parentId = "high", type = "track", nameAr = "مسلك العلوم الرياضية", nameFr = "Sciences mathématiques", order = 2, status = "published", needsReview = false),
            CurriculumNode(id = "high-lit", parentId = "high", type = "track", nameAr = "الآداب والعلوم الإنسانية", nameFr = "Lettres et sciences humaines", order = 3, status = "published", needsReview = false),

            CurriculumNode(id = "high-exp-math", parentId = "high-exp", type = "subject", nameAr = "الرياضيات", nameFr = "Mathématiques", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "high-exp-physics", parentId = "high-exp", type = "subject", nameAr = "الفيزياء والكيمياء", nameFr = "Physique et chimie", order = 2, status = "published", needsReview = false),
            CurriculumNode(id = "high-exp-svt", parentId = "high-exp", type = "subject", nameAr = "علوم الحياة والأرض", nameFr = "SVT", order = 3, status = "published", needsReview = false),

            CurriculumNode(id = "lesson-limits", parentId = "high-exp-math", type = "lesson", nameAr = "النهايات والاتصال", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "lesson-deriv", parentId = "high-exp-math", type = "lesson", nameAr = "الاشتقاق ودراسة الدوال", order = 2, status = "published", needsReview = false),
            CurriculumNode(id = "lesson-suites", parentId = "high-exp-math", type = "lesson", nameAr = "المتتاليات العددية", order = 3, status = "published", needsReview = false)
        )
    )

    private val teachersFlow = MutableStateFlow(
        listOf(
            TeacherProfileItem(
                uid = "preview-teacher-1",
                displayName = "الأستاذ طارق العلمي",
                headline = "أستاذ الرياضيات والفيزياء — الثانوي",
                subjects = listOf("الرياضيات", "الفيزياء والكيمياء"),
                bio = "دروس مباشرة ومبسطة وتمارين نموذجية للامتحان الوطني داخل المنصة.",
                published = true
            )
        )
    )

    private val livesFlow = MutableStateFlow(
        listOf(
            LiveSessionItem(
                id = "preview-live-now",
                title = "بث مباشر: مراجعة شاملة للنهايات والاتصال",
                teacherUid = "preview-teacher-1",
                teacherName = "الأستاذ طارق العلمي",
                status = LiveSessionStatus.LIVE.wireValue,
                subject = "الرياضيات",
                levelId = "high",
                subjectId = "high-exp-math",
                streamUrl = "",
                startsAtMillis = null
            ),
            LiveSessionItem(
                id = "preview-live-upcoming",
                title = "حصة قادمة: تمارين المتتاليات العددية",
                teacherUid = "preview-teacher-1",
                teacherName = "الأستاذ طارق العلمي",
                status = LiveSessionStatus.SCHEDULED.wireValue,
                subject = "الرياضيات",
                levelId = "high",
                subjectId = "high-exp-math",
                streamUrl = "",
                startsAtMillis = System.currentTimeMillis() + 7_200_000L
            )
        )
    )

    private val videosFlow = MutableStateFlow(
        listOf(
            TeacherVideoItem(
                id = "preview-vid-saved-1",
                teacherUid = "preview-teacher-1",
                title = "ملخص قواعد الاشتقاق مع أمثلة تطبيقية",
                description = "فيديو مسجل يشرح قواعد الاشتقاق الأساسية خطوة بخطوة.",
                sourceUrl = "https://cdn.imi.academy/lessons/deriv.mp4",
                origin = TeacherVideoOrigin.UPLOAD.wireValue,
                state = TeacherVideoState.SAVED.wireValue,
                levelId = "high",
                subjectId = "high-exp-math",
                createdAtMillis = System.currentTimeMillis() - 86_400_000L
            ),
            TeacherVideoItem(
                id = "preview-vid-pending-1",
                teacherUid = "preview-teacher-1",
                title = "تسجيل البث السابق: حلول تمارين الدوال",
                description = "بث مباشر منتهٍ بانتظار قرار الحفظ أو الإزالة.",
                sourceUrl = "https://cdn.imi.academy/recordings/live-functions.mp4",
                origin = TeacherVideoOrigin.LIVE.wireValue,
                state = TeacherVideoState.PENDING_DECISION.wireValue,
                liveSessionId = "preview-ended-1",
                levelId = "high",
                subjectId = "high-exp-math",
                createdAtMillis = System.currentTimeMillis() - 3_600_000L
            )
        )
    )

    private val reactionsFlow = MutableStateFlow(
        mapOf(
            "preview-vid-saved-1" to ReactionSummary(
                targetId = "preview-vid-saved-1",
                counts = mapOf(
                    ReactionType.LIKE to 14,
                    ReactionType.HEART to 9,
                    ReactionType.USEFUL to 21,
                    ReactionType.QUESTION to 2
                ),
                userReaction = ReactionType.USEFUL
            ),
            "preview-live-now" to ReactionSummary(
                targetId = "preview-live-now",
                counts = mapOf(
                    ReactionType.LIKE to 8,
                    ReactionType.HEART to 6,
                    ReactionType.USEFUL to 11
                ),
                userReaction = null
            )
        )
    )

    fun setMode(mode: PreviewUserMode) {
        modeFlow.value = mode
    }

    fun repositories(): AcademyRepositories = AcademyRepositories(
        levelsRepository = object : LevelsRepository {
            override fun observePublishedNodes(): Flow<Result<List<CurriculumNode>>> =
                nodesFlow.map { Result.success(AcademyHierarchy.publishedOnly(it)) }
        },
        liveSessionsRepository = object : LiveSessionsRepository {
            override fun observeLiveSessions(): Flow<Result<List<LiveSessionItem>>> =
                livesFlow.map { Result.success(it) }

            override fun observePublishedTeachers(): Flow<Result<List<TeacherProfileItem>>> =
                teachersFlow.map { Result.success(it) }

            override fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>> =
                MutableStateFlow(Result.success(null))

            override suspend fun loadCurrentUserProfile(): Result<UserProfileData> {
                val active = modeFlow.value
                return Result.success(
                    UserProfileData(
                        uid = active.uid,
                        displayName = active.labelAr,
                        role = active.role,
                        isTeacher = active.role == "teacher"
                    )
                )
            }

            override suspend fun saveTeacherPage(
                displayName: String,
                photoUrl: String?,
                coverUrl: String?,
                bio: String,
                subjectIds: List<String>,
                levelIds: List<String>
            ): Result<TeacherProfileItem> {
                val uid = modeFlow.value.uid
                val profile = TeacherProfileItem(
                    uid = uid,
                    displayName = displayName.trim(),
                    headline = "أستاذ في الأكاديمية",
                    subjects = subjectIds,
                    bio = bio.trim(),
                    photoUrl = photoUrl?.trim()?.takeIf { it.isNotBlank() },
                    coverUrl = coverUrl?.trim()?.takeIf { it.isNotBlank() },
                    published = true
                )
                teachersFlow.value = listOf(profile) + teachersFlow.value.filterNot { it.uid == uid }
                return Result.success(profile)
            }

            override suspend fun createLiveSession(
                title: String,
                levelId: String,
                subjectId: String,
                subjectName: String,
                streamUrl: String,
                startsAtMillis: Long?
            ): Result<LiveSessionItem> {
                val cleanUrl = streamUrl.trim()
                if (cleanUrl.isNotEmpty() && !AcademyUrlHelper.isValidHttpsMediaUrl(cleanUrl)) {
                    return Result.failure(IllegalArgumentException("لا يُسمح بربط روابط يوتيوب؛ استخدم رابطاً مباشراً أو اترك الحقل فارغاً."))
                }
                val uid = modeFlow.value.uid
                val teacherName = teachersFlow.value.firstOrNull { it.uid == uid }?.displayName ?: "أستاذ IMI"
                val item = LiveSessionItem(
                    id = "preview-live-${livesFlow.value.size + 1}",
                    title = title.trim(),
                    teacherUid = uid,
                    teacherName = teacherName,
                    status = LiveSessionStatus.SCHEDULED.wireValue,
                    subject = subjectName.trim().ifBlank { "الأكاديمية" },
                    levelId = levelId,
                    subjectId = subjectId,
                    streamUrl = cleanUrl,
                    startsAtMillis = startsAtMillis
                )
                livesFlow.value = listOf(item) + livesFlow.value
                return Result.success(item)
            }

            override suspend fun updateLiveSessionStatus(
                sessionId: String,
                currentStatus: LiveSessionStatus,
                nextStatus: LiveSessionStatus
            ): Result<LiveSessionItem> {
                if (!AcademyRules.isValidTransition(currentStatus, nextStatus)) {
                    return Result.failure(IllegalArgumentException("انتقال حالة غير صالح."))
                }
                val updated = livesFlow.value.firstOrNull { it.id == sessionId }
                    ?.copy(status = nextStatus.wireValue)
                    ?: return Result.failure(IllegalStateException("البث غير موجود."))
                livesFlow.value = livesFlow.value.map { if (it.id == sessionId) updated else it }
                if (nextStatus == LiveSessionStatus.ENDED) {
                    val autoVideo = TeacherVideoItem(
                        id = "preview-auto-$sessionId",
                        teacherUid = updated.teacherUid,
                        title = updated.title,
                        description = "تحوّل تلقائياً من البث المنتهي وبانتظار قرارك.",
                        sourceUrl = updated.streamUrl,
                        origin = TeacherVideoOrigin.LIVE.wireValue,
                        state = TeacherVideoState.PENDING_DECISION.wireValue,
                        liveSessionId = updated.id,
                        levelId = updated.levelId,
                        subjectId = updated.subjectId,
                        createdAtMillis = System.currentTimeMillis()
                    )
                    videosFlow.value = listOf(autoVideo) + videosFlow.value
                }
                return Result.success(updated)
            }
        },
        teacherVideosRepository = object : TeacherVideosRepository {
            override fun observeTeacherVideos(
                teacherUid: String,
                includePendingForOwner: Boolean
            ): Flow<Result<List<TeacherVideoItem>>> = videosFlow.map { all ->
                val filtered = all.filter { video ->
                    video.teacherUid == teacherUid &&
                        if (includePendingForOwner) video.state != TeacherVideoState.REMOVED.wireValue
                        else video.state == TeacherVideoState.SAVED.wireValue
                }
                Result.success(filtered)
            }

            override suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem> {
                val nextState = if (saveToPage) TeacherVideoState.SAVED.wireValue else TeacherVideoState.REMOVED.wireValue
                val updated = videosFlow.value.firstOrNull { it.id == videoId }
                    ?.copy(state = nextState)
                    ?: return Result.failure(IllegalStateException("الفيديو غير موجود."))
                videosFlow.value = videosFlow.value.map { if (it.id == videoId) updated else it }
                return Result.success(updated)
            }

            override suspend fun publishRecordedVideo(
                title: String,
                description: String,
                sourceUrl: String,
                levelId: String,
                subjectId: String
            ): Result<TeacherVideoItem> {
                val item = TeacherVideoItem(
                    id = "preview-upload-${videosFlow.value.size + 1}",
                    teacherUid = modeFlow.value.uid,
                    title = title.trim(),
                    description = description.trim(),
                    sourceUrl = sourceUrl.trim(),
                    origin = TeacherVideoOrigin.UPLOAD.wireValue,
                    state = TeacherVideoState.SAVED.wireValue,
                    levelId = levelId,
                    subjectId = subjectId,
                    createdAtMillis = System.currentTimeMillis()
                )
                videosFlow.value = listOf(item) + videosFlow.value
                return Result.success(item)
            }
        },
        reactionsRepository = object : ReactionsRepository {
            override fun observeReactions(targetId: String, currentUid: String?): Flow<Result<ReactionSummary>> =
                reactionsFlow.map { map -> Result.success(map[targetId] ?: ReactionSummary(targetId)) }

            override suspend fun toggleReaction(
                targetId: String,
                targetType: String,
                currentUserReaction: ReactionType?,
                selectedReaction: ReactionType
            ): Result<ReactionSummary> {
                val current = reactionsFlow.value[targetId] ?: ReactionSummary(targetId)
                val counts = current.counts.toMutableMap()
                current.userReaction?.let { prev ->
                    val nextCount = (counts[prev] ?: 1) - 1
                    if (nextCount <= 0) counts.remove(prev) else counts[prev] = nextCount
                }
                val nextUserReaction = if (current.userReaction == selectedReaction) null else selectedReaction
                if (nextUserReaction != null) {
                    counts[nextUserReaction] = (counts[nextUserReaction] ?: 0) + 1
                }
                val updated = ReactionSummary(targetId = targetId, counts = counts, userReaction = nextUserReaction)
                reactionsFlow.value = reactionsFlow.value + (targetId to updated)
                return Result.success(updated)
            }
        },
        socialRepository = null
    )
}
