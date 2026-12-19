package com.walid.chat.data.repository

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.gson.JsonParser
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.MediaKind
import com.walid.chat.core.MediaUploadUiState
import com.walid.chat.core.MediaValidationError
import com.walid.chat.core.PickedMediaMetadata
import com.walid.chat.ui.MyCreatorPageDialog
import com.walid.chat.ui.ReelsUploadDialog
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReelsUploadPipelineTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private var app: FirebaseApp? = null
    private lateinit var tempVideoFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val appName = "imi-reels-pipeline-test"
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull { it.name == appName }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-imi-reels")
                    .setApplicationId("1:1234567890:android:reels123456")
                    .setApiKey("AIzaSyDummyKeyForRobolectricTestOnly")
                    .build(),
                appName
            )
        app = firebaseApp
        tempVideoFile = File(context.cacheDir, "sample_reel_upload.mp4").apply {
            // 96 KB binary payload so streaming chunk progress advances across multiple steps
            writeBytes(ByteArray(96 * 1024) { idx -> (idx % 127).toByte() })
        }
    }

    @After
    fun tearDown() {
        runCatching { tempVideoFile.delete() }
        runCatching { app?.delete() }
        app = null
    }

    @Test
    fun streamingMultipartUploadReportsRealProgressAndSubmitsVideoUrl() = runBlocking {
        var preparedReelId = ""
        var uploadedBinarySize = 0L
        var submittedVideoUrl = ""

        val apiHttp = mockClient { request ->
            val path = request.url.encodedPath
            val bodyBuf = Buffer()
            request.body?.writeTo(bodyBuf)
            val bodyJson = JsonParser.parseString(bodyBuf.readUtf8()).asJsonObject

            when (path) {
                "/api/v1/reels/prepare" -> {
                    preparedReelId = bodyJson.get("reelId").asString
                    jsonResponse(
                        request,
                        200,
                        """
                        {
                          "ok": true,
                          "data": {
                            "reelId": "$preparedReelId",
                            "status": "uploading",
                            "storagePath": "reels/userAlice/$preparedReelId/video.mp4",
                            "uploadProvider": "cloudinary",
                            "uploadUrl": "https://api.cloudinary.com/v1_1/imi_demo/video/upload",
                            "uploadParams": {
                              "provider": "cloudinary",
                              "apiKey": "key_123",
                              "timestamp": 1700000000,
                              "folder": "imi_reels/userAlice",
                              "publicId": "$preparedReelId",
                              "signature": "sig_abc"
                            }
                          }
                        }
                        """.trimIndent()
                    )
                }
                "/api/v1/reels/submit" -> {
                    submittedVideoUrl = bodyJson.get("videoUrl").asString
                    assertEquals(preparedReelId, bodyJson.get("reelId").asString)
                    assertEquals("reels/userAlice/$preparedReelId/video.mp4", bodyJson.get("storagePath").asString)
                    jsonResponse(
                        request,
                        200,
                        """{"ok":true,"data":{"reelId":"$preparedReelId","status":"pending"}}"""
                    )
                }
                else -> jsonResponse(request, 404, """{"ok":false,"error":"Not found"}""")
            }
        }

        val uploadHttp = mockClient { request ->
            assertEquals("https://api.cloudinary.com/v1_1/imi_demo/video/upload", request.url.toString())
            val buf = Buffer()
            request.body!!.writeTo(buf)
            uploadedBinarySize = buf.size
            val multipartText = buf.readUtf8()
            assertTrue(multipartText.contains("name=\"api_key\""))
            assertTrue(multipartText.contains("key_123"))
            assertTrue(multipartText.contains("name=\"public_id\""))
            assertTrue(multipartText.contains(preparedReelId))
            assertTrue(multipartText.contains("name=\"file\""))
            jsonResponse(
                request,
                200,
                """{"secure_url":"https://res.cloudinary.com/imi_demo/video/upload/v1700000000/imi_reels/userAlice/$preparedReelId.mp4"}"""
            )
        }

        val repo = SocialAcademyRepository(
            auth = FirebaseAuth.getInstance(app!!),
            firestore = FirebaseFirestore.getInstance(app!!),
            apiClient = ImiApiClient(baseUrl = "https://imi.example.test", httpClient = apiHttp),
            appContext = context,
            uploadHttpClient = uploadHttp
        )

        val progressUpdates = mutableListOf<Float>()
        val resultReelId = repo.executeReelUploadPipeline(
            context = context,
            videoUri = Uri.fromFile(tempVideoFile),
            contentType = "video/mp4",
            caption = "درس الفيزياء التطبيقية",
            fetchToken = { "valid_firebase_token" },
            onProgress = { p -> progressUpdates += p }
        )

        assertEquals(preparedReelId, resultReelId)
        assertTrue(uploadedBinarySize > tempVideoFile.length())
        assertEquals(
            "https://res.cloudinary.com/imi_demo/video/upload/v1700000000/imi_reels/userAlice/$preparedReelId.mp4",
            submittedVideoUrl
        )
        assertTrue("Expected >= 4 real progress updates, got $progressUpdates", progressUpdates.size >= 4)
        assertEquals(1.0f, progressUpdates.last(), 0.001f)
        for (i in 1 until progressUpdates.size) {
            assertTrue(progressUpdates[i] >= progressUpdates[i - 1])
        }
    }

    @Test
    fun cancellingUploadCoroutineCancelsInFlightCloudinaryCallCleanly() = runBlocking {
        val uploadStarted = CountDownLatch(1)
        val uploadCancelledOrReleased = CountDownLatch(1)

        val apiHttp = mockClient { request ->
            val buf = Buffer()
            request.body?.writeTo(buf)
            val reelId = JsonParser.parseString(buf.readUtf8()).asJsonObject.get("reelId").asString
            jsonResponse(
                request,
                200,
                """
                {
                  "ok": true,
                  "data": {
                    "reelId": "$reelId",
                    "storagePath": "reels/u1/$reelId/video.mp4",
                    "uploadUrl": "https://api.cloudinary.com/v1_1/imi_demo/video/upload",
                    "uploadParams": {
                      "apiKey": "k",
                      "timestamp": 1700000000,
                      "folder": "imi_reels/u1",
                      "publicId": "$reelId",
                      "signature": "sig"
                    }
                  }
                }
                """.trimIndent()
            )
        }

        val slowUploadHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                uploadStarted.countDown()
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline) {
                    if (chain.call().isCanceled()) {
                        uploadCancelledOrReleased.countDown()
                        throw java.io.IOException("Cancelled")
                    }
                    try {
                        Thread.sleep(15)
                    } catch (_: InterruptedException) {
                        uploadCancelledOrReleased.countDown()
                        throw java.io.IOException("Cancelled")
                    }
                }
                if (chain.call().isCanceled()) {
                    uploadCancelledOrReleased.countDown()
                    throw java.io.IOException("Cancelled")
                }
                jsonResponse(chain.request(), 200, """{"secure_url":"https://res.cloudinary.com/imi_demo/video/upload/x.mp4"}""")
            }
            .build()

        val repo = SocialAcademyRepository(
            auth = FirebaseAuth.getInstance(app!!),
            firestore = FirebaseFirestore.getInstance(app!!),
            apiClient = ImiApiClient(baseUrl = "https://imi.example.test", httpClient = apiHttp),
            appContext = context,
            uploadHttpClient = slowUploadHttp
        )

        val job = async(Dispatchers.Default) {
            repo.executeReelUploadPipeline(
                context = context,
                videoUri = Uri.fromFile(tempVideoFile),
                contentType = "video/mp4",
                caption = "إلغاء الرفع",
                fetchToken = { "tok" }
            )
        }

        assertTrue("Upload request never started", uploadStarted.await(5, TimeUnit.SECONDS))
        delay(50)
        job.cancel()
        try {
            job.await()
            fail("Expected CancellationException when cancelling upload")
        } catch (_: CancellationException) {
            // Expected coroutine cancellation
        }
        assertTrue("OkHttp call should be interrupted/cancelled", uploadCancelledOrReleased.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun reelsUploadDialogSupportsCancelWhileUploadingAndRetryAfterError() {
        val sampleMeta = PickedMediaMetadata(
            uriString = Uri.fromFile(tempVideoFile).toString(),
            displayName = "lesson.mp4",
            mimeType = "video/mp4",
            sizeBytes = tempVideoFile.length(),
            durationMillis = 12_000L,
            kind = MediaKind.VIDEO
        )
        var cancelClicks = 0
        var retryClicks = 0

        composeRule.setContent {
            val strings = ImiTranslations.get(AppLanguage.ARABIC)
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    ReelsUploadDialog(
                        creatorHandle = "@walid_prof",
                        captionDraft = "تجربة",
                        onCaptionChange = {},
                        uploading = true,
                        mediaState = MediaUploadUiState.Uploading(sampleMeta, 0.45f),
                        onEditCreatorPage = {},
                        onPickVideo = {},
                        onClearVideo = {},
                        onUploadSubmit = { retryClicks += 1 },
                        onCancelUpload = { cancelClicks += 1 },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_upload_progress_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("media_upload_cancel_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, cancelClicks)
        assertEquals(0, retryClicks)
    }

    @Test
    fun reelsUploadDialogShowsRetryButtonOnUploadError() {
        val sampleMeta = PickedMediaMetadata(
            uriString = Uri.fromFile(tempVideoFile).toString(),
            displayName = "lesson.mp4",
            mimeType = "video/mp4",
            sizeBytes = tempVideoFile.length(),
            durationMillis = 12_000L,
            kind = MediaKind.VIDEO
        )
        var retryClicks = 0

        composeRule.setContent {
            val strings = ImiTranslations.get(AppLanguage.ARABIC)
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    ReelsUploadDialog(
                        creatorHandle = "@walid_prof",
                        captionDraft = "إعادة",
                        onCaptionChange = {},
                        uploading = false,
                        mediaState = MediaUploadUiState.Error(
                            metadata = sampleMeta,
                            error = MediaValidationError.UNREADABLE_URI,
                            message = "تعذر رفع الفيديو"
                        ),
                        onEditCreatorPage = {},
                        onPickVideo = {},
                        onClearVideo = {},
                        onUploadSubmit = { retryClicks += 1 },
                        onCancelUpload = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_upload_error_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("media_upload_retry_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, retryClicks)
    }

    @Test
    fun prefersCloudinaryVideoUrlOverInternalStoragePath() {
        val resolved = SocialMediaAndContactsDelegate.pickPreferredReelMediaPath(
            videoUrl = "https://res.cloudinary.com/imi_demo/video/upload/v1/imi_reels/u1/r1.mp4",
            storagePath = "reels/u1/r1/video.mp4",
            mediaPath = null
        )
        assertEquals("https://res.cloudinary.com/imi_demo/video/upload/v1/imi_reels/u1/r1.mp4", resolved)

        val fallback = SocialMediaAndContactsDelegate.pickPreferredReelMediaPath(
            videoUrl = null,
            storagePath = null,
            mediaPath = "https://cdn.example.com/reel.mp4"
        )
        assertEquals("https://cdn.example.com/reel.mp4", fallback)
    }

    @Test
    fun creatorPageHidesPublishButtonAndShowsSparkNoticeWhenStorageUnavailable() {
        composeRule.setContent {
            val strings = ImiTranslations.get(AppLanguage.ARABIC)
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    MyCreatorPageDialog(
                        handle = "@walid_reels",
                        bio = "قناة تعليمية",
                        myReelsCount = 0,
                        totalViews = 0,
                        totalLikes = 0,
                        onDismiss = {},
                        onEditPage = {},
                        onPublishReel = null
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reels_my_page_publish_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reels_my_page_spark_note").assertIsDisplayed()
    }

    @Test
    fun reelsUploadDialogPrioritizesPhoneUploadAndTogglesOptionalUrl() {
        composeRule.setContent {
            val strings = ImiTranslations.get(AppLanguage.ARABIC)
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    ReelsUploadDialog(
                        creatorHandle = "@walid_prof",
                        captionDraft = "",
                        onCaptionChange = {},
                        uploading = false,
                        onEditCreatorPage = {},
                        onPickVideo = {},
                        onClearVideo = {},
                        onPublishUrlSubmit = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reels_upload_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reels_video_url_input").assertDoesNotExist()

        composeRule.onNodeWithTag("reels_toggle_url_mode_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reels_video_url_input").performScrollTo().assertIsDisplayed()
    }

    private fun mockClient(handler: (okhttp3.Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }
}
