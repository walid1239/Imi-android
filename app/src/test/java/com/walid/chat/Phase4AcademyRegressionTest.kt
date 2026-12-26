package com.walid.chat

import androidx.test.core.app.ApplicationProvider
import com.walid.chat.academy.live.AcademyLiveLocalRecorder
import com.walid.chat.academy.live.AcademyLiveWebRtcManager
import com.walid.chat.academy.live.AcademyReplayUploadParams
import com.walid.chat.data.model.ImiReplayVideoRecord
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class Phase4AcademyRegressionTest {

    @Test
    fun filterPublishedLiveReplays_enforcesStrictOriginStatePublishedAndDedup() {
        val records = listOf(
            ImiReplayVideoRecord(
                id = "r_valid_1",
                liveSessionId = "s1",
                ownerUid = "t1",
                teacherName = "Prof A",
                title = "Derivability",
                subjectId = "MATH",
                levelId = "2BAC",
                trackId = "2BAC-SM",
                mediaUrl = "https://res.cloudinary.com/demo/video/upload/v1/r1.mp4",
                origin = "live_replay",
                state = "saved",
                published = true,
                publishedAtMillis = 2000L
            ),
            ImiReplayVideoRecord(
                id = "r_dup_older",
                liveSessionId = "s1",
                ownerUid = "t1",
                teacherName = "Prof A",
                title = "Derivability old",
                subjectId = "MATH",
                levelId = "2BAC",
                trackId = "2BAC-SM",
                mediaUrl = "https://res.cloudinary.com/demo/video/upload/v1/r1_old.mp4",
                origin = "live_replay",
                state = "saved",
                published = true,
                publishedAtMillis = 1000L
            ),
            ImiReplayVideoRecord(
                id = "r_manual_upload",
                liveSessionId = "s2",
                ownerUid = "t1",
                teacherName = "Prof A",
                title = "Manual upload",
                subjectId = "MATH",
                levelId = "2BAC",
                trackId = "2BAC-SM",
                mediaUrl = "https://res.cloudinary.com/demo/video/upload/v1/manual.mp4",
                origin = "upload",
                state = "saved",
                published = true,
                publishedAtMillis = 3000L
            ),
            ImiReplayVideoRecord(
                id = "r_unpublished",
                liveSessionId = "s3",
                ownerUid = "t1",
                teacherName = "Prof A",
                title = "Pending consent",
                subjectId = "PC",
                levelId = "1BAC",
                trackId = "1BAC-SE",
                mediaUrl = "https://res.cloudinary.com/demo/video/upload/v1/pending.mp4",
                origin = "live_replay",
                state = "saved",
                published = false,
                publishedAtMillis = 4000L
            ),
            ImiReplayVideoRecord(
                id = "r_draft_state",
                liveSessionId = "s4",
                ownerUid = "t1",
                teacherName = "Prof A",
                title = "Draft",
                subjectId = "SVT",
                levelId = "1BAC",
                trackId = "1BAC-SE",
                mediaUrl = "https://res.cloudinary.com/demo/video/upload/v1/draft.mp4",
                origin = "live_replay",
                state = "draft",
                published = true,
                publishedAtMillis = 5000L
            ),
            ImiReplayVideoRecord(
                id = "r_no_session",
                liveSessionId = "",
                ownerUid = "t1",
                teacherName = "Prof A",
                title = "No session",
                subjectId = "FR",
                levelId = "3AC",
                trackId = "3AC-GEN",
                mediaUrl = "https://res.cloudinary.com/demo/video/upload/v1/nosess.mp4",
                origin = "live_replay",
                state = "saved",
                published = true,
                publishedAtMillis = 6000L
            )
        )

        val result = ImiAcademyCatalogRepository.filterPublishedLiveReplays(records)
        assertEquals(listOf("r_valid_1"), result.map { it.id })
    }

    @Test
    fun isAllowedReplayUploadUrl_allowsOnlyHttpsApiCloudinary() {
        assertTrue(AcademyLiveWebRtcManager.isAllowedReplayUploadUrl("https://api.cloudinary.com/v1_1/demo/video/upload"))
        assertFalse(AcademyLiveWebRtcManager.isAllowedReplayUploadUrl("http://api.cloudinary.com/v1_1/demo/video/upload"))
        assertFalse(AcademyLiveWebRtcManager.isAllowedReplayUploadUrl("https://evil.example.com/upload"))
        assertFalse(AcademyLiveWebRtcManager.isAllowedReplayUploadUrl("https://api.cloudinary.com.evil.com/upload"))
        assertFalse(AcademyLiveWebRtcManager.isAllowedReplayUploadUrl(""))
    }

    @Test
    fun uploadReplayFileWithProgress_rejectsUntrustedUploadHost() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val tempFile = File.createTempFile("replay_test", ".mp4", ctx.cacheDir)
        try {
            tempFile.writeBytes(ByteArray(64) { 1 })
            val params = AcademyReplayUploadParams(
                uploadUrl = "https://attacker.example.com/v1_1/demo/video/upload",
                apiKey = "key",
                timestamp = 1700000000L,
                folder = "imi_academy_replays/u1",
                publicId = "replay_s1",
                signature = "sig"
            )
            val result = AcademyLiveWebRtcManager.uploadReplayFileWithProgress(tempFile, params) {}
            assertTrue(result.isFailure)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun cleanupStaleCacheFiles_preservesProtectedAndRecentPendingReplays() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val cacheDir = File(ctx.cacheDir, "live_replays").apply { mkdirs() }
        val protectedOld = File(cacheDir, "replay_pending_save.mp4").apply {
            writeBytes(ByteArray(16))
            setLastModified(System.currentTimeMillis() - 10L * 24L * 60L * 60L * 1000L)
        }
        val recentUnreviewed = File(cacheDir, "replay_two_days_old.mp4").apply {
            writeBytes(ByteArray(16))
            setLastModified(System.currentTimeMillis() - 2L * 24L * 60L * 60L * 1000L)
        }
        val staleOrphan = File(cacheDir, "replay_orphan_old.mp4").apply {
            writeBytes(ByteArray(16))
            setLastModified(System.currentTimeMillis() - 10L * 24L * 60L * 60L * 1000L)
        }
        try {
            val recorder = AcademyLiveLocalRecorder(ctx)
            // init() must keep files younger than 7 days (2 days old should survive!)
            assertTrue(recentUnreviewed.exists())
            // Reset staleOrphan timestamp since init() already removed it
            staleOrphan.writeBytes(ByteArray(16))
            staleOrphan.setLastModified(System.currentTimeMillis() - 10L * 24L * 60L * 60L * 1000L)
            protectedOld.writeBytes(ByteArray(16))
            protectedOld.setLastModified(System.currentTimeMillis() - 10L * 24L * 60L * 60L * 1000L)

            recorder.cleanupStaleCacheFiles(protectedSessionIds = setOf("pending_save"))
            assertTrue("Protected pending replay must never be auto-deleted", protectedOld.exists())
            assertTrue("Recent replay (<7d) must survive", recentUnreviewed.exists())
            assertFalse("Unprotected orphan (>7d) should be cleaned", staleOrphan.exists())
        } finally {
            protectedOld.delete()
            recentUnreviewed.delete()
            staleOrphan.delete()
        }
    }

    @Test
    fun bundledAcademyV3Catalog_matchesExpectedCounts() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ImiAcademyCatalogRepository.clearCacheForTest()
        val catalog = ImiAcademyCatalogRepository.loadCatalog(ctx)
        assertEquals("IMI.Academy.3.0", catalog.schemaVersion)
        assertEquals(6, catalog.levels.size)
        assertEquals(5, catalog.subjects.size)
        assertEquals(25, catalog.tracks.size)
        assertEquals(100, catalog.paths.size)
        assertEquals(439, catalog.lessonsById.size)
        assertEquals(1317, catalog.exercisesById.size)
        assertEquals(101, catalog.assignmentsById.size)
        assertEquals(11, catalog.pastExamsById.size)
        assertEquals(103, catalog.referencesById.size)
    }
}
