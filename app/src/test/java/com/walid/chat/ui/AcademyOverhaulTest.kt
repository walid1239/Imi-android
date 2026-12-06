package com.walid.chat.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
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
import com.walid.chat.data.repository.AcademyHierarchy
import com.walid.chat.data.repository.AcademyRepositories
import com.walid.chat.data.repository.AcademyRules
import com.walid.chat.data.repository.LevelsRepository
import com.walid.chat.data.repository.LiveBroadcastGate
import com.walid.chat.data.repository.LiveSessionsRepository
import com.walid.chat.data.repository.ReactionsRepository
import com.walid.chat.data.repository.TeacherVideosRepository
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AcademyOverhaulTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun hierarchyFiltersOutHiddenAndNeedsReviewNodesStrictly() {
        val mixedNodes = listOf(
            CurriculumNode(id = "high", parentId = null, type = "level", nameAr = "الثانوي", order = 3, status = "published", needsReview = false),
            CurriculumNode(id = "primary", parentId = null, type = "level", nameAr = "الابتدائي", order = 1, status = "hidden", needsReview = true),
            CurriculumNode(id = "high-sci", parentId = "high", type = "track", nameAr = "العلوم التجريبية", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "high-draft", parentId = "high", type = "track", nameAr = "مسار مخفي", order = 2, status = "published", needsReview = true),
            CurriculumNode(id = "high-math", parentId = "high-sci", type = "subject", nameAr = "الرياضيات", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "unit-hidden", parentId = "high-math", type = "unit", nameAr = "محاور البرنامج", order = 1, status = "hidden", needsReview = true)
        )

        val root = AcademyHierarchy.rootLevels(mixedNodes)
        assertEquals(listOf("high"), root.map { it.id })

        val tracks = AcademyHierarchy.childrenFor(mixedNodes, "high")
        assertEquals(listOf("high-sci"), tracks.map { it.id })

        val subjects = AcademyHierarchy.childrenFor(mixedNodes, "high-sci")
        assertEquals(listOf("high-math"), subjects.map { it.id })

        val lessons = AcademyHierarchy.lessonTitlesFor(mixedNodes, "high-math")
        assertTrue(lessons.isEmpty())
    }

    @Test
    fun allHiddenCurriculumShowsExplicitEmptyStateWithoutMockData() {
        val hiddenOnly = listOf(
            CurriculumNode(id = "primary", parentId = null, type = "level", nameAr = "التعليم الابتدائي", status = "hidden", needsReview = true),
            CurriculumNode(id = "high", parentId = null, type = "level", nameAr = "الثانوي", status = "hidden", needsReview = false)
        )
        val fakes = FakeAcademyBundle(initialNodes = hiddenOnly)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(
                        repositories = fakes.repositories,
                        currentUid = "student-1",
                        isOnline = true
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("academy_levels_screen")
            .performScrollToNode(hasTestTag("academy_empty_levels"))
        composeRule.onNodeWithTag("academy_empty_levels").assertIsDisplayed()
        composeRule.onNodeWithText("لم تُنشر بعد").assertIsDisplayed()
        composeRule.onNodeWithText("التعليم الابتدائي").assertDoesNotExist()
    }

    @Test
    fun curriculumHierarchyDrillDownOpensLessonPreparingScreenWithBreadcrumbsAndBack() {
        val nodes = listOf(
            CurriculumNode(id = "high", parentId = null, type = "level", nameAr = "التعليم الثانوي", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "high-sci", parentId = "high", type = "track", nameAr = "العلوم التجريبية", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "high-sci-math", parentId = "high-sci", type = "subject", nameAr = "الرياضيات", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "lesson-1", parentId = "high-sci-math", type = "lesson", nameAr = "النهايات والاتصال", order = 1, status = "published", needsReview = false)
        )
        val fakes = FakeAcademyBundle(initialNodes = nodes)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(
                        repositories = fakes.repositories,
                        currentUid = "student-1",
                        isOnline = true
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("academy_levels_screen")
            .performScrollToNode(hasTestTag("level_card_high"))
        composeRule.onNodeWithTag("level_card_high").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("academy_children_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_breadcrumb_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("hierarchy_child_card_high-sci").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("hierarchy_child_card_high-sci-math").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("academy_lessons_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("lesson_title_lesson-1").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("lesson_preparing_screen").assertIsDisplayed()
        composeRule.onNodeWithText("المحتوى قيد الإعداد").assertIsDisplayed()
        composeRule.onAllNodesWithText("النهايات والاتصال").onFirst().assertIsDisplayed()

        composeRule.onNodeWithTag("lesson_preparing_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_lessons_screen").assertIsDisplayed()
    }

    @Test
    fun studentRoleSeesTeacherApplicationCtaAndNoFakeLiveButtons() {
        assertEquals(
            LiveBroadcastGate.NeedsTeacherPage,
            AcademyRules.evaluateBroadcastGate(null)
        )
        assertEquals(
            LiveBroadcastGate.Allowed,
            AcademyRules.evaluateBroadcastGate(
                TeacherProfileItem(uid = "t1", displayName = "الأستاذ طارق", bio = "نبذة", published = true)
            )
        )

        val bundle = FakeAcademyBundle(userRole = "student")
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(repositories = bundle.repositories, currentUid = "s1")
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_tab_teachers").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("academy_teacher_apply_button").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_start_live_button").assertDoesNotExist()
        composeRule.onNodeWithTag("academy_create_teacher_page_button").assertDoesNotExist()
    }

    @Test
    fun approvedTeacherWithoutPageCreatesProfileWithPublishedNodesAndAgreements() {
        val nodes = listOf(
            CurriculumNode(id = "lvl-high", parentId = null, type = "level", nameAr = "الثانوي", order = 1, status = "published", needsReview = false),
            CurriculumNode(id = "subj-phy", parentId = "lvl-high", type = "subject", nameAr = "الفيزياء", order = 1, status = "published", needsReview = false)
        )
        val teacherBundle = FakeAcademyBundle(
            userRole = "teacher",
            userDisplayName = "الأستاذ طارق",
            initialNodes = nodes,
            initialTeachers = emptyList()
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(repositories = teacherBundle.repositories, currentUid = "teacher-1")
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_tab_teachers").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_create_teacher_page_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("create_teacher_page_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_page_account_name_card").assertIsDisplayed()

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_bio_input"))
        composeRule.onNodeWithTag("teacher_page_bio_input")
            .performTextInput("أستاذ الفيزياء والكيمياء للثانوي بخبرة عشر سنوات في التدريس")

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_subject_chip_subj-phy"))
        composeRule.onNodeWithTag("teacher_page_subject_chip_subj-phy").performClick()

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_level_chip_lvl-high"))
        composeRule.onNodeWithTag("teacher_page_level_chip_lvl-high").performClick()

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_content_agreement"))
        composeRule.onNodeWithTag("teacher_page_content_agreement").performClick()
        composeRule.onNodeWithTag("teacher_page_safety_agreement").performClick()

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_submit_button"))
        composeRule.onNodeWithTag("teacher_page_submit_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("teacher_profile_screen").assertIsDisplayed()
        assertEquals(1, teacherBundle.teachersFlow.value.size)
        assertEquals("الأستاذ طارق", teacherBundle.teachersFlow.value.first().displayName)
    }

    @Test
    fun liveLifecycleRulesRejectInvalidTransitions() {
        assertTrue(AcademyRules.isValidTransition(LiveSessionStatus.SCHEDULED, LiveSessionStatus.LIVE))
        assertTrue(AcademyRules.isValidTransition(LiveSessionStatus.LIVE, LiveSessionStatus.ENDED))
        assertFalse(AcademyRules.isValidTransition(LiveSessionStatus.ENDED, LiveSessionStatus.LIVE))
    }

    @Test
    fun studentWatchScreenDisplaysLiveStreamAndReadOnlyReactions() {
        val liveSession = LiveSessionItem(
            id = "live-watch-1",
            title = "الميكانيك المباشر",
            teacherUid = "teacher-1",
            teacherName = "الأستاذ طارق",
            status = LiveSessionStatus.LIVE.wireValue,
            subject = "الفيزياء",
            streamUrl = "https://cdn.imi.academy/live/stream.mp4"
        )
        val bundle = FakeAcademyBundle(
            userRole = "student",
            initialLives = listOf(liveSession),
            initialReactions = mapOf(
                "live-watch-1" to ReactionSummary(
                    targetId = "live-watch-1",
                    counts = mapOf(ReactionType.QUESTION to 2)
                )
            )
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(
                        repositories = bundle.repositories,
                        currentUid = "student-1",
                        initialRoute = AcademyRoute.LiveWatch("live-watch-1")
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("live_watch_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("live_watch_screen")
            .performScrollToNode(hasTestTag("live_watch_open_url_button"))
        composeRule.onNodeWithTag("live_watch_open_url_button").assertIsDisplayed()
        composeRule.onNodeWithTag("live_watch_screen")
            .performScrollToNode(hasTestTag("reaction_badge_live-watch-1_question"))
        composeRule.onNodeWithTag("reaction_badge_live-watch-1_question").assertIsDisplayed()
        composeRule.onNodeWithTag("reaction_btn_live-watch-1_question").assertDoesNotExist()
    }

    @Test
    fun teacherProfileShowsSavedVideosHidesPendingAndRendersReadOnlyReactions() {
        val teacherProfile = TeacherProfileItem(
            uid = "teacher-1",
            displayName = "الأستاذة سلمى",
            bio = "أستاذة علوم الحياة والأرض",
            subjects = listOf("علوم الحياة"),
            published = true
        )
        val savedVideo = TeacherVideoItem(
            id = "vid-1",
            teacherUid = "teacher-1",
            title = "شرح الانقسام الاختزالي",
            sourceUrl = "https://cdn.imi.academy/videos/cell.mp4",
            origin = TeacherVideoOrigin.UPLOAD.wireValue,
            state = TeacherVideoState.SAVED.wireValue
        )
        val pendingHiddenVideo = TeacherVideoItem(
            id = "vid-hidden",
            teacherUid = "teacher-1",
            title = "تسجيل غير محسوم",
            sourceUrl = "https://cdn.imi.academy/videos/draft.mp4",
            origin = TeacherVideoOrigin.LIVE.wireValue,
            state = TeacherVideoState.PENDING_DECISION.wireValue
        )
        val bundle = FakeAcademyBundle(
            userRole = "student",
            initialTeachers = listOf(teacherProfile),
            initialVideos = listOf(savedVideo, pendingHiddenVideo),
            initialReactions = mapOf(
                "vid-1" to ReactionSummary(
                    targetId = "vid-1",
                    counts = mapOf(ReactionType.LIKE to 4)
                )
            )
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(
                        repositories = bundle.repositories,
                        currentUid = "student-9",
                        initialRoute = AcademyRoute.TeacherProfile("teacher-1")
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("teacher_profile_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_profile_open_studio_button").assertDoesNotExist()
        composeRule.onNodeWithTag("teacher_profile_screen")
            .performScrollToNode(hasTestTag("teacher_tab_saved_videos"))
        composeRule.onNodeWithTag("teacher_tab_saved_videos").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_tab_upcoming_live").assertIsDisplayed()

        composeRule.onNodeWithTag("teacher_profile_screen")
            .performScrollToNode(hasTestTag("teacher_saved_video_vid-1"))
        composeRule.onNodeWithTag("teacher_saved_video_vid-1").assertIsDisplayed()
        composeRule.onNodeWithText("تسجيل غير محسوم").assertDoesNotExist()

        composeRule.onNodeWithTag("teacher_profile_screen")
            .performScrollToNode(hasTestTag("reaction_badge_vid-1_like"))
        composeRule.onNodeWithTag("reaction_badge_vid-1_like").assertIsDisplayed()
    }
}

private class FakeAcademyBundle(
    private val userRole: String = "student",
    private val userDisplayName: String = "مستخدم IMI",
    initialNodes: List<CurriculumNode> = emptyList(),
    initialTeachers: List<TeacherProfileItem> = emptyList(),
    initialLives: List<LiveSessionItem> = emptyList(),
    initialVideos: List<TeacherVideoItem> = emptyList(),
    initialReactions: Map<String, ReactionSummary> = emptyMap()
) {
    var failMutations: Boolean = false
    val nodesFlow = MutableStateFlow(initialNodes)
    val teachersFlow = MutableStateFlow(initialTeachers)
    val livesFlow = MutableStateFlow(initialLives)
    val videosFlow = MutableStateFlow(initialVideos)
    val reactionsFlow = MutableStateFlow(initialReactions)

    private val levelsRepo = object : LevelsRepository {
        override fun observePublishedNodes(): Flow<Result<List<CurriculumNode>>> =
            nodesFlow.map { nodes -> Result.success(AcademyHierarchy.publishedOnly(nodes)) }
    }

    private val liveRepo = object : LiveSessionsRepository {
        override fun observeLiveSessions(): Flow<Result<List<LiveSessionItem>>> =
            livesFlow.map { Result.success(it) }

        override fun observePublishedTeachers(): Flow<Result<List<TeacherProfileItem>>> =
            teachersFlow.map { Result.success(it) }

        override fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>> =
            MutableStateFlow(Result.success(null))

        override suspend fun loadCurrentUserProfile(): Result<UserProfileData> =
            Result.success(
                UserProfileData(
                    uid = "user",
                    displayName = userDisplayName,
                    role = userRole,
                    isTeacher = userRole == "teacher"
                )
            )

        override suspend fun saveTeacherPage(
            displayName: String,
            bio: String,
            subjectIds: List<String>,
            levelIds: List<String>,
            contentAgreement: Boolean,
            childSafetyAgreement: Boolean
        ): Result<TeacherProfileItem> {
            if (failMutations) return Result.failure(IllegalStateException("الخادم غير متاح"))
            require(contentAgreement && childSafetyAgreement) { "الموافقة مطلوبة" }
            val item = TeacherProfileItem(
                uid = "teacher-1",
                displayName = displayName.trim().ifBlank { userDisplayName },
                headline = "أستاذ معتمد",
                subjects = subjectIds,
                bio = bio.trim(),
                photoUrl = null,
                coverUrl = null,
                published = true
            )
            teachersFlow.value = listOf(item) + teachersFlow.value.filterNot { it.uid == item.uid }
            return Result.success(item)
        }

        override suspend fun createLiveSession(
            title: String,
            levelId: String,
            subjectId: String,
            subjectName: String,
            streamUrl: String,
            startsAtMillis: Long?
        ): Result<LiveSessionItem> =
            Result.failure(UnsupportedOperationException("غير متاح"))

        override suspend fun updateLiveSessionStatus(
            sessionId: String,
            currentStatus: LiveSessionStatus,
            nextStatus: LiveSessionStatus
        ): Result<LiveSessionItem> =
            Result.failure(UnsupportedOperationException("غير متاح"))
    }

    private val videosRepo = object : TeacherVideosRepository {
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

        override suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem> =
            Result.failure(UnsupportedOperationException("غير متاح"))

        override suspend fun publishRecordedVideo(
            title: String,
            description: String,
            sourceUrl: String,
            levelId: String,
            subjectId: String
        ): Result<TeacherVideoItem> =
            Result.failure(UnsupportedOperationException("غير متاح"))
    }

    private val reactionsRepo = object : ReactionsRepository {
        override fun observeReactions(targetId: String, currentUid: String?): Flow<Result<ReactionSummary>> =
            reactionsFlow.map { map -> Result.success(map[targetId] ?: ReactionSummary(targetId)) }

        override suspend fun toggleReaction(
            targetId: String,
            targetType: String,
            currentUserReaction: ReactionType?,
            selectedReaction: ReactionType
        ): Result<ReactionSummary> =
            Result.failure(UnsupportedOperationException("غير متاح"))
    }

    val repositories = AcademyRepositories(
        levelsRepository = levelsRepo,
        liveSessionsRepository = liveRepo,
        teacherVideosRepository = videosRepo,
        reactionsRepository = reactionsRepo,
        socialRepository = null
    )
}
