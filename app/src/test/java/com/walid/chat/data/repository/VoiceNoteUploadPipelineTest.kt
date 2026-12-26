package com.walid.chat.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VoiceNoteUploadPipelineTest {

    private var app: FirebaseApp? = null
    private lateinit var auth: FirebaseAuth
    private lateinit var firestore: FirebaseFirestore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "voice-note-pipeline-test"
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull { it.name == name }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-voice-pipeline")
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("AIzaSyDummyKeyForVoicePipelineTest")
                    .build(),
                name
            )
        app = firebaseApp
        auth = FirebaseAuth.getInstance(firebaseApp)
        firestore = FirebaseFirestore.getInstance(firebaseApp)
    }

    @After
    fun tearDown() {
        runCatching { app?.delete() }
        app = null
    }

    @Test
    fun sendVoiceNoteExecutesPrepareCloudinaryUploadAndSubmit() = runBlocking {
        val callLog = mutableListOf<String>()
        val apiClientHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                callLog += path
                val body = when (path) {
                    "/api/v1/conversations/voice/prepare" -> """{"ok":true,"data":{"conversationId":"direct_ab","voiceId":"voice_1234567890","uploadProvider":"cloudinary","uploadUrl":"https://api.cloudinary.com/v1_1/imi_demo/video/upload","uploadParams":{"apiKey":"k1","timestamp":1700000000,"folder":"imi_chat/direct_ab/u1","publicId":"voice_1234567890","signature":"sig123"}}}"""
                    "/api/v1/conversations/voice/submit" -> """{"ok":true,"data":{"messageId":"voice_1234567890","conversationId":"direct_ab","audioUrl":"https://res.cloudinary.com/imi_demo/video/upload/v1700000000/imi_chat/direct_ab/u1/voice_1234567890.m4a","createdAtMillis":1700000005000}}"""
                    else -> """{"ok":false,"error":"unexpected"}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val uploadHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                callLog += req.url.host + req.url.encodedPath
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"secure_url":"https://res.cloudinary.com/imi_demo/video/upload/v1700000000/imi_chat/direct_ab/u1/voice_1234567890.m4a"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val repo = FirebaseChatRepository(
            auth = auth,
            firestore = firestore,
            apiClient = ImiApiClient("https://imi.example.test", apiClientHttp),
            uploadHttpClient = uploadHttp,
            currentUidProvider = { "u1" },
            idTokenProvider = { "fake_token_123" }
        )

        val tempAudio = File.createTempFile("imi_voice_", ".m4a").apply {
            writeBytes(ByteArray(256) { 1 })
            deleteOnExit()
        }

        val res = repo.sendVoiceNote(
            chatId = "direct_ab",
            file = tempAudio,
            durationSeconds = 6,
            clientMessageId = "voice_1234567890"
        )
        assertTrue(res.isSuccess)
        assertEquals(
            listOf(
                "/api/v1/conversations/voice/prepare",
                "api.cloudinary.com/v1_1/imi_demo/video/upload",
                "/api/v1/conversations/voice/submit"
            ),
            callLog
        )
    }

    @Test
    fun sendVoiceNoteFailsWhenFileMissingOrServerUnconfigured() = runBlocking {
        val repo = FirebaseChatRepository(
            auth = auth,
            firestore = firestore,
            apiClient = ImiApiClient(""),
            currentUidProvider = { "u1" },
            idTokenProvider = { "fake_token_123" }
        )
        val missing = File("/tmp/non_existent_imi_voice_${System.nanoTime()}.m4a")
        assertTrue(repo.sendVoiceNote("direct_ab", missing, 3).isFailure)

        val tempAudio = File.createTempFile("imi_voice_empty_", ".m4a").apply {
            writeBytes(ByteArray(32) { 2 })
            deleteOnExit()
        }
        assertTrue(repo.sendVoiceNote("direct_ab", tempAudio, 3).isFailure)
    }
}
