package com.walid.chat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import com.walid.chat.core.recommendations.ReelsBehavioralEngine
import com.walid.chat.core.upload.CloudinaryChunkedUploader
import com.walid.chat.core.upload.ReelUploadCoordinator
import com.walid.chat.core.upload.ReelUploadState
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.ReelBehaviorEntity
import com.walid.chat.data.model.ReelItem
import com.walid.chat.data.repository.ImiApiClient
import kotlinx.coroutines.CancellationException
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase3ReelsRegressionTest {

    private lateinit var context: Context
    private lateinit var tempFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val dir = File(context.cacheDir, "imi_processed_reels").apply { mkdirs() }
        tempFile = File(dir, "phase3_test_reel.mp4").apply {
            writeBytes(ByteArray(4096) { idx -> (idx % 61).toByte() })
        }
    }

    @After
    fun tearDown() {
        runCatching { tempFile.delete() }
        runBlocking {
            runCatching { ImiChatDatabase.getInstance(context).reelUploadJobDao().clearAllJobs() }
            runCatching { ImiChatDatabase.getInstance(context).chatDao().clearBehaviors() }
        }
    }

    @Test
    fun parseRetryAfterHandlesSecondsDatesClampingAndInvalidInputs() {
        val now = 1_700_000_000_000L
        assertEquals(2_000L, ReelUploadDiagnostics.parseRetryAfterMs("2", nowMillis = now))
        assertEquals(15_000L, ReelUploadDiagnostics.parseRetryAfterMs("120", nowMillis = now, maxDelayMs = 15_000L))
        assertNull(ReelUploadDiagnostics.parseRetryAfterMs("0", nowMillis = now))
        assertNull(ReelUploadDiagnostics.parseRetryAfterMs("-5", nowMillis = now))
        assertNull(ReelUploadDiagnostics.parseRetryAfterMs("not-a-date", nowMillis = now))

        val futureDate = ZonedDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(now + 4_000L),
            ZoneOffset.UTC
        ).format(DateTimeFormatter.RFC_1123_DATE_TIME)
        val parsed = ReelUploadDiagnostics.parseRetryAfterMs(futureDate, nowMillis = now)
        assertTrue("Expected positive Retry-After from HTTP-date, got $parsed", parsed != null && parsed in 3_000L..5_000L)
    }

    @Test
    fun uploaderRejectsUntrustedHostAndHonorsRetryAfterOn429() = runBlocking {
        val untrustedClient = OkHttpClient.Builder().build()
        try {
            CloudinaryChunkedUploader.uploadFile(
                client = untrustedClient,
                file = tempFile,
                uploadUrl = "https://evil.example.com/v1_1/demo/video/upload",
                uploadId = "up_untrusted_1",
                contentType = "video/mp4",
                apiKey = "k",
                timestamp = "123",
                folder = "imi_reels/u1",
                publicId = "r1",
                signature = "sig",
                signatureExpiresAtSec = (System.currentTimeMillis() / 1000L) + 3600L
            )
            fail("Expected CODE_CLOUDINARY_UNAVAILABLE for untrusted host")
        } catch (err: ReelUploadDiagnosticException) {
            assertEquals(ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE, err.diagnosticCode)
        }

        // Bare 429 WITHOUT Retry-After must NOT hammer in a loop
        val bareAttempts = AtomicInteger(0)
        val bare429Client = mockClient { req ->
            bareAttempts.incrementAndGet()
            jsonResponse(req, 429, """{"error":{"message":"rate limited"}}""")
        }
        try {
            CloudinaryChunkedUploader.uploadFile(
                client = bare429Client,
                file = tempFile,
                uploadUrl = "https://api.cloudinary.com/v1_1/demo/video/upload",
                uploadId = "up_bare429_1",
                contentType = "video/mp4",
                apiKey = "k",
                timestamp = "123",
                folder = "imi_reels/u1",
                publicId = "r1",
                signature = "sig",
                signatureExpiresAtSec = (System.currentTimeMillis() / 1000L) + 3600L
            )
            fail("Expected CODE_QUOTA_EXCEEDED on bare 429")
        } catch (err: ReelUploadDiagnosticException) {
            assertEquals(ReelUploadDiagnostics.CODE_QUOTA_EXCEEDED, err.diagnosticCode)
        }
        assertEquals(1, bareAttempts.get())

        // 429 WITH short Retry-After MUST retry and succeed
        val retryAttempts = AtomicInteger(0)
        val retry429Client = mockClient { req ->
            val n = retryAttempts.incrementAndGet()
            if (n == 1) {
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("Retry-After", "1")
                    .body("""{"error":{"message":"slow down"}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            } else {
                jsonResponse(
                    req,
                    200,
                    """{"secure_url":"https://res.cloudinary.com/demo/video/upload/v1/imi_reels/u1/r1.mp4","public_id":"imi_reels/u1/r1","resource_type":"video","bytes":4096}"""
                )
            }
        }
        val result = CloudinaryChunkedUploader.uploadFile(
            client = retry429Client,
            file = tempFile,
            uploadUrl = "https://api.cloudinary.com/v1_1/demo/video/upload",
            uploadId = "up_retry429_1",
            contentType = "video/mp4",
            apiKey = "k",
            timestamp = "123",
            folder = "imi_reels/u1",
            publicId = "r1",
            signature = "sig",
            signatureExpiresAtSec = (System.currentTimeMillis() / 1000L) + 3600L
        )
        assertEquals(2, retryAttempts.get())
        assertTrue(result.secureUrl.startsWith("https://res.cloudinary.com/"))
    }

    @Test
    fun coordinatorDetectsModifiedFileOnResumeAndProtectsCancelledJob() = runBlocking {
        val db = ImiChatDatabase.getInstance(context)
        val dao = db.reelUploadJobDao()
        val coordinator = ReelUploadCoordinator(
            context = context,
            jobDao = dao,
            apiClient = ImiApiClient(baseUrl = "https://imi.example.test", httpClient = mockClient { req ->
                jsonResponse(req, 500, """{"ok":false}""")
            }),
            uploadHttpClient = mockClient { req -> jsonResponse(req, 500, """{"error":"fail"}""") },
            isOnlineCheck = { true }
        )

        val job = coordinator.createOrGetJob(
            ownerUid = "owner_1",
            sourceUri = tempFile.toURI().toString(),
            preparedFile = tempFile,
            caption = "Phase 3 test"
        )
        // Mutate file size on disk to simulate swap/corruption before resume
        tempFile.writeBytes(ByteArray(2048) { 7 })

        val resumeResult = coordinator.executeJob(
            ownerUid = "owner_1",
            uploadId = job.uploadId,
            fetchToken = { "tok" }
        )
        assertTrue(resumeResult.isFailure)
        val err = resumeResult.exceptionOrNull() as? ReelUploadDiagnosticException
        assertEquals(ReelUploadDiagnostics.CODE_INVALID_MEDIA, err?.diagnosticCode)
        assertEquals("file_fingerprint_mismatch", err?.stage)

        // Cancelled job must never be revived on executeJob
        val job2 = coordinator.createOrGetJob(
            ownerUid = "owner_1",
            sourceUri = tempFile.toURI().toString(),
            preparedFile = tempFile,
            caption = "Cancel test"
        )
        coordinator.cancelJob("owner_1", job2.uploadId)
        val afterCancel = coordinator.executeJob("owner_1", job2.uploadId, fetchToken = { "tok" })
        assertTrue(afterCancel.exceptionOrNull() is CancellationException)
        assertEquals(ReelUploadState.CANCELLED.name, dao.getJobForUser("owner_1", job2.uploadId)?.uploadState)
    }

    @Test
    fun behavioralEngineDeduplicatesIgnoresFutureTimestampsAndSanitizesNaN() {
        val now = 1_700_000_000_000L
        val reelA = sampleReel("r1", "u1", createdAt = now - 60_000L, likes = Int.MAX_VALUE / 2, views = Int.MAX_VALUE / 2)
        val reelADup = sampleReel("r1", "u1", createdAt = now - 60_000L)
        val reelBlank = sampleReel("", "u2", createdAt = now - 60_000L)
        val reelFuture = sampleReel("r_future", "u3", createdAt = now + 86_400_000L)

        val filtered = ReelsBehavioralEngine.filterPrivacyAndIntegrity(listOf(reelA, reelADup, reelBlank, reelFuture))
        assertEquals(listOf("r1", "r_future"), filtered.map { it.id })

        val badBehavior = ReelBehaviorEntity(
            reelId = "r1",
            authorUid = "u1",
            tagsCsv = "math",
            totalWatchMs = 1000L,
            maxCompletionRatio = Float.NaN,
            skipCount = 0,
            liked = true,
            commented = false,
            shared = false,
            bookmarked = false,
            lastInteractedAtMillis = now
        )
        val signal = ReelsBehavioralEngine.computeBehaviorSignal(badBehavior)
        assertTrue("Signal must be finite, got $signal", signal.isFinite())

        val bayesian = ReelsBehavioralEngine.computeBayesianEngagementRate(reelA, priorWeight = Float.NaN, priorRate = Float.POSITIVE_INFINITY)
        assertTrue("Bayesian rate must be finite, got $bayesian", bayesian.isFinite())

        val ranked = ReelsBehavioralEngine.rankForYouReels(
            reels = listOf(reelA, reelADup, reelFuture),
            behaviors = listOf(badBehavior),
            followedCreatorUids = emptySet(),
            nowMillis = now
        )
        assertEquals(2, ranked.size)
        assertFalse(ranked.any { it.id.isBlank() })
    }

    private fun sampleReel(
        id: String,
        ownerUid: String,
        createdAt: Long,
        likes: Int = 5,
        views: Int = 100
    ) = ReelItem(
        id = id,
        ownerUid = ownerUid,
        ownerHandle = "@$ownerUid",
        caption = "#math lesson",
        mediaPath = "https://res.cloudinary.com/demo/video/upload/v1/imi_reels/$ownerUid/$id.mp4",
        likesCount = likes,
        commentsCount = 1,
        viewsCount = views,
        durationSec = 15,
        createdAtMillis = createdAt,
        status = "approved"
    )

    private fun mockClient(handler: (okhttp3.Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
}
