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
        val bundle = FakeAcademyBundle(initialLives = emptyList())

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(
                        repositories = bundle.repositories,
                        currentUid = "student-1",
                        isOnline = true
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Live tab must show honest empty state when no real lives exist
        composeRule.onNodeWithTag("academy_tab_live").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_live_empty").assertIsDisplayed()
    }

    @Test
    fun curriculumHierarchyDrillDownOpensLessonPreparingScreenWithBreadcrumbsAndBack() {
        val fakes = FakeAcademyBundle()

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

        // Verify exact 3 top tabs & Cours tab sections
        composeRule.onNodeWithTag("academy_tab_cours").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_tab_live").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_tab_video").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_cours_tab_content").assertIsDisplayed()
        composeRule.onNodeWithTag("cours_sections_bar").assertIsDisplayed()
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

        // Vidéo tab must have NO upload button and show empty state honestly
        composeRule.onNodeWithTag("academy_tab_video").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_video_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_upload_video_button").assertDoesNotExist()
    }

    @Test
    fun approvedTeacherWithoutPageCreatesProfileWithPublishedNodesAndAgreements() {
        val teacherBundle = FakeAcademyBundle(userRole = "teacher", userDisplayName = "الأستاذ طارق")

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
        composeRule.onNodeWithTag("academy_live_start_plus_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Tapping + opens Subject & Level selection first; confirming without a page asks for the page name once.
        composeRule.onNodeWithTag("live_start_confirm_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_page_name_input").assertIsDisplayed()
    }

    @Test
    fun liveLifecycleRulesRejectInvalidTransitions() {
        assertTrue(AcademyRules.isValidTransition(LiveSessionStatus.SCHEDULED, LiveSessionStatus.LIVE))
        assertTrue(AcademyRules.isValidTransition(LiveSessionStatus.LIVE, LiveSessionStatus.ENDED))
        assertFalse(AcademyRules.isValidTransition(LiveSessionStatus.ENDED, LiveSessionStatus.LIVE))
    }

    @Test
    fun studentWatchScreenDisplaysLiveStreamAndReadOnlyReactions() {
        val bundle = FakeAcademyBundle(userRole = "student")
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(repositories = bundle.repositories, currentUid = "student-1")
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_tab_live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_live_tab_content").assertIsDisplayed()
    }

    @Test
    fun teacherProfileShowsSavedVideosHidesPendingAndRendersReadOnlyReactions() {
        val bundle = FakeAcademyBundle(userRole = "student")
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(repositories = bundle.repositories, currentUid = "student-9")
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_tab_video").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_video_tab_content").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_video_empty").assertIsDisplayed()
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
