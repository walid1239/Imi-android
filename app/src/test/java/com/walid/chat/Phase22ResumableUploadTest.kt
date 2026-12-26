package com.walid.chat

import android.content.Context
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.MediaKind
import com.walid.chat.core.MediaUploadManager
import com.walid.chat.core.MediaValidationError
import com.walid.chat.core.PickedMediaMetadata
import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import com.walid.chat.core.VideoQualityPreset
import com.walid.chat.core.media.ReelsVideoProcessor
import com.walid.chat.core.upload.CloudinaryChunkedUploader
import com.walid.chat.core.upload.ReelUploadCoordinator
import com.walid.chat.core.upload.ReelUploadState
import com.walid.chat.core.upload.ReelUploadStateMachine
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.ReelUploadJobDao
import com.walid.chat.data.local.ReelUploadJobEntity
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.ui.ReelsUploadDialog
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase22ResumableUploadTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: ImiChatDatabase
    private lateinit var jobDao: ReelUploadJobDao
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, ImiChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        jobDao = database.reelUploadJobDao()
        tempDir = File(context.cacheDir, "imi_processed_reels").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
    }

    private fun sampleVideoMetadata(
        sizeBytes: Long = 5L * 1024L * 1024L,
        durationMillis: Long? = 15_000L,
        widthPx: Int = 1080,
        heightPx: Int = 1920,
        rotationDegrees: Int = 0,
        frameRateFps: Float = 30f,
        videoCodec: String? = MediaFormat.MIMETYPE_VIDEO_AVC,
        audioCodec: String? = MediaFormat.MIMETYPE_AUDIO_AAC,
        hasAudio: Boolean = true,
        bitrateBps: Long = 1_500_000L,
        mimeType: String = "video/mp4",
        isCorrupted: Boolean = false,
        hasVideoTrack: Boolean = true
    ): PickedMediaMetadata = PickedMediaMetadata(
        uriString = "content://media/external/video/media/42",
        displayName = "sample.mp4",
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        durationMillis = durationMillis,
        kind = MediaKind.VIDEO,
        widthPx = widthPx,
        heightPx = heightPx,
        rotationDegrees = rotationDegrees,
        frameRateFps = frameRateFps,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        hasAudio = hasAudio,
        bitrateBps = bitrateBps,
        isCorrupted = isCorrupted,
        hasVideoTrack = hasVideoTrack
    )

    private fun createTempVideoFile(name: String, sizeBytes: Int): File =
        File(tempDir, name).apply {
            writeBytes(ByteArray(sizeBytes) { idx -> (idx % 113).toByte() })
        }

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    // ------------------------------------------------------------------------
    // 1. Media Validation & Cloud URI Detection
    // ------------------------------------------------------------------------

    @Test
    fun mediaValidation_handlesValidCorruptCodecDurationStorageAndLanguages() {
        assertNull(
            MediaUploadManager.validateMetadata(
                metadata = sampleVideoMetadata(),
                isOnline = true,
                freeStorageBytes = 200L * 1024L * 1024L
            )
        )
        assertEquals(
            MediaValidationError.CORRUPT_MEDIA,
            MediaUploadManager.validateMetadata(sampleVideoMetadata(isCorrupted = true), isOnline = true)
        )
        assertEquals(
            MediaValidationError.CORRUPT_MEDIA,
            MediaUploadManager.validateMetadata(sampleVideoMetadata(hasVideoTrack = false), isOnline = true)
        )
        assertEquals(
            MediaValidationError.UNSUPPORTED_CODEC,
            MediaUploadManager.validateMetadata(sampleVideoMetadata(videoCodec = "video/av01"), isOnline = true)
        )
        assertEquals(
            MediaValidationError.INVALID_DURATION,
            MediaUploadManager.validateMetadata(sampleVideoMetadata(durationMillis = 300L), isOnline = true)
        )
        assertEquals(
            MediaValidationError.INVALID_DURATION,
            MediaUploadManager.validateMetadata(sampleVideoMetadata(durationMillis = 185_000L), isOnline = true)
        )
        assertEquals(
            MediaValidationError.INSUFFICIENT_STORAGE,
            MediaUploadManager.validateMetadata(
                metadata = sampleVideoMetadata(sizeBytes = 10L * 1024L * 1024L),
                isOnline = true,
                freeStorageBytes = 12L * 1024L * 1024L
            )
        )
        // Offline allowed when requireOnline = false (local validation before queuing)
        assertNull(
            MediaUploadManager.validateMetadata(
                metadata = sampleVideoMetadata(),
                isOnline = false,
                requireOnline = false
            )
        )

        assertTrue(MediaUploadManager.isCloudBackedUri(Uri.parse("content://com.google.android.apps.docs.storage/document/123")))
        assertTrue(MediaUploadManager.isCloudBackedUri(Uri.parse("content://com.google.android.apps.photos.contentprovider/0/1")))
        assertFalse(MediaUploadManager.isCloudBackedUri(Uri.parse("content://media/external/video/media/42")))

        for (lang in AppLanguage.entries) {
            val strings = ImiTranslations.get(lang)
            for (err in listOf(
                MediaValidationError.INVALID_DURATION,
                MediaValidationError.CORRUPT_MEDIA,
                MediaValidationError.UNSUPPORTED_CODEC,
                MediaValidationError.INSUFFICIENT_STORAGE
            )) {
                val msg = MediaUploadManager.localizedValidationMessage(err, MediaKind.VIDEO, lang, strings)
                assertTrue("Expected non-blank message for $err / $lang", msg.isNotBlank())
            }
        }
    }

    // ------------------------------------------------------------------------
    // 2. Encoding Plan (Media3 YouTube/TikTok reference rules)
    // ------------------------------------------------------------------------

    @Test
    fun encodingPlan_preservesOrientationNeverUpscalesAndUsesSmartPassthrough() {
        // Portrait 1080x1920 -> 720x1280
        val portrait = ReelsVideoProcessor.planVideoEncoding(
            metadata = sampleVideoMetadata(widthPx = 1080, heightPx = 1920, bitrateBps = 4_000_000L),
            qualityPreset = VideoQualityPreset.P720,
            hasTrim = false,
            availableFreeBytes = 500L * 1024L * 1024L
        )
        assertEquals(720, portrait.targetWidthPx)
        assertEquals(1280, portrait.targetHeightPx)
        assertTrue(portrait.shouldScale)
        assertTrue(portrait.shouldTranscode)
        assertEquals(30, portrait.targetFrameRateFps)
        assertEquals(ReelsVideoProcessor.REFERENCE_AUDIO_BITRATE_BPS, portrait.targetAudioBitrateBps)

        // Landscape 1920x1080 -> 1280x720
        val landscape = ReelsVideoProcessor.planVideoEncoding(
            metadata = sampleVideoMetadata(widthPx = 1920, heightPx = 1080, bitrateBps = 4_000_000L),
            qualityPreset = VideoQualityPreset.P720,
            hasTrim = false
        )
        assertEquals(1280, landscape.targetWidthPx)
        assertEquals(720, landscape.targetHeightPx)
        assertTrue(landscape.shouldScale)

        // Rotated 90° (raw 1920x1080 displayed as 1080x1920) -> 720x1280
        val rotated = ReelsVideoProcessor.planVideoEncoding(
            metadata = sampleVideoMetadata(widthPx = 1920, heightPx = 1080, rotationDegrees = 90),
            qualityPreset = VideoQualityPreset.P720,
            hasTrim = false
        )
        assertEquals(720, rotated.targetWidthPx)
        assertEquals(1280, rotated.targetHeightPx)

        // Low-res 480x854 with P720 -> NEVER upscales & passthrough when compliant H.264 MP4
        val lowRes = ReelsVideoProcessor.planVideoEncoding(
            metadata = sampleVideoMetadata(widthPx = 480, heightPx = 854, bitrateBps = 1_100_000L),
            qualityPreset = VideoQualityPreset.P720,
            hasTrim = false
        )
        assertEquals(480, lowRes.targetWidthPx)
        assertEquals(854, lowRes.targetHeightPx)
        assertFalse(lowRes.shouldScale)
        assertFalse(lowRes.shouldTranscode)
        assertEquals("passthrough_compliant_h264", lowRes.reason)

        // HEVC input triggers H.264 compatibility transcode
        val hevc = ReelsVideoProcessor.planVideoEncoding(
            metadata = sampleVideoMetadata(
                widthPx = 720,
                heightPx = 1280,
                videoCodec = MediaFormat.MIMETYPE_VIDEO_HEVC,
                bitrateBps = 1_200_000L
            ),
            qualityPreset = VideoQualityPreset.P720,
            hasTrim = false
        )
        assertTrue(hevc.needsHevcTranscode)
        assertTrue(hevc.shouldTranscode)

        // Silent video disables audio encoding
        val silent = ReelsVideoProcessor.planVideoEncoding(
            metadata = sampleVideoMetadata(widthPx = 720, heightPx = 1280, hasAudio = false, audioCodec = null),
            qualityPreset = VideoQualityPreset.P720,
            hasTrim = false
        )
        assertFalse(silent.preserveAudio)
        assertEquals(0, silent.targetAudioBitrateBps)

        // Insufficient storage flagged honestly
        val noSpace = ReelsVideoProcessor.planVideoEncoding(
            metadata = sampleVideoMetadata(sizeBytes = 25L * 1024L * 1024L, widthPx = 1080, heightPx = 1920),
            qualityPreset = VideoQualityPreset.P720,
            hasTrim = false,
            availableFreeBytes = 1024L
        )
        assertFalse(noSpace.hasSufficientStorage)
        assertEquals("insufficient_storage", noSpace.reason)
    }

    // ------------------------------------------------------------------------
    // 3. State Machine & Honest Progress
    // ------------------------------------------------------------------------

    @Test
    fun stateMachine_enforcesStrictTransitionsAndHonestMonotonicProgress() {
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.SELECTED, ReelUploadState.VALIDATING))
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.VALIDATING, ReelUploadState.PROCESSING))
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.PROCESSING, ReelUploadState.PREPARING))
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.PREPARING, ReelUploadState.QUEUED))
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.QUEUED, ReelUploadState.UPLOADING))
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.UPLOADING, ReelUploadState.VERIFYING))
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.VERIFYING, ReelUploadState.PUBLISHING))
        assertTrue(ReelUploadStateMachine.canTransition(ReelUploadState.PUBLISHING, ReelUploadState.PUBLISHED))

        // PUBLISHED MUST strictly come from PUBLISHING
        assertFalse(ReelUploadStateMachine.canTransition(ReelUploadState.UPLOADING, ReelUploadState.PUBLISHED))
        assertFalse(ReelUploadStateMachine.canTransition(ReelUploadState.VERIFYING, ReelUploadState.PUBLISHED))
        assertFalse(ReelUploadStateMachine.canTransition(ReelUploadState.QUEUED, ReelUploadState.PUBLISHED))
        assertFalse(ReelUploadStateMachine.canTransition(ReelUploadState.SELECTED, ReelUploadState.PUBLISHED))

        // Terminal states cannot reopen
        assertFalse(ReelUploadStateMachine.canTransition(ReelUploadState.PUBLISHED, ReelUploadState.UPLOADING))
        assertFalse(ReelUploadStateMachine.canTransition(ReelUploadState.PERMANENT_FAILURE, ReelUploadState.QUEUED))
        assertFalse(ReelUploadStateMachine.canTransition(ReelUploadState.CANCELLED, ReelUploadState.UPLOADING))

        val pVal = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.VALIDATING)
        val pProc0 = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PROCESSING, processingFraction = 0f)
        val pProc1 = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PROCESSING, processingFraction = 1f)
        val pPrep = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PREPARING)
        val pUp0 = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.UPLOADING, confirmedBytes = 0, totalBytes = 1000)
        val pUpHalf = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.UPLOADING, confirmedBytes = 500, totalBytes = 1000)
        val pUpFull = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.UPLOADING, confirmedBytes = 1000, totalBytes = 1000)
        val pVer = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.VERIFYING)
        val pPub = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PUBLISHING)
        val pDone = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PUBLISHED)

        assertTrue(pVal < pProc0 && pProc0 < pProc1 && pProc1 < pPrep && pPrep < pUp0)
        assertTrue(pUp0 < pUpHalf && pUpHalf < pUpFull && pUpFull < pVer && pVer < pPub && pPub < pDone)
        assertEquals(1.0f, pDone, 0.0001f)

        // All 6 languages produce localized labels for every state
        for (lang in AppLanguage.entries) {
            for (state in ReelUploadState.entries) {
                assertTrue(ReelUploadStateMachine.localizedStateLabel(state, lang).isNotBlank())
            }
        }
    }

    // ------------------------------------------------------------------------
    // 4. Cloudinary Chunked Uploader (Headers, Retries, Final Response Verification)
    // ------------------------------------------------------------------------

    @Test
    fun chunkedUploader_buildsRangesAndValidatesFinalResponseStrictly() {
        assertTrue(CloudinaryChunkedUploader.buildChunkRanges(0L).isEmpty())

        val single = CloudinaryChunkedUploader.buildChunkRanges(2_000L, chunkSizeBytes = 10_000L)
        assertEquals(1, single.size)
        assertEquals("bytes 0-1999/2000", single[0].toContentRangeHeader())

        val exact = CloudinaryChunkedUploader.buildChunkRanges(20_000L, chunkSizeBytes = 10_000L)
        assertEquals(2, exact.size)
        assertEquals("bytes 0-9999/20000", exact[0].toContentRangeHeader())
        assertEquals("bytes 10000-19999/20000", exact[1].toContentRangeHeader())

        val uneven = CloudinaryChunkedUploader.buildChunkRanges(25_000L, chunkSizeBytes = 10_000L)
        assertEquals(3, uneven.size)
        assertEquals("bytes 20000-24999/25000", uneven[2].toContentRangeHeader())

        // Intermediate chunk 200 without secure_url is rejected
        assertNull(CloudinaryChunkedUploader.validateFinalResponseJson("""{"done":false,"bytes":10000}"""))
        // Untrusted host is rejected
        assertNull(
            CloudinaryChunkedUploader.validateFinalResponseJson(
                """{"secure_url":"https://evil.example/v.mp4","resource_type":"video"}"""
            )
        )
        // Mismatched public_id is rejected
        assertNull(
            CloudinaryChunkedUploader.validateFinalResponseJson(
                """{"secure_url":"https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u2/other.mp4","resource_type":"video","public_id":"imi_reels/u2/other"}""",
                expectedPublicId = "reel1",
                expectedFolder = "imi_reels/u1"
            )
        )
        // Valid final payload accepted
        val ok = CloudinaryChunkedUploader.validateFinalResponseJson(
            """{"secure_url":"https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u1/reel1.mp4","resource_type":"video","public_id":"imi_reels/u1/reel1","bytes":25000}""",
            expectedPublicId = "reel1",
            expectedFolder = "imi_reels/u1"
        )
        assertNotNull(ok)
        assertEquals(25_000L, ok?.bytes)
    }

    @Test
    fun chunkedUploader_sendsHeadersRetriesTransient503AndRejectsMissingFinalUrl() = runBlocking {
        val file = createTempVideoFile("chunk_test.mp4", 25_000)
        val seenUploadIds = CopyOnWriteArrayList<String?>()
        val seenRanges = CopyOnWriteArrayList<String?>()
        val confirmedOffsets = CopyOnWriteArrayList<Long>()
        val chunk1Attempts = AtomicInteger(0)

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenUploadIds += req.header("X-Unique-Upload-Id")
                val range = req.header("Content-Range")
                seenRanges += range
                when {
                    range == "bytes 0-9999/25000" -> jsonResponse(req, 200, """{"done":false}""")
                    range == "bytes 10000-19999/25000" -> {
                        if (chunk1Attempts.incrementAndGet() == 1) {
                            jsonResponse(req, 503, """{"error":{"message":"temporary"}}""")
                        } else {
                            jsonResponse(req, 200, """{"done":false}""")
                        }
                    }
                    else -> jsonResponse(
                        req,
                        200,
                        """{"secure_url":"https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u1/r1.mp4","resource_type":"video","public_id":"imi_reels/u1/r1","bytes":25000}"""
                    )
                }
            })
            .build()

        val result = CloudinaryChunkedUploader.uploadFile(
            client = mockClient,
            file = file,
            uploadUrl = "https://api.cloudinary.com/v1_1/demo/video/upload",
            uploadId = "up_chunk_test_001",
            contentType = "video/mp4",
            apiKey = "k",
            timestamp = "1700000000",
            folder = "imi_reels/u1",
            publicId = "r1",
            signature = "sig",
            signatureExpiresAtSec = (System.currentTimeMillis() / 1000L) + 600L,
            chunkSizeBytes = 10_000L,
            onChunkConfirmed = { confirmedOffsets += it }
        )

        assertEquals("https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u1/r1.mp4", result.secureUrl)
        assertTrue(seenUploadIds.all { it == "up_chunk_test_001" })
        assertEquals(
            listOf("bytes 0-9999/25000", "bytes 10000-19999/25000", "bytes 10000-19999/25000", "bytes 20000-24999/25000"),
            seenRanges
        )
        assertEquals(listOf(10_000L, 20_000L, 25_000L), confirmedOffsets)

        // Permanent 413 must abort immediately without retrying
        val attempts413 = AtomicInteger(0)
        val client413 = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                attempts413.incrementAndGet()
                jsonResponse(chain.request(), 413, """{"error":{"message":"too large"}}""")
            })
            .build()
        try {
            CloudinaryChunkedUploader.uploadFile(
                client = client413,
                file = file,
                uploadUrl = "https://api.cloudinary.com/v1_1/demo/video/upload",
                uploadId = "up_chunk_413",
                contentType = "video/mp4",
                apiKey = "k",
                timestamp = "1700000000",
                folder = "imi_reels/u1",
                publicId = "r1",
                signature = "sig",
                signatureExpiresAtSec = (System.currentTimeMillis() / 1000L) + 600L,
                chunkSizeBytes = 10_000L
            )
            fail("Expected 413 failure")
        } catch (ex: ReelUploadDiagnosticException) {
            assertEquals(ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE, ex.diagnosticCode)
            assertEquals(1, attempts413.get())
        }

        // Final chunk returning 200 without secure_url must fail verification
        val missingUrlClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                jsonResponse(chain.request(), 200, """{"done":false}""")
            })
            .build()
        try {
            CloudinaryChunkedUploader.uploadFile(
                client = missingUrlClient,
                file = file,
                uploadUrl = "https://api.cloudinary.com/v1_1/demo/video/upload",
                uploadId = "up_missing_url",
                contentType = "video/mp4",
                apiKey = "k",
                timestamp = "1700000000",
                folder = "imi_reels/u1",
                publicId = "r1",
                signature = "sig",
                signatureExpiresAtSec = (System.currentTimeMillis() / 1000L) + 600L,
                chunkSizeBytes = 100_000L
            )
            fail("Expected verification failure")
        } catch (ex: ReelUploadDiagnosticException) {
            assertEquals(ReelUploadDiagnostics.CODE_VERIFICATION_FAILED, ex.diagnosticCode)
        }
    }

    // ------------------------------------------------------------------------
    // 5. Room Persistence & Multi-Account Owner Isolation
    // ------------------------------------------------------------------------

    @Test
    fun roomDao_enforcesOwnerIsolationAndLogoutCleanup() = runBlocking {
        val jobA = ReelUploadJobEntity(
            uploadId = "up_a1",
            reelId = "reel_a1",
            ownerUid = "userA",
            caption = "Account A secret reel",
            sourceUri = "content://media/1",
            totalBytes = 12_000L,
            confirmedUploadedBytes = 6_000L,
            uploadState = ReelUploadState.WAITING_FOR_NETWORK.name
        )
        val jobB = ReelUploadJobEntity(
            uploadId = "up_b1",
            reelId = "reel_b1",
            ownerUid = "userB",
            caption = "Account B reel",
            sourceUri = "content://media/2",
            totalBytes = 8_000L,
            confirmedUploadedBytes = 0L,
            uploadState = ReelUploadState.QUEUED.name
        )
        jobDao.upsertJob(jobA)
        jobDao.upsertJob(jobB)

        // Account B cannot observe, query, or delete Account A's job
        val jobsForB = jobDao.observeActiveJobsForUser("userB").first()
        assertEquals(listOf("up_b1"), jobsForB.map { it.uploadId })
        assertNull(jobDao.getJobForUser("userB", "up_a1"))
        jobDao.deleteJobForUser("userB", "up_a1")
        assertNotNull(jobDao.getJobForUser("userA", "up_a1"))

        // clearAllJobs wipes everything on logout
        jobDao.clearAllJobs()
        assertTrue(jobDao.observeJobsForUser("userA").first().isEmpty())
        assertTrue(jobDao.observeJobsForUser("userB").first().isEmpty())
    }

    // ------------------------------------------------------------------------
    // 6. ReelUploadCoordinator (Idempotency, Skip Re-upload, Offline, Concurrency)
    // ------------------------------------------------------------------------

    @Test
    fun coordinator_skipsReuploadWhenUrlPersistedAndRefreshesExpiredSignatureIdempotently() = runBlocking {
        val file = createTempVideoFile("coord_test.mp4", 12_000)
        val prepareCalls = AtomicInteger(0)
        val submitCalls = AtomicInteger(0)
        val uploadCalls = AtomicInteger(0)
        val seenPrepareReelIds = CopyOnWriteArrayList<String>()

        val mockApiHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val bodyStr = okio.Buffer().also { req.body?.writeTo(it) }.readUtf8()
                when (path) {
                    "/api/v1/reels/prepare" -> {
                        prepareCalls.incrementAndGet()
                        val match = Regex(""""reelId":"([^"]+)"""").find(bodyStr)?.groupValues?.get(1).orEmpty()
                        seenPrepareReelIds += match
                        val exp = (System.currentTimeMillis() / 1000L) + 1800L
                        jsonResponse(
                            req,
                            200,
                            """{"ok":true,"data":{"reelId":"$match","storagePath":"reels/u1/$match/video.mp4","uploadUrl":"https://api.cloudinary.com/v1_1/demo/video/upload","signatureExpiresAt":$exp,"uploadParams":{"apiKey":"k","timestamp":"1700000000","folder":"imi_reels/u1","publicId":"$match","signature":"sig_fresh","signatureExpiresAt":$exp}}}"""
                        )
                    }
                    "/api/v1/reels/submit" -> {
                        submitCalls.incrementAndGet()
                        jsonResponse(req, 200, """{"ok":true,"data":{"status":"pending"}}""")
                    }
                    else -> jsonResponse(req, 404, """{"error":"not_found"}""")
                }
            })
            .build()

        val mockUploadHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                uploadCalls.incrementAndGet()
                val req = chain.request()
                jsonResponse(
                    req,
                    200,
                    """{"secure_url":"https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u1/fixedReel.mp4","resource_type":"video","public_id":"imi_reels/u1/fixedReel","bytes":12000}"""
                )
            })
            .build()

        val onlineFlag = AtomicBoolean(false)
        val coordinator = ReelUploadCoordinator(
            context = context,
            jobDao = jobDao,
            apiClient = ImiApiClient(baseUrl = "https://mock.imi.test", httpClient = mockApiHttp),
            uploadHttpClient = mockUploadHttp,
            isOnlineCheck = { onlineFlag.get() }
        )

        val job = coordinator.createOrGetJob(
            ownerUid = "u1",
            sourceUri = Uri.fromFile(file).toString(),
            preparedFile = file,
            caption = "Resumable test",
            existingUploadId = "up_fixed_01",
            existingReelId = "fixedReel"
        )

        // 1) Offline -> WAITING_FOR_NETWORK
        val offlineRes = coordinator.executeJob("u1", job.uploadId, { "tok" })
        assertTrue(offlineRes.isFailure)
        assertEquals(ReelUploadState.WAITING_FOR_NETWORK.name, jobDao.getJobForUser("u1", job.uploadId)?.uploadState)

        // 2) Online with EXPIRED signature -> re-prepares with SAME reelId & publishes cleanly
        onlineFlag.set(true)
        val expiredJob = jobDao.getJobForUser("u1", job.uploadId)!!.copy(
            uploadUrl = "https://api.cloudinary.com/v1_1/demo/video/upload",
            uploadParamsJson = """{"apiKey":"k","timestamp":"1","folder":"imi_reels/u1","publicId":"fixedReel","signature":"old"}""",
            signatureExpiresAtSec = 100L // expired
        )
        jobDao.upsertJob(expiredJob)

        val pubRes = coordinator.executeJob("u1", job.uploadId, { "tok" })
        assertTrue(pubRes.isSuccess)
        assertEquals("fixedReel", pubRes.getOrNull())
        assertEquals(1, prepareCalls.get())
        assertEquals(listOf("fixedReel"), seenPrepareReelIds)
        assertEquals(1, uploadCalls.get())
        assertEquals(1, submitCalls.get())
        assertEquals(ReelUploadState.PUBLISHED.name, jobDao.getJobForUser("u1", job.uploadId)?.uploadState)

        // 3) Job with uploadedVideoUrl already persisted skips Cloudinary re-upload completely!
        val jobAlreadyUploaded = ReelUploadJobEntity(
            uploadId = "up_skip_02",
            reelId = "skipReel02",
            ownerUid = "u1",
            caption = "Already uploaded",
            sourceUri = "content://media/99",
            storagePath = "reels/u1/skipReel02/video.mp4",
            uploadedVideoUrl = "https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u1/skipReel02.mp4",
            totalBytes = 10_000L,
            confirmedUploadedBytes = 10_000L,
            uploadState = ReelUploadState.RETRYABLE_FAILURE.name
        )
        jobDao.upsertJob(jobAlreadyUploaded)
        val skipRes = coordinator.executeJob("u1", "up_skip_02", { "tok" })
        assertTrue(skipRes.isSuccess)
        assertEquals(1, uploadCalls.get()) // STILL 1 — zero re-upload!
        assertEquals(2, submitCalls.get())

        // 4) Duplicate concurrent execution guard blocks second run
        val slowUploadClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Thread.sleep(250)
                val req = chain.request()
                val id = if (req.header("X-Unique-Upload-Id") == "up_conc_03") "concReel" else "fixedReel"
                jsonResponse(
                    req,
                    200,
                    """{"secure_url":"https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u1/$id.mp4","resource_type":"video","public_id":"imi_reels/u1/$id","bytes":12000}"""
                )
            })
            .build()
        val file2 = createTempVideoFile("coord_conc.mp4", 12_000)
        val concCoord = ReelUploadCoordinator(
            context = context,
            jobDao = jobDao,
            apiClient = ImiApiClient(baseUrl = "https://mock.imi.test", httpClient = mockApiHttp),
            uploadHttpClient = slowUploadClient,
            isOnlineCheck = { true }
        )
        val jobConc = concCoord.createOrGetJob(
            ownerUid = "u1",
            sourceUri = Uri.fromFile(file2).toString(),
            preparedFile = file2,
            caption = "Concurrency",
            existingUploadId = "up_conc_03",
            existingReelId = "concReel"
        )
        val firstRun = async { concCoord.executeJob("u1", jobConc.uploadId, { "tok" }) }
        delay(40)
        val secondRun = concCoord.executeJob("u1", jobConc.uploadId, { "tok" })
        assertTrue(secondRun.isFailure)
        assertEquals(ReelUploadDiagnostics.CODE_ABORTED, (secondRun.exceptionOrNull() as? ReelUploadDiagnosticException)?.diagnosticCode)
        val firstRes = firstRun.await()
        assertTrue("firstRun failed: ${firstRes.exceptionOrNull()?.stackTraceToString()}", firstRes.isSuccess)
    }

    @Test
    fun coordinator_classifiesPermanent400AndRetryable503Honestly() = runBlocking {
        val file = createTempVideoFile("err_test.mp4", 4_000)
        val statusToReturn = AtomicInteger(503)
        val apiClient = ImiApiClient(
            baseUrl = "https://mock.imi.test",
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    jsonResponse(chain.request(), statusToReturn.get(), """{"error":"err"}""")
                })
                .build()
        )
        val coordinator = ReelUploadCoordinator(
            context = context,
            jobDao = jobDao,
            apiClient = apiClient,
            uploadHttpClient = OkHttpClient(),
            isOnlineCheck = { true }
        )
        val job503 = coordinator.createOrGetJob("u1", Uri.fromFile(file).toString(), file, "503 job", "up_503", "reel503")
        coordinator.executeJob("u1", job503.uploadId, { "tok" })
        assertEquals(ReelUploadState.RETRYABLE_FAILURE.name, jobDao.getJobForUser("u1", job503.uploadId)?.uploadState)

        statusToReturn.set(400)
        val job400 = coordinator.createOrGetJob("u1", Uri.fromFile(file).toString(), file, "400 job", "up_400", "reel400")
        coordinator.executeJob("u1", job400.uploadId, { "tok" })
        assertEquals(ReelUploadState.PERMANENT_FAILURE.name, jobDao.getJobForUser("u1", job400.uploadId)?.uploadState)
    }

    // ------------------------------------------------------------------------
    // 7. Compose UI Recovery Card & 48.dp Touch Targets
    // ------------------------------------------------------------------------

    @Test
    fun uploadDialog_rendersRecoverableRoomJobCardWithAccessibleTouchTargets() {
        var resumedId: String? = null
        var cancelledId: String? = null
        val job = ReelUploadJobEntity(
            uploadId = "up_ui_01",
            reelId = "reel_ui_01",
            ownerUid = "u1",
            caption = "My Pending Reel",
            sourceUri = "content://media/1",
            totalBytes = 10L * 1024L * 1024L,
            confirmedUploadedBytes = 6L * 1024L * 1024L,
            uploadState = ReelUploadState.WAITING_FOR_NETWORK.name
        )

        composeRule.setContent {
            IMITheme {
                CompositionLocalProvider(
                    LocalAppLanguage provides AppLanguage.ENGLISH,
                    LocalAppStrings provides ImiTranslations.get(AppLanguage.ENGLISH)
                ) {
                    ReelsUploadDialog(
                        creatorHandle = "@imi_tester",
                        captionDraft = "",
                        onCaptionChange = {},
                        uploading = false,
                        onEditCreatorPage = {},
                        onPickVideo = {},
                        activeUploadJobs = listOf(job),
                        onResumeUploadJob = { resumedId = it.uploadId },
                        onCancelUploadJob = { cancelledId = it.uploadId },
                        onDismiss = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("reels_pending_jobs_list").assertIsDisplayed()
        composeRule.onNodeWithTag("reels_job_card_up_ui_01").assertIsDisplayed()
        composeRule.onNodeWithText("My Pending Reel").assertIsDisplayed()
        composeRule.onNodeWithTag("reels_job_resume_up_ui_01").assertHeightIsAtLeast(48.dp).performScrollTo().performClick()
        assertEquals("up_ui_01", resumedId)
        composeRule.onNodeWithTag("reels_job_cancel_up_ui_01").assertHeightIsAtLeast(48.dp).performScrollTo().performClick()
        assertEquals("up_ui_01", cancelledId)
    }
}
