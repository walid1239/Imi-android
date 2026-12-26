package com.walid.chat.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.ProfileSearchMatcher
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.LiveSessionItem
import com.walid.chat.data.model.LiveSessionStatus
import com.walid.chat.data.model.ReactionSummary
import com.walid.chat.data.model.ReactionType
import com.walid.chat.data.model.TeacherApplicationItem
import com.walid.chat.data.model.TeacherProfileItem
import com.walid.chat.data.model.TeacherVideoItem
import com.walid.chat.data.model.UserProfileData
import com.walid.chat.data.repository.AcademyMathCatalog
import com.walid.chat.data.repository.AcademyRepositories
import com.walid.chat.data.repository.LevelsRepository
import com.walid.chat.data.repository.LiveSessionsRepository
import com.walid.chat.data.repository.ReactionsRepository
import com.walid.chat.data.repository.TeacherVideosRepository
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AcademyMathCatalogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bundledAssetsLoadAll247LessonsOrderedByLevelWithoutDuplicates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val catalog = AcademyMathCatalog.loadCatalog(context)

        assertEquals(
            listOf("level-1ac", "level-2ac", "level-3ac", "level-tc", "level-1bac", "level-2bac"),
            catalog.map { it.collectionId }
        )
        assertEquals(listOf(1, 2, 3, 4, 5, 6), catalog.map { it.levelOrder })
        assertEquals(listOf(85, 40, 71, 19, 11, 21), catalog.map { it.totalLessons })
        assertEquals(247, catalog.sumOf { it.totalLessons })

        // Verify zero duplicate lesson IDs across the entire catalog
        val allLessons = catalog.flatMap { it.orderedLessons }
        assertEquals(247, allLessons.map { it.id }.distinct().size)

        // Verify zero duplicate (level collection, normalized subject, normalized title) entries
        val uniqueTopicKeys = catalog.flatMap { collection ->
            collection.orderedLessons.map { lesson ->
                Triple(
                    collection.collectionId,
                    ProfileSearchMatcher.normalizeForSearch(lesson.subject),
                    ProfileSearchMatcher.normalizeForSearch(lesson.title)
                )
            }
        }.toSet()
        assertEquals(247, uniqueTopicKeys.size)

        // Verify Arabic & French normalized search across levels and subjects
        val pythagoras = AcademyMathCatalog.searchAcrossCatalog(catalog, "فيتاغورس")
        assertTrue(pythagoras.any { (_, lesson) -> lesson.id == "math-3ac-u04-l01" })

        val coordinates = AcademyMathCatalog.searchAcrossCatalog(catalog, "احداثيات")
        assertTrue(coordinates.any { (_, lesson) -> lesson.id == "math-3ac-u13-l02" })

        val probabilities = AcademyMathCatalog.searchAcrossCatalog(catalog, "الاحتمالات")
        assertTrue(probabilities.any { (col, lesson) -> col.collectionId == "level-2bac" && lesson.id == "math-2bac-u15-l01" })

        val frenchSearch = AcademyMathCatalog.searchAcrossCatalog(catalog, "Pythagore")
        assertTrue(frenchSearch.any { (_, lesson) -> lesson.id == "math-3ac-u04-l01" })
    }

    @Test
    fun parseCollectionJsonDeduplicatesDuplicateIdsAndTitles() {
        val duplicateJson = """
            {
              "collection": "level-1ac",
              "level": "الأولى إعدادي",
              "levelOrder": 1,
              "lessons": [
                {
                  "id": "l-1",
                  "level": "الأولى إعدادي",
                  "subject": "الرياضيات",
                  "unit": "الوحدة 1",
                  "unitOrder": 1,
                  "order": 1,
                  "title": "القوى",
                  "explanation": "شرح أول"
                },
                {
                  "id": "l-1",
                  "level": "الأولى إعدادي",
                  "subject": "الرياضيات",
                  "unit": "الوحدة 1",
                  "unitOrder": 1,
                  "order": 2,
                  "title": "القوى المكررة بالمعرف",
                  "explanation": "مكرر"
                },
                {
                  "id": "l-2",
                  "level": "الأولى إعدادي",
                  "subject": "الرياضيات",
                  "unit": "الوحدة 1",
                  "unitOrder": 1,
                  "order": 3,
                  "title": "القوى",
                  "explanation": "مكرر بالعنوان"
                }
              ]
            }
        """.trimIndent()

        val parsed = AcademyMathCatalog.parseCollectionJson(duplicateJson)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.totalLessons)
        assertEquals("l-1", parsed.orderedLessons.single().id)
    }

    @Test
    fun academyLessonsTabNavigatesLevelsSubjectsUnitsLessonAndRevealsAnswers() {
        val repositories = testAcademyRepositories()

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                IMITheme {
                    AcademyScreen(
                        repositories = repositories,
                        currentUid = "student-1",
                        isOnline = true
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Exactly 3 top tabs: Cours | Live | Vidéo
        composeRule.onNodeWithTag("academy_tab_cours").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("academy_tab_live").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_tab_video").assertIsDisplayed()
        composeRule.onNodeWithTag("academy_tab_levels").assertDoesNotExist()

        // Wait for async Dispatchers.IO v3 catalog load to complete
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodes(hasTestTag("cours_level_chip_1AC")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Select 1AC -> MATH -> switch Cours PDF sections -> verify 3AC has exams -> open first lesson reader -> back preserves state
        composeRule.onNodeWithTag("cours_level_chip_1AC").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_subject_chip_MATH").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_section_lecons").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_section_resume").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_section_exercices").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_section_devoirs").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_section_examens").assertDoesNotExist()
        composeRule.onNodeWithTag("cours_level_chip_3AC").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_section_examens").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_level_chip_1AC").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_section_lecons").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_cours_tab_content")
            .performScrollToNode(hasTestTag("cours_lesson_card_1AC-MATH-01"))
        composeRule.onNodeWithTag("cours_lesson_card_1AC-MATH-01").assertIsDisplayed()
        composeRule.onNodeWithTag("pdf_view_btn_lessons_1AC-MATH-01_cours_pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("pdf_download_btn_lessons_1AC-MATH-01_cours_pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("pdf_text_btn_lessons_1AC-MATH-01_cours_pdf").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cours_lesson_reader").assertIsDisplayed()
        composeRule.onNodeWithTag("cours_lesson_back_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_cours_tab_content")
            .performScrollToNode(hasTestTag("cours_level_chip_1AC"))
        composeRule.onNodeWithTag("cours_level_chip_1AC").assertIsDisplayed()
    }

    private fun testAcademyRepositories(): AcademyRepositories {
        val levelsRepo = object : LevelsRepository {
            override fun observePublishedNodes(): Flow<Result<List<CurriculumNode>>> =
                MutableStateFlow(Result.success(emptyList()))
        }
        val liveRepo = object : LiveSessionsRepository {
            override fun observeLiveSessions(): Flow<Result<List<LiveSessionItem>>> =
                MutableStateFlow(Result.success(emptyList()))

            override fun observePublishedTeachers(): Flow<Result<List<TeacherProfileItem>>> =
                MutableStateFlow(Result.success(emptyList()))

            override fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>> =
                MutableStateFlow(Result.success(null))

            override suspend fun loadCurrentUserProfile(): Result<UserProfileData> =
                Result.success(UserProfileData(uid = "student-1", displayName = "تلميذ", role = "student"))

            override suspend fun saveTeacherPage(
                displayName: String,
                bio: String,
                subjectIds: List<String>,
                levelIds: List<String>,
                contentAgreement: Boolean,
                childSafetyAgreement: Boolean
            ): Result<TeacherProfileItem> = Result.failure(UnsupportedOperationException())

            override suspend fun createLiveSession(
                title: String,
                levelId: String,
                subjectId: String,
                subjectName: String,
                streamUrl: String,
                startsAtMillis: Long?
            ): Result<LiveSessionItem> = Result.failure(UnsupportedOperationException())

            override suspend fun updateLiveSessionStatus(
                sessionId: String,
                currentStatus: LiveSessionStatus,
                nextStatus: LiveSessionStatus
            ): Result<LiveSessionItem> = Result.failure(UnsupportedOperationException())
        }
        val videosRepo = object : TeacherVideosRepository {
            override fun observeTeacherVideos(teacherUid: String, includePendingForOwner: Boolean): Flow<Result<List<TeacherVideoItem>>> =
                MutableStateFlow(Result.success(emptyList()))

            override suspend fun decidePostLiveVideo(videoId: String, saveToPage: Boolean): Result<TeacherVideoItem> =
                Result.failure(UnsupportedOperationException())

            override suspend fun publishRecordedVideo(
                title: String,
                description: String,
                sourceUrl: String,
                levelId: String,
                subjectId: String
            ): Result<TeacherVideoItem> = Result.failure(UnsupportedOperationException())
        }
        val reactionsRepo = object : ReactionsRepository {
            override fun observeReactions(targetId: String, currentUid: String?): Flow<Result<ReactionSummary>> =
                MutableStateFlow(Result.success(ReactionSummary(targetId)))

            override suspend fun toggleReaction(
                targetId: String,
                targetType: String,
                currentUserReaction: ReactionType?,
                selectedReaction: ReactionType
            ): Result<ReactionSummary> = Result.failure(UnsupportedOperationException())
        }
        return AcademyRepositories(levelsRepo, liveRepo, videosRepo, reactionsRepo, socialRepository = null)
    }
}
