package com.walid.chat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.data.model.AcademyMainTab
import com.walid.chat.data.model.ImiReplayVideoRecord
import com.walid.chat.data.model.PastExamCategory
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AcademyV2Test {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun bundledAcademyV3JsonLoadsExactCountsAndCurriculumFixes() {
        val raw = context.assets.open(ImiAcademyCatalogRepository.ASSET_PATH)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val catalog = ImiAcademyCatalogRepository.parseCatalogJson(raw)

        assertEquals("IMI.Academy.3.0", catalog.schemaVersion)
        assertEquals(6, catalog.levels.size)
        assertEquals(25, catalog.tracks.size)
        assertEquals(5, catalog.subjects.size)
        assertEquals(100, catalog.paths.size)
        assertEquals(439, catalog.lessonsById.size)
        assertEquals(1317, catalog.exercisesById.size)
        assertEquals(101, catalog.assignmentsById.size)
        assertEquals(11, catalog.pastExamsById.size)
        assertEquals(103, catalog.referencesById.size)

        // Verify v3 lesson workedExamples & pedagogical fields parsed cleanly
        val sampleLesson = catalog.lessonsById.values.first()
        assertTrue(sampleLesson.objectives.isNotEmpty())
        assertTrue(sampleLesson.workedExamples.isNotEmpty())
        assertTrue(sampleLesson.workedExamples.first().steps.isNotEmpty())
        assertTrue(sampleLesson.summary.isNotBlank())

        // Verify all assignments carry valid semester + zero orphan tasks without lessonId
        assertTrue(catalog.assignmentsById.values.all { it.maxPoints == 20 && (it.semester == 1 || it.semester == 2) })
        val missingLessonTasks = catalog.assignmentsById.values
            .flatMap { it.tasks }
            .count { it.lessonId.isNullOrBlank() && it.lessonIds.isEmpty() }
        assertEquals(0, missingLessonTasks)

        // Verify 1BAC-PRO-FR, 2BAC-PRO-MATH, 2BAC-PRO-PC completion and 2BAC-LET-MATH complex numbers removal
        val bac1ProFr = ImiAcademyCatalogRepository.findPath(catalog, "1BAC", "1BAC-PRO", "FR")
        assertNotNull(bac1ProFr)
        assertTrue(bac1ProFr!!.lessonIds.isNotEmpty())
        assertTrue(bac1ProFr.assignmentIds.isNotEmpty())

        val bac2ProMath = ImiAcademyCatalogRepository.findPath(catalog, "2BAC", "2BAC-PRO", "MATH")
        val bac2ProPc = ImiAcademyCatalogRepository.findPath(catalog, "2BAC", "2BAC-PRO", "PC")
        assertNotNull(bac2ProMath)
        assertNotNull(bac2ProPc)
        assertTrue(bac2ProMath!!.lessonIds.size > 1)
        assertTrue(bac2ProMath.assignmentIds.isNotEmpty())
        assertTrue(bac2ProPc!!.lessonIds.size > 1)
        assertTrue(bac2ProPc.assignmentIds.isNotEmpty())

        val bac2LetMath = ImiAcademyCatalogRepository.findPath(catalog, "2BAC", "2BAC-LET", "MATH")
        assertNotNull(bac2LetMath)
        assertFalse(bac2LetMath!!.lessonIds.contains("2BAC-MATH-12"))
        assertFalse(bac2LetMath.lessonIds.contains("2BAC-MATH-13"))
        assertFalse(bac2LetMath.lessonIds.contains("2BAC-MATH-14"))

        // Single track auto-selection for 1AC, 2AC, 3AC
        assertEquals(1, ImiAcademyCatalogRepository.tracksForLevel(catalog, "1AC").size)
        assertEquals(1, ImiAcademyCatalogRepository.tracksForLevel(catalog, "2AC").size)
        assertEquals(1, ImiAcademyCatalogRepository.tracksForLevel(catalog, "3AC").size)

        // ResourceGroup markers preserved for 1BAC-PRO and 2BAC-PRO
        val bac1Pro = catalog.tracks.firstOrNull { it.id == "1BAC-PRO" }
        val bac2Pro = catalog.tracks.firstOrNull { it.id == "2BAC-PRO" }
        assertNotNull(bac1Pro)
        assertNotNull(bac2Pro)
        assertTrue(bac1Pro!!.isResourceGroup)
        assertTrue(bac2Pro!!.isResourceGroup)
    }

    @Test
    fun subjectFilteringAndPastExamsNewestFirstWorkCorrectly() {
        val raw = context.assets.open(ImiAcademyCatalogRepository.ASSET_PATH)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val catalog = ImiAcademyCatalogRepository.parseCatalogJson(raw)

        val track = ImiAcademyCatalogRepository.tracksForLevel(catalog, "1AC").first()
        val subjects = ImiAcademyCatalogRepository.subjectsForTrack(catalog, track)
        assertTrue(subjects.isNotEmpty())

        val path = ImiAcademyCatalogRepository.findPath(catalog, "1AC", track.id, subjects.first().id)
        assertNotNull(path)
        val lessons = ImiAcademyCatalogRepository.lessonsForPath(catalog, path)
        assertEquals(path!!.lessonIds, lessons.map { it.id })

        // Verify exercises belong to the path and have non-empty question + solution
        val exercises = ImiAcademyCatalogRepository.exercisesForPath(catalog, path)
        assertTrue(exercises.all { it.question.isNotBlank() && it.solution.isNotBlank() })

        // Verify national exams are sorted newest-first when present
        catalog.paths.forEach { p ->
            val nationals = ImiAcademyCatalogRepository.pastExamsForPath(catalog, p, PastExamCategory.NATIONAL)
            val years = nationals.map { it.year }
            assertEquals(years.sortedDescending(), years)
        }
    }

    @Test
    fun exactlyThreeTopTabsAreDefined() {
        assertEquals(
            listOf(AcademyMainTab.COURS, AcademyMainTab.LIVE, AcademyMainTab.VIDEO),
            AcademyMainTab.entries
        )
    }

    @Test
    fun filterPublishedLiveReplaysExcludesUploadsDraftsAndDuplicates() {
        val valid1 = ImiReplayVideoRecord(
            id = "replay_s1",
            liveSessionId = "s1",
            ownerUid = "t1",
            teacherName = "Prof A",
            title = "Cours 1",
            subjectId = "MATH",
            levelId = "1AC",
            trackId = "1AC-GEN",
            mediaUrl = "https://cdn.example.org/s1.mp4",
            origin = "live_replay",
            state = "saved",
            published = true,
            publishedAtMillis = 2000L
        )
        val duplicateOfS1 = valid1.copy(id = "replay_s1_dup", publishedAtMillis = 1000L)
        val legacyUpload = valid1.copy(id = "up_1", liveSessionId = "s_up", origin = "upload")
        val unpublished = valid1.copy(id = "replay_s2", liveSessionId = "s2", published = false)
        val draft = valid1.copy(id = "replay_s3", liveSessionId = "s3", state = "draft")
        val missingOwner = valid1.copy(id = "replay_s4", liveSessionId = "s4", ownerUid = "")

        val filtered = ImiAcademyCatalogRepository.filterPublishedLiveReplays(
            listOf(valid1, duplicateOfS1, legacyUpload, unpublished, draft, missingOwner)
        )
        assertEquals(1, filtered.size)
        assertEquals("replay_s1", filtered.first().id)
        assertFalse(filtered.any { it.origin == "upload" })
    }
}
