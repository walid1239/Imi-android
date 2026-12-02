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
import org.junit.Assert.assertNull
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

        // Screen 1: Levels
        composeRule.onNodeWithTag("academy_levels_screen")
            .performScrollToNode(hasTestTag("level_card_high"))
        composeRule.onNodeWithTag("level_card_high").performClick()
        composeRule.waitForIdle()

        // Screen 2: Tracks inside level
        composeRule.onNodeWithTag("academy_children_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_breadcrumb_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("hierarchy_child_card_high-sci").performClick()
        composeRule.waitForIdle()

        // Screen 2 -> Subject
        composeRule.onNodeWithTag("hierarchy_child_card_high-sci-math").performClick()
        composeRule.waitForIdle()

        // Screen 3: Lesson titles (title-only) -> tap -> "المحتوى قيد الإعداد"
        composeRule.onNodeWithTag("academy_lessons_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("lesson_title_lesson-1").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("lesson_preparing_screen").assertIsDisplayed()
        composeRule.onNodeWithText("المحتوى قيد الإعداد").assertIsDisplayed()
        composeRule.onAllNodesWithText("النهايات والاتصال").onFirst().assertIsDisplayed()

        // Back button returns to lesson titles list
        composeRule.onNodeWithTag("lesson_preparing_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_lessons_screen").assertIsDisplayed()
    }

    @Test
    fun broadcastRuleRequiresTeacherPageBeforeLiveStudio() {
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
        composeRule.onNodeWithTag("academy_tab_live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_start_live_button").assertDoesNotExist()
        composeRule.onNodeWithTag("academy_create_teacher_page_button").assertIsDisplayed()
    }

    @Test
    fun approvedTeacherWithoutPageIsForcedToCreatePageBeforeLiveStudio() {
        val teacherBundle = FakeAcademyBundle(userRole = "teacher", initialTeachers = emptyList())

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(repositories = teacherBundle.repositories, currentUid = "teacher-1")
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_tab_live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_create_teacher_page_button").performClick()
        composeRule.waitForIdle()

        // Mandatory "أنشئ صفحتك أولاً"
        composeRule.onNodeWithTag("create_teacher_page_screen").assertIsDisplayed()
        composeRule.onAllNodesWithText("أنشئ صفحتك أولاً").onFirst().assertIsDisplayed()

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_name_input"))
        composeRule.onNodeWithTag("teacher_page_name_input").performTextInput("الأستاذ طارق")

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_bio_input"))
        composeRule.onNodeWithTag("teacher_page_bio_input")
            .performTextInput("أستاذ الفيزياء والكيمياء للثانوي بخبرة عشر سنوات")

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_subjects_input"))
        composeRule.onNodeWithTag("teacher_page_subjects_input").performTextInput("الفيزياء")

        composeRule.onNodeWithTag("create_teacher_page_screen")
            .performScrollToNode(hasTestTag("teacher_page_submit_button"))
        composeRule.onNodeWithTag("teacher_page_submit_button").performClick()
        composeRule.waitForIdle()

        // Now redirected to Live Studio
        composeRule.onNodeWithTag("teacher_live_studio_screen").assertIsDisplayed()
    }

    @Test
    fun liveLifecycleTransitionsAndPostLiveDecisionHidesUndecidedVideosFromStudents() {
        assertTrue(AcademyRules.isValidTransition(LiveSessionStatus.SCHEDULED, LiveSessionStatus.LIVE))
        assertTrue(AcademyRules.isValidTransition(LiveSessionStatus.LIVE, LiveSessionStatus.ENDED))
        assertFalse(AcademyRules.isValidTransition(LiveSessionStatus.ENDED, LiveSessionStatus.LIVE))

        val teacherProfile = TeacherProfileItem(
            uid = "teacher-1",
            displayName = "الأستاذ طارق",
            bio = "أستاذ الرياضيات والفيزياء",
            subjects = listOf("الرياضيات"),
            published = true
        )
        val initialSession = LiveSessionItem(
            id = "live-1",
            title = "بث مراجعة الفيزياء",
            teacherUid = "teacher-1",
            teacherName = "الأستاذ طارق",
            status = LiveSessionStatus.SCHEDULED.wireValue,
            subject = "الفيزياء",
            streamUrl = "https://youtube.com/live/abcdefghijk"
        )
        val bundle = FakeAcademyBundle(
            userRole = "teacher",
            initialTeachers = listOf(teacherProfile),
            initialLives = listOf(initialSession)
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(
                        repositories = bundle.repositories,
                        currentUid = "teacher-1",
                        initialRoute = AcademyRoute.TeacherLiveStudio
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // scheduled -> live
        composeRule.onNodeWithTag("teacher_live_studio_screen")
            .performScrollToNode(hasTestTag("live_go_live_button_live-1"))
        composeRule.onNodeWithTag("live_go_live_button_live-1").performClick()
        composeRule.waitForIdle()
        assertEquals(LiveSessionStatus.LIVE.wireValue, bundle.livesFlow.value.first().status)

        // live -> ended (creates pendingDecision video automatically)
        composeRule.onNodeWithTag("teacher_live_studio_screen")
            .performScrollToNode(hasTestTag("live_end_button_live-1"))
        composeRule.onNodeWithTag("live_end_button_live-1").performClick()
        composeRule.waitForIdle()
        assertEquals(LiveSessionStatus.ENDED.wireValue, bundle.livesFlow.value.first().status)
        val pendingVideos = bundle.videosFlow.value
        assertEquals(1, pendingVideos.size)
        assertEquals(TeacherVideoState.PENDING_DECISION.wireValue, pendingVideos.first().state)
        assertEquals(TeacherVideoOrigin.LIVE.wireValue, pendingVideos.first().origin)

        // Hidden from students while pendingDecision
        assertTrue(AcademyRules.filterSavedVideosForAudience(pendingVideos).isEmpty())

        // Pending decision card appears
        val vidId = pendingVideos.first().id
        composeRule.onNodeWithTag("teacher_live_studio_screen")
            .performScrollToNode(hasTestTag("pending_decision_section"))
        composeRule.onNodeWithTag("pending_decision_section").assertIsDisplayed()

        composeRule.onNodeWithTag("teacher_live_studio_screen")
            .performScrollToNode(hasTestTag("video_remove_button_$vidId"))
        composeRule.onNodeWithTag("video_remove_button_$vidId").performClick()
        composeRule.waitForIdle()

        // Confirmation dialog required before removal
        composeRule.onNodeWithTag("video_remove_confirm_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("إلغاء").performClick()
        composeRule.waitForIdle()
        assertEquals(TeacherVideoState.PENDING_DECISION.wireValue, bundle.videosFlow.value.first().state)

        // Now save to page
        composeRule.onNodeWithTag("teacher_live_studio_screen")
            .performScrollToNode(hasTestTag("video_save_button_$vidId"))
        composeRule.onNodeWithTag("video_save_button_$vidId").performClick()
        composeRule.waitForIdle()
        assertEquals(TeacherVideoState.SAVED.wireValue, bundle.videosFlow.value.first().state)
        assertEquals(1, AcademyRules.filterSavedVideosForAudience(bundle.videosFlow.value).size)
    }

    @Test
    fun studentWatchScreenDisplaysLiveStreamAndSupportsReactions() {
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
            initialLives = listOf(liveSession)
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
            .performScrollToNode(hasTestTag("reaction_btn_live-watch-1_question"))
        composeRule.onNodeWithTag("reaction_btn_live-watch-1_question").performClick()
        composeRule.waitForIdle()
        assertEquals(ReactionType.QUESTION, bundle.reactionsFlow.value["live-watch-1"]?.userReaction)
    }

    @Test
    fun teacherProfileShowsTabsAndSingleToggleableReactionPerUserAndReportsErrorsHonestly() {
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
            sourceUrl = "https://youtu.be/12345678901",
            origin = TeacherVideoOrigin.UPLOAD.wireValue,
            state = TeacherVideoState.SAVED.wireValue
        )
        val pendingHiddenVideo = TeacherVideoItem(
            id = "vid-hidden",
            teacherUid = "teacher-1",
            title = "تسجيل غير محسوم",
            sourceUrl = "https://youtu.be/abcdefghijk",
            origin = TeacherVideoOrigin.LIVE.wireValue,
            state = TeacherVideoState.PENDING_DECISION.wireValue
        )
        val bundle = FakeAcademyBundle(
            userRole = "student",
            initialTeachers = listOf(teacherProfile),
            initialVideos = listOf(savedVideo, pendingHiddenVideo)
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
        composeRule.onNodeWithTag("teacher_profile_screen")
            .performScrollToNode(hasTestTag("teacher_tab_saved_videos"))
        composeRule.onNodeWithTag("teacher_tab_saved_videos").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_tab_upcoming_live").assertIsDisplayed()

        composeRule.onNodeWithTag("teacher_profile_screen")
            .performScrollToNode(hasTestTag("teacher_saved_video_vid-1"))
        composeRule.onNodeWithTag("teacher_saved_video_vid-1").assertIsDisplayed()
        composeRule.onNodeWithText("تسجيل غير محسوم").assertDoesNotExist()

        // Reaction: like -> count 1
        composeRule.onNodeWithTag("teacher_profile_screen")
            .performScrollToNode(hasTestTag("reaction_btn_vid-1_like"))
        composeRule.onNodeWithTag("reaction_btn_vid-1_like").performClick()
        composeRule.waitForIdle()
        assertEquals(ReactionType.LIKE, bundle.reactionsFlow.value["vid-1"]?.userReaction)
        assertEquals(1, bundle.reactionsFlow.value["vid-1"]?.counts?.get(ReactionType.LIKE))

        // Switch reaction to useful -> like becomes 0, useful becomes 1
        composeRule.onNodeWithTag("reaction_btn_vid-1_useful").performClick()
        composeRule.waitForIdle()
        assertEquals(ReactionType.USEFUL, bundle.reactionsFlow.value["vid-1"]?.userReaction)
        assertNull(bundle.reactionsFlow.value["vid-1"]?.counts?.get(ReactionType.LIKE))
        assertEquals(1, bundle.reactionsFlow.value["vid-1"]?.counts?.get(ReactionType.USEFUL))

        // Re-click useful -> cancels reaction
        composeRule.onNodeWithTag("reaction_btn_vid-1_useful").performClick()
        composeRule.waitForIdle()
        assertNull(bundle.reactionsFlow.value["vid-1"]?.userReaction)

        // When server fails, show clear error banner without fake success
        bundle.failMutations = true
        composeRule.onNodeWithTag("reaction_btn_vid-1_heart").performClick()
        composeRule.waitForIdle()
        assertNull(bundle.reactionsFlow.value["vid-1"]?.userReaction)
        composeRule.onNodeWithTag("teacher_profile_screen")
            .performScrollToNode(hasTestTag("academy_server_error_banner"))
        composeRule.onNodeWithTag("academy_server_error_banner").assertIsDisplayed()
    }

    @Test
    fun debugPreviewHostNavigatesAcrossAllFiveScreensAndRoles() {
        var exited = false
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyDebugPreviewHost(
                        onExitPreview = { exited = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Screen 1: Levels
        composeRule.onNodeWithTag("academy_debug_preview_host").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_levels_screen").assertIsDisplayed()

        // Screen 2: Tracks/Subjects
        composeRule.onNodeWithTag("preview_jump_children").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_children_screen").assertIsDisplayed()

        // Screen 3: Lessons & "المحتوى قيد الإعداد"
        composeRule.onNodeWithTag("preview_jump_lessons").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_lessons_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_lessons_screen")
            .performScrollToNode(hasTestTag("lesson_title_lesson-limits"))
        composeRule.onNodeWithTag("lesson_title_lesson-limits").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lesson_preparing_screen").assertIsDisplayed()

        // Screen 4: Live Studio
        composeRule.onNodeWithTag("preview_jump_live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_live_studio_screen").assertIsDisplayed()

        // Screen 4 (new user role -> mandatory CreateTeacherPage)
        composeRule.onNodeWithTag("preview_role_new_user").performClick()
        composeRule.onNodeWithTag("preview_jump_live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_teacher_page_screen").assertIsDisplayed()

        // Screen 4b: Watch Live
        composeRule.onNodeWithTag("preview_jump_watch").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("live_watch_screen").assertIsDisplayed()

        // Screen 5: Teacher Profile
        composeRule.onNodeWithTag("preview_jump_teacher").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_profile_screen").assertIsDisplayed()

        // Exit Preview
        composeRule.onNodeWithTag("academy_preview_exit_button").performClick()
        assertTrue(exited)
    }
}

private class FakeAcademyBundle(
    private val userRole: String = "student",
    initialNodes: List<CurriculumNode> = emptyList(),
    initialTeachers: List<TeacherProfileItem> = emptyList(),
    initialLives: List<LiveSessionItem> = emptyList(),
    initialVideos: List<TeacherVideoItem> = emptyList()
) {
    var failMutations: Boolean = false
    val nodesFlow = MutableStateFlow(initialNodes)
    val teachersFlow = MutableStateFlow(initialTeachers)
    val livesFlow = MutableStateFlow(initialLives)
    val videosFlow = MutableStateFlow(initialVideos)
    val reactionsFlow = MutableStateFlow<Map<String, ReactionSummary>>(emptyMap())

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
            Result.success(UserProfileData(uid = "user", role = userRole, isTeacher = userRole == "teacher"))

        override suspend fun saveTeacherPage(
            displayName: String,
            photoUrl: String?,
            coverUrl: String?,
            bio: String,
            subjectIds: List<String>,
            levelIds: List<String>
        ): Result<TeacherProfileItem> {
            if (failMutations) return Result.failure(IllegalStateException("الخادم غير متاح"))
            val item = TeacherProfileItem(
                uid = "teacher-1",
                displayName = displayName.trim(),
                headline = "أستاذ معتمد",
                subjects = subjectIds,
                bio = bio.trim(),
                photoUrl = photoUrl,
                coverUrl = coverUrl,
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
        ): Result<LiveSessionItem> {
            if (failMutations) return Result.failure(IllegalStateException("الخادم غير متاح"))
            val item = LiveSessionItem(
                id = "live-${livesFlow.value.size + 1}",
                title = title.trim(),
                teacherUid = "teacher-1",
                teacherName = teachersFlow.value.firstOrNull()?.displayName ?: "أستاذ",
                status = LiveSessionStatus.SCHEDULED.wireValue,
                subject = subjectName,
                levelId = levelId,
                subjectId = subjectId,
                streamUrl = streamUrl.trim(),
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
            if (failMutations) return Result.failure(IllegalStateException("الخادم غير متاح"))
            if (!AcademyRules.isValidTransition(currentStatus, nextStatus)) {
                return Result.failure(IllegalArgumentException("انتقال حالة غير صالح"))
            }
            val updated = livesFlow.value.firstOrNull { it.id == sessionId }
                ?.copy(status = nextStatus.wireValue)
                ?: return Result.failure(IllegalStateException("الجلسة غير موجودة"))
            livesFlow.value = livesFlow.value.map { if (it.id == sessionId) updated else it }

            if (nextStatus == LiveSessionStatus.ENDED) {
                val autoVideo = TeacherVideoItem(
                    id = "auto-vid-$sessionId",
                    teacherUid = updated.teacherUid,
                    title = updated.title,
                    sourceUrl = updated.streamUrl,
                    origin = TeacherVideoOrigin.LIVE.wireValue,
                    state = TeacherVideoState.PENDING_DECISION.wireValue,
                    liveSessionId = updated.id
                )
                videosFlow.value = listOf(autoVideo) + videosFlow.value
            }
            return Result.success(updated)
        }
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

        override suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem> {
            if (failMutations) return Result.failure(IllegalStateException("الخادم غير متاح"))
            val nextState = if (saveToPage) TeacherVideoState.SAVED.wireValue else TeacherVideoState.REMOVED.wireValue
            val updated = videosFlow.value.firstOrNull { it.id == videoId }
                ?.copy(state = nextState)
                ?: return Result.failure(IllegalStateException("الفيديو غير موجود"))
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
            if (failMutations) return Result.failure(IllegalStateException("الخادم غير متاح"))
            val item = TeacherVideoItem(
                id = "vid-${videosFlow.value.size + 1}",
                teacherUid = "teacher-1",
                title = title.trim(),
                description = description.trim(),
                sourceUrl = sourceUrl.trim(),
                origin = TeacherVideoOrigin.UPLOAD.wireValue,
                state = TeacherVideoState.SAVED.wireValue,
                levelId = levelId,
                subjectId = subjectId
            )
            videosFlow.value = listOf(item) + videosFlow.value
            return Result.success(item)
        }
    }

    private val reactionsRepo = object : ReactionsRepository {
        override fun observeReactions(targetId: String, currentUid: String?): Flow<Result<ReactionSummary>> =
            reactionsFlow.map { map -> Result.success(map[targetId] ?: ReactionSummary(targetId)) }

        override suspend fun toggleReaction(
            targetId: String,
            targetType: String,
            currentUserReaction: ReactionType?,
            selectedReaction: ReactionType
        ): Result<ReactionSummary> {
            if (failMutations) return Result.failure(IllegalStateException("الخادم غير متاح"))
            val current = reactionsFlow.value[targetId] ?: ReactionSummary(targetId)
            val counts = current.counts.toMutableMap()
            current.userReaction?.let { prev ->
                val dec = (counts[prev] ?: 1) - 1
                if (dec <= 0) counts.remove(prev) else counts[prev] = dec
            }
            val nextUserReaction = if (current.userReaction == selectedReaction) null else selectedReaction
            if (nextUserReaction != null) {
                counts[nextUserReaction] = (counts[nextUserReaction] ?: 0) + 1
            }
            val updated = ReactionSummary(targetId = targetId, counts = counts, userReaction = nextUserReaction)
            reactionsFlow.value = reactionsFlow.value + (targetId to updated)
            return Result.success(updated)
        }
    }

    val repositories = AcademyRepositories(
        levelsRepository = levelsRepo,
        liveSessionsRepository = liveRepo,
        teacherVideosRepository = videosRepo,
        reactionsRepository = reactionsRepo,
        socialRepository = null
    )
}
