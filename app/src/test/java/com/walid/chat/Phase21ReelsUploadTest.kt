package com.walid.chat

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
import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.ReelsUploadDialog
import com.walid.chat.ui.theme.IMITheme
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase21ReelsUploadTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private var app: FirebaseApp? = null
    private lateinit var tempVideoFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val appName = "imi-phase21-reels-test"
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull { it.name == appName }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-imi-phase21")
                    .setApplicationId("1:1234567890:android:phase21test")
                    .setApiKey("AIzaSyDummyKeyForRobolectricTestOnly")
                    .build(),
                appName
            )
        app = firebaseApp
        tempVideoFile = File(context.cacheDir, "phase21_sample_reel.mp4").apply {
            writeBytes(ByteArray(16 * 1024) { idx -> (idx % 97).toByte() })
        }
    }

    @After
    fun tearDown() {
        runCatching { tempVideoFile.delete() }
        runCatching { app?.delete() }
        app = null
    }

    @Test
    fun classifyHttpStatusAndRetryPolicyCoverAllPhase21ErrorClasses() {
        assertEquals(ReelUploadDiagnostics.CODE_UNAUTHENTICATED, ReelUploadDiagnostics.classifyHttpStatus(401))
        assertEquals(ReelUploadDiagnostics.CODE_PERMISSION_DENIED, ReelUploadDiagnostics.classifyHttpStatus(403))
        assertEquals(ReelUploadDiagnostics.CODE_QUOTA_EXCEEDED, ReelUploadDiagnostics.classifyHttpStatus(402))
        assertEquals(ReelUploadDiagnostics.CODE_QUOTA_EXCEEDED, ReelUploadDiagnostics.classifyHttpStatus(420))
        assertEquals(ReelUploadDiagnostics.CODE_QUOTA_EXCEEDED, ReelUploadDiagnostics.classifyHttpStatus(429))
        assertEquals(ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE, ReelUploadDiagnostics.classifyHttpStatus(413))
        assertEquals(ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE, ReelUploadDiagnostics.classifyHttpStatus(503))
        assertEquals(ReelUploadDiagnostics.CODE_INVALID_MEDIA, ReelUploadDiagnostics.classifyHttpStatus(400))
        assertEquals(ReelUploadDiagnostics.CODE_TIMEOUT, ReelUploadDiagnostics.classifyHttpStatus(408))
        assertEquals(ReelUploadDiagnostics.CODE_TIMEOUT, ReelUploadDiagnostics.classifyHttpStatus(504))
        assertEquals(
            ReelUploadDiagnostics.CODE_SIGNATURE_EXPIRED,
            ReelUploadDiagnostics.classifyHttpStatus(400, "انتهت صلاحية توقيع الرفع")
        )
        assertEquals(
            ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE,
            ReelUploadDiagnostics.classifyHttpStatus(409, "رفع الفيديو السحابي غير مفعّل حالياً؛ يتطلب إعداد Cloudinary.")
        )

        listOf(408, 500, 502, 503, 504).forEach { status ->
            assertTrue("Expected retry for HTTP $status", ReelUploadDiagnostics.isRetryableHttpStatus(status))
        }
        listOf(400, 401, 402, 403, 404, 409, 413, 420, 429).forEach { status ->
            assertFalse("Expected NO retry for HTTP $status", ReelUploadDiagnostics.isRetryableHttpStatus(status))
        }
    }

    @Test
    fun backoffDelayAndDraftValidationEnforceStrictBounds() {
        assertEquals(800L, ReelUploadDiagnostics.computeBackoffDelayMs(attempt = 1, jitterRatio = 0.0))
        assertEquals(1600L, ReelUploadDiagnostics.computeBackoffDelayMs(attempt = 2, jitterRatio = 0.0))
        assertEquals(3200L, ReelUploadDiagnostics.computeBackoffDelayMs(attempt = 3, jitterRatio = 0.0))
        assertEquals(1000L, ReelUploadDiagnostics.computeBackoffDelayMs(attempt = 1, jitterRatio = 1.0))
        assertEquals(10_000L, ReelUploadDiagnostics.computeBackoffDelayMs(attempt = 6, jitterRatio = 1.0))

        val validDraft = mapOf<String, Any>(
            "ownerUid" to "userAlice",
            "caption" to "درس تجريبي",
            "videoUrl" to "imi://firestore/reels/reel1",
            "contentType" to "video/mp4",
            "status" to "uploading",
            "storageMode" to "firestore_chunks",
            "chunkCount" to 2,
            "byteSize" to 1024,
            "likesCount" to 0,
            "commentsCount" to 0,
            "viewsCount" to 0
        )
        assertTrue(ReelUploadDiagnostics.validateDraftMetadataKeys(validDraft))
        assertFalse(ReelUploadDiagnostics.validateDraftMetadataKeys(validDraft + ("unexpectedKey" to true)))
        assertFalse(ReelUploadDiagnostics.validateDraftMetadataKeys(validDraft + ("byteSize" to 13_000_000)))
        assertFalse(ReelUploadDiagnostics.validateDraftMetadataKeys(validDraft + ("chunkCount" to 31)))
        assertFalse(ReelUploadDiagnostics.validateDraftMetadataKeys(validDraft + ("videoUrl" to "https://example.com/a.mp4")))
    }

    @Test
    fun localizedMessagesIncludeDiagnosticCodeAndLeakNoSecretsAcrossAllLanguages() {
        val codes = listOf(
            ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE,
            ReelUploadDiagnostics.CODE_SIGNATURE_EXPIRED,
            ReelUploadDiagnostics.CODE_QUOTA_EXCEEDED,
            ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE,
            ReelUploadDiagnostics.CODE_VERIFICATION_FAILED,
            ReelUploadDiagnostics.CODE_DRAFT_FAILED,
            ReelUploadDiagnostics.CODE_NETWORK,
            ReelUploadDiagnostics.CODE_TIMEOUT,
            ReelUploadDiagnostics.CODE_UNAUTHENTICATED,
            ReelUploadDiagnostics.CODE_PERMISSION_DENIED
        )
        for (lang in AppLanguage.entries) {
            for (code in codes) {
                val msg = ReelUploadDiagnostics.localizedMessage(code, lang)
                assertTrue("Empty message for $code / $lang", msg.isNotBlank())
                assertTrue("Missing code tag ($code) in $msg", msg.contains("($code)"))
                assertFalse("Potential secret leak in $msg", msg.contains("API_SECRET", ignoreCase = true))
            }
        }
    }

    @Test
    fun fetchBackendHealthParsesPhase21ReelsUploadMetadata() = runBlocking {
        val http = mockClient { request ->
            assertEquals("/api/health", request.url.encodedPath)
            jsonResponse(
                request,
                200,
                """
                {
                  "status": "ok",
                  "apiVersion": "2026.12-phase1",
                  "minAndroidVersionCode": 1,
                  "contactsMatchConfigured": true,
                  "reelsUploadAvailable": false,
                  "reelsUploadMode": "unavailable",
                  "cloudinaryConfigured": false,
                  "emailVerificationEnforced": true
                }
                """.trimIndent()
            )
        }
        val client = ImiApiClient(baseUrl = "https://imi.example.test", httpClient = http)
        val health = client.fetchBackendHealth()
        assertNotNull(health)
        assertTrue(health!!.ok)
        assertFalse(health.reelsUploadAvailable)
        assertEquals("unavailable", health.reelsUploadMode)
        assertFalse(health.cloudinaryConfigured)
        assertFalse(client.fetchReelsUploadAvailable())
    }

    @Test
    fun pipelineRejectsExpiredSignatureBeforeCallingCloudinary() = runBlocking {
        val uploadCalls = AtomicInteger(0)
        val apiHttp = mockClient { request ->
            val buf = Buffer()
            request.body?.writeTo(buf)
            val reelId = JsonParser.parseString(buf.readUtf8()).asJsonObject.get("reelId").asString
            val expiredAt = (System.currentTimeMillis() / 1000L) - 120L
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
                    "signatureExpiresAt": $expiredAt,
                    "uploadParams": {
                      "apiKey": "k",
                      "timestamp": ${expiredAt - 3600L},
                      "signatureExpiresAt": $expiredAt,
                      "folder": "imi_reels/u1",
                      "publicId": "$reelId",
                      "signature": "sig"
                    }
                  }
                }
                """.trimIndent()
            )
        }
        val uploadHttp = mockClient { request ->
            uploadCalls.incrementAndGet()
            jsonResponse(request, 200, """{"secure_url":"https://res.cloudinary.com/imi_demo/video/upload/x.mp4"}""")
        }
        val repo = newRepo(apiHttp, uploadHttp)
        try {
            repo.executeReelUploadPipeline(
                context = context,
                videoUri = Uri.fromFile(tempVideoFile),
                contentType = "video/mp4",
                caption = "توقيع منتهي",
                fetchToken = { "valid_tok" }
            )
            fail("Expected CODE_SIGNATURE_EXPIRED")
        } catch (err: ReelUploadDiagnosticException) {
            assertEquals(ReelUploadDiagnostics.CODE_SIGNATURE_EXPIRED, err.diagnosticCode)
            assertEquals("prepare", err.stage)
        }
        assertEquals(0, uploadCalls.get())
    }

    @Test
    fun pipelineRetriesTransient503UploadAndNeverRetries401Or413() = runBlocking {
        val uploadAttempts = AtomicInteger(0)
        val futureExpiry = (System.currentTimeMillis() / 1000L) + 3600L
        val apiHttp = mockClient { request ->
            val buf = Buffer()
            request.body?.writeTo(buf)
            val body = JsonParser.parseString(buf.readUtf8()).asJsonObject
            when (request.url.encodedPath) {
                "/api/v1/reels/prepare" -> {
                    val reelId = body.get("reelId").asString
                    jsonResponse(request, 200, preparedJson(reelId, futureExpiry))
                }
                "/api/v1/reels/submit" -> {
                    val reelId = body.get("reelId").asString
                    jsonResponse(request, 200, """{"ok":true,"data":{"reelId":"$reelId","status":"pending"}}""")
                }
                else -> jsonResponse(request, 200, """{"ok":true}""")
            }
        }
        val retryUploadHttp = mockClient { request ->
            val n = uploadAttempts.incrementAndGet()
            if (n == 1) {
                jsonResponse(request, 503, """{"error":{"message":"Service temporarily unavailable"}}""")
            } else {
                val buf = Buffer()
                request.body?.writeTo(buf)
                jsonResponse(request, 200, """{"secure_url":"https://res.cloudinary.com/imi_demo/video/upload/v1/imi_reels/u1/r.mp4"}""")
            }
        }
        val repo = newRepo(apiHttp, retryUploadHttp)
        val uploadedId = repo.executeReelUploadPipeline(
            context = context,
            videoUri = Uri.fromFile(tempVideoFile),
            contentType = "video/mp4",
            caption = "إعادة مؤقتة",
            fetchToken = { "valid_tok" }
        )
        assertTrue(uploadedId.isNotBlank())
        assertEquals(2, uploadAttempts.get())

        // Non-retryable 413 must abort immediately without retry
        val tooLargeAttempts = AtomicInteger(0)
        val tooLargeHttp = mockClient { request ->
            tooLargeAttempts.incrementAndGet()
            jsonResponse(request, 413, """{"error":{"message":"File size too large"}}""")
        }
        val tooLargeRepo = newRepo(apiHttp, tooLargeHttp)
        try {
            tooLargeRepo.executeReelUploadPipeline(
                context = context,
                videoUri = Uri.fromFile(tempVideoFile),
                contentType = "video/mp4",
                caption = "ملف كبير",
                fetchToken = { "valid_tok" }
            )
            fail("Expected CODE_UPLOAD_TOO_LARGE")
        } catch (err: ReelUploadDiagnosticException) {
            assertEquals(ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE, err.diagnosticCode)
        }
        assertEquals(1, tooLargeAttempts.get())
    }

    @Test
    fun submitFailure503PreservesDraftForRetryWhile400TriggersCleanup() = runBlocking {
        val futureExpiry = (System.currentTimeMillis() / 1000L) + 3600L
        val deleteCalls503 = AtomicInteger(0)
        val api503 = mockClient { request ->
            val buf = Buffer()
            request.body?.writeTo(buf)
            val body = JsonParser.parseString(buf.readUtf8()).asJsonObject
            when (request.url.encodedPath) {
                "/api/v1/reels/prepare" -> jsonResponse(request, 200, preparedJson(body.get("reelId").asString, futureExpiry))
                "/api/v1/reels/submit" -> jsonResponse(request, 503, """{"ok":false,"error":"temporary verify failure"}""")
                "/api/v1/reels/delete" -> {
                    deleteCalls503.incrementAndGet()
                    jsonResponse(request, 200, """{"ok":true}""")
                }
                else -> jsonResponse(request, 200, """{"ok":true}""")
            }
        }
        val okUpload = mockClient { request ->
            jsonResponse(request, 200, """{"secure_url":"https://res.cloudinary.com/imi_demo/video/upload/v1/imi_reels/u1/r.mp4"}""")
        }
        try {
            newRepo(api503, okUpload).executeReelUploadPipeline(
                context = context,
                videoUri = Uri.fromFile(tempVideoFile),
                contentType = "video/mp4",
                caption = "تحقق مؤقت",
                fetchToken = { "tok" }
            )
            fail("Expected 503 failure")
        } catch (err: ReelUploadDiagnosticException) {
            assertEquals("submit", err.stage)
        }
        assertEquals("Draft must be preserved on 503 for idempotent retry", 0, deleteCalls503.get())

        val deleteCalls400 = AtomicInteger(0)
        val api400 = mockClient { request ->
            val buf = Buffer()
            request.body?.writeTo(buf)
            val body = JsonParser.parseString(buf.readUtf8()).asJsonObject
            when (request.url.encodedPath) {
                "/api/v1/reels/prepare" -> jsonResponse(request, 200, preparedJson(body.get("reelId").asString, futureExpiry))
                "/api/v1/reels/submit" -> jsonResponse(request, 400, """{"ok":false,"error":"invalid videoUrl"}""")
                "/api/v1/reels/delete" -> {
                    deleteCalls400.incrementAndGet()
                    jsonResponse(request, 200, """{"ok":true}""")
                }
                else -> jsonResponse(request, 200, """{"ok":true}""")
            }
        }
        try {
            newRepo(api400, okUpload).executeReelUploadPipeline(
                context = context,
                videoUri = Uri.fromFile(tempVideoFile),
                contentType = "video/mp4",
                caption = "رابط مرفوض",
                fetchToken = { "tok" }
            )
            fail("Expected 400 failure")
        } catch (err: ReelUploadDiagnosticException) {
            assertEquals(ReelUploadDiagnostics.CODE_INVALID_MEDIA, err.diagnosticCode)
            assertEquals("submit", err.stage)
        }
        assertEquals("Definitive 400 rejection must clean up draft", 1, deleteCalls400.get())
    }

    @Test
    fun reelsUploadDialogShowsDirectPickButtonWithoutUnavailableBannerOrUrlFallback() {
        var pickClicks = 0
        composeRule.setContent {
            val strings = ImiTranslations.get(AppLanguage.ARABIC)
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    ReelsUploadDialog(
                        creatorHandle = "@imi_prof",
                        captionDraft = "",
                        onCaptionChange = {},
                        uploading = false,
                        onEditCreatorPage = {},
                        onPickVideo = { pickClicks += 1 },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reels_upload_unavailable_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("reels_recheck_upload_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reels_toggle_url_mode_button").assertDoesNotExist()
        composeRule.onNodeWithTag("reels_video_url_input").assertDoesNotExist()
        composeRule.onNodeWithTag("reels_upload_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reels_upload_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, pickClicks)
    }

    private fun newRepo(apiHttp: OkHttpClient, uploadHttp: OkHttpClient): SocialAcademyRepository =
        SocialAcademyRepository(
            auth = FirebaseAuth.getInstance(app!!),
            firestore = FirebaseFirestore.getInstance(app!!),
            apiClient = ImiApiClient(baseUrl = "https://imi.example.test", httpClient = apiHttp),
            appContext = context,
            uploadHttpClient = uploadHttp
        )

    private fun preparedJson(reelId: String, expiresAt: Long): String = """
        {
          "ok": true,
          "data": {
            "reelId": "$reelId",
            "storagePath": "reels/u1/$reelId/video.mp4",
            "uploadUrl": "https://api.cloudinary.com/v1_1/imi_demo/video/upload",
            "signatureExpiresAt": $expiresAt,
            "uploadParams": {
              "apiKey": "k",
              "timestamp": ${expiresAt - 3600L},
              "signatureExpiresAt": $expiresAt,
              "folder": "imi_reels/u1",
              "publicId": "$reelId",
              "signature": "sig"
            }
          }
        }
    """.trimIndent()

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
