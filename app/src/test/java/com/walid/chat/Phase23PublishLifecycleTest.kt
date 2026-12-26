package com.walid.chat

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.upload.ReelUploadCoordinator
import com.walid.chat.core.upload.ReelUploadState
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.ReelUploadJobDao
import com.walid.chat.data.local.ReelUploadJobEntity
import com.walid.chat.data.repository.ImiApiClient
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase23PublishLifecycleTest {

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

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun pub09_lostSubmitResponseRecoversViaStatusEndpointWithoutDuplicateOrReupload() = runBlocking {
        val statusCalls = AtomicInteger(0)
        val submitCalls = AtomicInteger(0)
        val uploadCalls = AtomicInteger(0)
        val capturedSubmitBodies = CopyOnWriteArrayList<String>()

        val mockApi = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val body = Buffer().also { req.body?.writeTo(it) }.readUtf8()
                when (req.url.encodedPath) {
                    "/api/v1/reels/submit" -> {
                        submitCalls.incrementAndGet()
                        capturedSubmitBodies += body
                        // Simulate dropped connection right AFTER server committed
                        throw IOException("Connection reset after server commit")
                    }
                    "/api/v1/reels/status" -> {
                        statusCalls.incrementAndGet()
                        jsonResponse(
                            req,
                            200,
                            """{"ok":true,"data":{"reelId":"reelLost09","exists":true,"status":"pending","publicationState":"PUBLISHING"}}"""
                        )
                    }
                    else -> jsonResponse(req, 404, """{"ok":false,"error":"not_found"}""")
                }
            })
            .build()

        val mockUpload = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                uploadCalls.incrementAndGet()
                jsonResponse(chain.request(), 500, "{}")
            })
            .build()

        val coordinator = ReelUploadCoordinator(
            context = context,
            jobDao = jobDao,
            apiClient = ImiApiClient(baseUrl = "https://mock.imi.test", httpClient = mockApi),
            uploadHttpClient = mockUpload,
            isOnlineCheck = { true }
        )

        jobDao.upsertJob(
            ReelUploadJobEntity(
                uploadId = "up_lost_09",
                reelId = "reelLost09",
                ownerUid = "userA",
                caption = "Lost response test",
                sourceUri = "content://media/1",
                storagePath = "reels/userA/reelLost09/video.mp4",
                uploadedVideoUrl = "https://res.cloudinary.com/demo/video/upload/v1/imi_reels/userA/reelLost09.mp4",
                totalBytes = 10_000L,
                confirmedUploadedBytes = 10_000L,
                uploadState = ReelUploadState.VERIFYING.name
            )
        )

        val result = coordinator.executeJob("userA", "up_lost_09", { "tok" })
        assertTrue("pub09 failed: ${result.exceptionOrNull()?.stackTraceToString()}", result.isSuccess)
        assertEquals("reelLost09", result.getOrNull())
        assertEquals(1, submitCalls.get())
        assertEquals(1, statusCalls.get())
        assertEquals(0, uploadCalls.get())
        assertTrue(capturedSubmitBodies.first().contains(""""uploadId":"up_lost_09""""))
        assertEquals(ReelUploadState.PUBLISHED.name, jobDao.getJobForUser("userA", "up_lost_09")?.uploadState)

        // PUB-05 / PUB-12: Repeat click/execution on already-PUBLISHED job is a safe no-op!
        val repeatResult = coordinator.executeJob("userA", "up_lost_09", { "tok" })
        assertTrue(repeatResult.isSuccess)
        assertEquals(1, submitCalls.get())
        assertEquals(1, statusCalls.get())
    }

    @Test
    fun pub07_cloudinarySuccessWithFirestore503RetainsUrlAndSkipsReuploadOnRetry() = runBlocking {
        val submitAttempts = AtomicInteger(0)
        val uploadAttempts = AtomicInteger(0)
        val mockApi = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/reels/submit" -> {
                        if (submitAttempts.incrementAndGet() == 1) {
                            jsonResponse(req, 503, """{"ok":false,"error":"temporary"}""")
                        } else {
                            jsonResponse(req, 200, """{"ok":true,"data":{"status":"pending","publicationState":"PUBLISHING"}}""")
                        }
                    }
                    "/api/v1/reels/status" -> jsonResponse(
                        req,
                        200,
                        """{"ok":true,"data":{"reelId":"reelPub07","exists":true,"status":"uploading","publicationState":"UPLOADING"}}"""
                    )
                    else -> jsonResponse(req, 404, """{"ok":false}""")
                }
            })
            .build()

        val mockUpload = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                uploadAttempts.incrementAndGet()
                jsonResponse(chain.request(), 500, "{}")
            })
            .build()

        val coordinator = ReelUploadCoordinator(
            context = context,
            jobDao = jobDao,
            apiClient = ImiApiClient(baseUrl = "https://mock.imi.test", httpClient = mockApi),
            uploadHttpClient = mockUpload,
            isOnlineCheck = { true }
        )

        jobDao.upsertJob(
            ReelUploadJobEntity(
                uploadId = "up_pub_07",
                reelId = "reelPub07",
                ownerUid = "userA",
                caption = "Firestore outage test",
                sourceUri = "content://media/2",
                storagePath = "reels/userA/reelPub07/video.mp4",
                uploadedVideoUrl = "https://res.cloudinary.com/demo/video/upload/v1/imi_reels/userA/reelPub07.mp4",
                totalBytes = 8_000L,
                confirmedUploadedBytes = 8_000L,
                uploadState = ReelUploadState.VERIFYING.name
            )
        )

        // First attempt: Firestore 503 -> RETRYABLE_FAILURE, URL strictly preserved
        val first = coordinator.executeJob("userA", "up_pub_07", { "tok" })
        assertTrue(first.isFailure)
        val afterFirst = jobDao.getJobForUser("userA", "up_pub_07")!!
        assertEquals(ReelUploadState.RETRYABLE_FAILURE.name, afterFirst.uploadState)
        assertEquals(
            "https://res.cloudinary.com/demo/video/upload/v1/imi_reels/userA/reelPub07.mp4",
            afterFirst.uploadedVideoUrl
        )

        // Retry: succeeds straight into PUBLISHED with zero Cloudinary re-upload!
        val second = coordinator.executeJob("userA", "up_pub_07", { "tok" })
        assertTrue(second.isSuccess)
        assertEquals(0, uploadAttempts.get())
        assertEquals(2, submitAttempts.get())
        assertEquals(ReelUploadState.PUBLISHED.name, jobDao.getJobForUser("userA", "up_pub_07")?.uploadState)
    }

    @Test
    fun pub16_cancelJobCallsServerCancelEndpointAndDeletesTempFile() = runBlocking {
        val tempFile = File(tempDir, "cancel_target.mp4").apply { writeBytes(ByteArray(1024)) }
        val calledPaths = CopyOnWriteArrayList<String>()
        val apiClient = ImiApiClient(
            baseUrl = "https://mock.imi.test",
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    calledPaths += req.url.encodedPath
                    jsonResponse(req, 200, """{"ok":true,"data":{"cancelled":true,"publicationState":"CANCELLED"}}""")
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

        jobDao.upsertJob(
            ReelUploadJobEntity(
                uploadId = "up_cancel_16",
                reelId = "reelCancel16",
                ownerUid = "userA",
                caption = "Cancel test",
                sourceUri = Uri.fromFile(tempFile).toString(),
                preparedFilePath = tempFile.absolutePath,
                storagePath = "reels/userA/reelCancel16/video.mp4",
                totalBytes = 1024L,
                uploadState = ReelUploadState.UPLOADING.name
            )
        )

        coordinator.cancelJob("userA", "up_cancel_16") { "tok" }
        assertEquals(ReelUploadState.CANCELLED.name, jobDao.getJobForUser("userA", "up_cancel_16")?.uploadState)
        assertEquals(listOf("/api/v1/reels/cancel"), calledPaths)
        assertFalse(tempFile.exists())
    }
}
