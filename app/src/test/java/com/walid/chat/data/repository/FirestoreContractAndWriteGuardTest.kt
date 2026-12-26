package com.walid.chat.data.repository

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.walid.chat.data.model.LiveSessionStatus
import com.walid.chat.data.model.ReactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirestoreContractAndWriteGuardTest {

    private var app: FirebaseApp? = null
    private lateinit var auth: FirebaseAuth
    private lateinit var firestore: FirebaseFirestore
    private lateinit var socialRepo: SocialAcademyRepository
    private lateinit var chatRepo: FirebaseChatRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testAppName = "imi-guard-test"
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull { it.name == testAppName }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-imi-guard")
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("AIzaSyDummyKeyForRobolectricTestOnly")
                    .build(),
                testAppName
            )
        app = firebaseApp
        auth = FirebaseAuth.getInstance(firebaseApp)
        auth.signOut()
        firestore = FirebaseFirestore.getInstance(firebaseApp)
        socialRepo = SocialAcademyRepository(auth, firestore, ImiApiClient(""))
        chatRepo = FirebaseChatRepository(auth, firestore, ImiApiClient(""))
    }

    @After
    fun tearDown() {
        runCatching { app?.delete() }
        app = null
    }

    @Test
    fun storageUploadOperationsArePermanentlyDisabledAcrossSocialAndChat() = runBlocking {
        val avatarResult = socialRepo.uploadAvatar(Uri.parse("content://media/external/images/1"))
        assertTrue(avatarResult.isFailure)
        assertTrue(avatarResult.exceptionOrNull() is UnsupportedOperationException)

        val reelResult = socialRepo.uploadAndSubmitReel(
            videoUri = Uri.parse("content://media/external/video/1"),
            contentType = "video/mp4",
            caption = "درس تعليمي"
        )
        assertTrue(reelResult.isFailure)
        val err = reelResult.exceptionOrNull()
        assertTrue(err is IllegalStateException || err is java.io.IOException)
        assertFalse(runBlocking { socialRepo.checkReelsUploadAvailability() })

        val storagePathResult = socialRepo.getStorageDownloadUrl("users/u1/avatars/avatar.jpg")
        assertTrue(storagePathResult.isFailure)
        assertTrue(storagePathResult.exceptionOrNull() is UnsupportedOperationException)

        val httpsUrlResult = socialRepo.getStorageDownloadUrl("https://cdn.example.com/avatar.jpg")
        assertTrue(httpsUrlResult.isSuccess)
        assertEquals("https://cdn.example.com/avatar.jpg", httpsUrlResult.getOrNull())

        val chatMediaResult = chatRepo.sendMediaMessage(
            chatId = "conv_1",
            uri = Uri.parse("content://media/external/images/2"),
            contentType = "image/jpeg",
            fileName = "photo.jpg",
            sizeBytes = 1024L
        )
        assertTrue(chatMediaResult.isFailure)
        assertTrue(chatMediaResult.exceptionOrNull() is UnsupportedOperationException)

        val chatPathDownload = chatRepo.getMediaDownloadUrl("conversations/c1/u1/photo.jpg")
        assertTrue(chatPathDownload.isFailure)
        assertTrue(chatPathDownload.exceptionOrNull() is UnsupportedOperationException)

        val defaultSparkChatRepo = FirebaseChatRepository(
            auth = auth,
            firestore = firestore,
            apiClient = ImiApiClient(),
            currentUidProvider = { "u1" }
        )
        val tempAudio = java.io.File.createTempFile("imi_spark_voice_", ".m4a").apply {
            writeBytes(ByteArray(32) { 1 })
            deleteOnExit()
        }
        val voiceSparkResult = defaultSparkChatRepo.sendVoiceNote("conv_1", tempAudio, 4)
        assertTrue(voiceSparkResult.isFailure)
        assertTrue(voiceSparkResult.exceptionOrNull() is UnsupportedOperationException)
    }

    @Test
    fun cloudConnectedAcademyMutationsRequireAuthentication() = runBlocking {
        val liveRepo = ApiBackedLiveSessionsRepository(socialRepo)
        val videosRepo = ApiBackedTeacherVideosRepository(socialRepo)
        val reactionsRepo = ApiBackedReactionsRepository(socialRepo)

        val createLive = liveRepo.createLiveSession(
            title = "بث تجريبي",
            levelId = "high",
            subjectId = "math",
            subjectName = "الرياضيات",
            streamUrl = "https://youtube.com/live/abcdefghijk",
            startsAtMillis = null
        )
        assertTrue(createLive.isFailure)

        val updateLive = liveRepo.updateLiveSessionStatus(
            sessionId = "live_1",
            currentStatus = LiveSessionStatus.SCHEDULED,
            nextStatus = LiveSessionStatus.LIVE
        )
        assertTrue(updateLive.isFailure)

        val decideVideo = videosRepo.decidePostLiveVideo(videoId = "vid_1", saveToPage = true)
        assertTrue(decideVideo.isFailure)

        val publishVideo = videosRepo.publishRecordedVideo(
            title = "درس الفيزياء",
            description = "شرح مختصر",
            sourceUrl = "https://cdn.imi.academy/video.mp4",
            levelId = "high",
            subjectId = "physics"
        )
        assertTrue(publishVideo.isFailure)

        val reactionRead = reactionsRepo.observeReactions("vid_1", "u1").first()
        assertTrue(reactionRead.isSuccess)
        assertEquals("vid_1", reactionRead.getOrNull()?.targetId)

        val toggleReaction = reactionsRepo.toggleReaction(
            targetId = "vid_1",
            targetType = "video",
            currentUserReaction = null,
            selectedReaction = ReactionType.LIKE
        )
        assertTrue(toggleReaction.isFailure)
    }

    @Test
    fun serverManagedSocialAndTeacherMutationsFailFastWhenSignedOutInsteadOfWritingFirestore() = runBlocking {
        assertTrue(socialRepo.publishTextStatus("حالة جديدة").isFailure)
        assertTrue(socialRepo.sendFriendRequest("target_uid").isFailure)
        assertTrue(socialRepo.acceptFriendRequest("req_1").isFailure)
        assertTrue(socialRepo.rejectFriendRequest("req_1").isFailure)
        assertTrue(socialRepo.removeFriend("friend_1").isFailure)
        assertTrue(socialRepo.blockUser("target_uid").isFailure)
        assertTrue(socialRepo.unblockUser("target_uid").isFailure)
        assertTrue(socialRepo.submitTeacherApplication("الأستاذ طارق", "https://example.com/cv", listOf("math"), listOf("high")).isFailure)
        assertTrue(socialRepo.saveTeacherProfile("أستاذ رياضيات بخبرة تزيد عن عشر سنوات في التعليم الثانوي.", listOf("math"), listOf("high"), true, true).isFailure)
        assertTrue(socialRepo.reviewTeacherApplication("target_uid", approved = true).isFailure)
        assertTrue(socialRepo.publishCurriculum("high", dryRun = true).isFailure)
        assertTrue(socialRepo.reviewReel("reel_1", approved = true).isFailure)
        assertTrue(socialRepo.cancelFriendRequest("req_1").isFailure)
        assertTrue(chatRepo.createDirectConversation("other_uid").isFailure)
        assertTrue(chatRepo.editMessage("conv_1", "msg_1", "نص معدّل").isFailure)
        assertTrue(chatRepo.createGroupConversation("مجموعة", listOf("u2", "u3")).isFailure)
        assertTrue(chatRepo.addGroupParticipants("group_1", listOf("u4")).isFailure)
        assertTrue(chatRepo.removeGroupParticipant("group_1", "u4").isFailure)
        assertTrue(socialRepo.toggleReelLike("reel_1").isFailure)
        assertTrue(socialRepo.addReelComment("reel_1", "تعليق مفيد").isFailure)
        assertTrue(socialRepo.recordReelView("reel_1").isFailure)
        assertTrue(socialRepo.reportReel("reel_1", "spam").isFailure)
        assertTrue(socialRepo.deleteOwnReel("reel_1").isFailure)
        assertTrue(socialRepo.toggleFollowCreator("creator_1").isFailure)
        assertTrue(ImiApiClient.CALLS_BACKEND_SUPPORTED)
        assertTrue(ImiApiClient.NOTIFICATIONS_DISPATCH_SUPPORTED)
    }

    @Test
    fun academyUrlHelperUsesPureHttpsChecksWithoutStorageUrls() {
        assertTrue(AcademyUrlHelper.isPlayableInAppMediaUrl("https://cdn.example.com/lessons/lesson1.mp4"))
        assertTrue(AcademyUrlHelper.isPlayableInAppMediaUrl("https://cdn.example.com/live/stream.m3u8"))
        assertFalse(AcademyUrlHelper.isPlayableInAppMediaUrl("https://youtube.com/live/abc123"))
        assertFalse(AcademyUrlHelper.isPlayableInAppMediaUrl("http://cdn.example.com/lesson1.mp4"))
        assertFalse(AcademyUrlHelper.isPlayableInAppMediaUrl("https://cdn.example.com/page.html"))
    }

    @Test
    fun statusMinValidExpiryAnchorsToServerClockWhenDeviceClockLags() {
        val serverNow = 1_780_000_000_000L
        val laggingDeviceNow = serverNow - 10 * 60_000L
        val aheadDeviceNow = serverNow + 5 * 60_000L

        val anchoredToServer = SocialAcademyRepository.computeStatusMinValidExpiry(
            serverNowMillis = serverNow,
            deviceNowMillis = laggingDeviceNow
        )
        assertEquals(
            serverNow + SocialAcademyRepository.STATUS_EXPIRY_QUERY_SAFETY_MARGIN_MS,
            anchoredToServer.toDate().time
        )

        val offlineFallback = SocialAcademyRepository.computeStatusMinValidExpiry(
            serverNowMillis = null,
            deviceNowMillis = laggingDeviceNow
        )
        assertEquals(
            laggingDeviceNow + SocialAcademyRepository.STATUS_EXPIRY_QUERY_SAFETY_MARGIN_MS,
            offlineFallback.toDate().time
        )

        val aheadBound = SocialAcademyRepository.computeStatusMinValidExpiry(
            serverNowMillis = serverNow,
            deviceNowMillis = aheadDeviceNow
        )
        assertEquals(
            aheadDeviceNow + SocialAcademyRepository.STATUS_EXPIRY_QUERY_SAFETY_MARGIN_MS,
            aheadBound.toDate().time
        )
    }

    @Test
    fun sparkReelUriAndBase64ChunkingRoundTripAccurately() {
        val uri = SocialAcademyRepository.buildSparkReelUri("reel_abc123")
        assertEquals("imi://firestore/reels/reel_abc123", uri)
        assertEquals("reel_abc123", SocialAcademyRepository.parseSparkReelId(uri))
        assertEquals("reel_abc123", SocialAcademyRepository.parseSparkReelId("  $uri  "))
        assertEquals(null, SocialAcademyRepository.parseSparkReelId("https://cdn.example.com/clip.mp4"))
        assertEquals(null, SocialAcademyRepository.parseSparkReelId("imi://firestore/reels/"))

        val payload = ByteArray(SocialAcademyRepository.SPARK_REEL_CHUNK_BYTES * 2 + 1234) { idx ->
            ((idx * 31 + 7) and 0xFF).toByte()
        }
        val encodedChunks = SocialAcademyRepository.splitIntoBase64Chunks(payload)
        assertEquals(3, encodedChunks.size)
        val decoder = java.util.Base64.getDecoder()
        val rebuilt = encodedChunks.flatMap { chunk -> decoder.decode(chunk).toList() }.toByteArray()
        assertTrue(payload.contentEquals(rebuilt))
    }

    @Test
    fun sparkReelChunkingRejectsEmptyOrOversizedVideo() {
        val emptyFailure = runCatching { SocialAcademyRepository.splitIntoBase64Chunks(ByteArray(0)) }
        assertTrue(emptyFailure.isFailure)

        val oversized = ByteArray(SocialAcademyRepository.MAX_SPARK_REEL_BYTES.toInt() + 1)
        val oversizedFailure = runCatching { SocialAcademyRepository.splitIntoBase64Chunks(oversized) }
        assertTrue(oversizedFailure.isFailure)
    }

    @Test
    fun sparkReelFileUploadEnforcesAuthAnd12MbLimit() = runBlocking {
        val sampleFile = java.io.File.createTempFile("imi_spark_reel_", ".mp4").apply {
            writeBytes(ByteArray(1024) { 7 })
            deleteOnExit()
        }
        val signedOutResult = socialRepo.uploadSparkReelFile(
            file = sampleFile,
            caption = "تجربة"
        )
        assertTrue(signedOutResult.isFailure)
        assertTrue(signedOutResult.exceptionOrNull() is IllegalStateException)

        val signedInRepo = SocialAcademyRepository(
            auth = auth,
            firestore = firestore,
            apiClient = ImiApiClient(""),
            currentUidProvider = { "u_spark_1" }
        )
        val emptyFile = java.io.File.createTempFile("imi_spark_empty_", ".mp4").apply {
            deleteOnExit()
        }
        val emptyRes = signedInRepo.uploadSparkReelFile(file = emptyFile, caption = "فارغ")
        assertTrue(emptyRes.isFailure)
        val emptyErr = emptyRes.exceptionOrNull() as? com.walid.chat.core.ReelUploadDiagnosticException
        assertEquals(com.walid.chat.core.ReelUploadDiagnostics.CODE_INVALID_MEDIA, emptyErr?.diagnosticCode)

        val largeFile = java.io.File.createTempFile("imi_spark_big_", ".mp4").apply {
            java.io.RandomAccessFile(this, "rw").use { raf ->
                raf.setLength(SocialAcademyRepository.MAX_SPARK_REEL_BYTES + 1024L)
            }
            deleteOnExit()
        }
        val largeRes = signedInRepo.uploadSparkReelFile(file = largeFile, caption = "كبير")
        assertTrue(largeRes.isFailure)
        val largeErr = largeRes.exceptionOrNull() as? com.walid.chat.core.ReelUploadDiagnosticException
        assertEquals(com.walid.chat.core.ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE, largeErr?.diagnosticCode)
    }
}
