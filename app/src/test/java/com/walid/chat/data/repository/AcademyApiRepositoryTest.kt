package com.walid.chat.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.walid.chat.data.model.LiveSessionStatus
import com.walid.chat.data.model.ReactionType
import com.walid.chat.data.model.TeacherVideoState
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AcademyApiRepositoryTest {

    private var app: FirebaseApp? = null
    private lateinit var auth: FirebaseAuth
    private lateinit var firestore: FirebaseFirestore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "academy-api-repo-test"
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull { it.name == name }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-academy-api")
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("AIzaSyDummyKeyForAcademyApiTest")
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
    fun academyMutationsCallServerApiRoutesAndRejectInvalidTransitions() = runBlocking {
        val requestedPaths = mutableListOf<String>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                requestedPaths += path
                val body = when (path) {
                    "/api/v1/academy/live-sessions" -> """{"ok":true,"data":{"id":"live_01","title":"حصة الجبر","teacherUid":"teacher_1","teacherName":"أ. طارق","status":"scheduled","subject":"الرياضيات","levelId":"high","subjectId":"math","streamUrl":"https://cdn.imi.academy/live.m3u8","startsAtMillis":1700000000000}}"""
                    "/api/v1/academy/live-sessions/status" -> """{"ok":true,"data":{"id":"live_01","title":"حصة الجبر","teacherUid":"teacher_1","teacherName":"أ. طارق","status":"live","subject":"الرياضيات","levelId":"high","subjectId":"math","streamUrl":"https://cdn.imi.academy/live.m3u8","startsAtMillis":1700000000000}}"""
                    "/api/v1/academy/videos" -> """{"ok":true,"data":{"id":"vid_01","teacherUid":"teacher_1","title":"درس الدوال","description":"شرح","sourceUrl":"https://cdn.imi.academy/vid.mp4","origin":"upload","state":"saved","levelId":"high","subjectId":"math","createdAtMillis":1700000001000}}"""
                    "/api/v1/academy/videos/decision" -> """{"ok":true,"data":{"id":"vid_02","teacherUid":"teacher_1","title":"بث محفوظ","description":"","sourceUrl":"https://cdn.imi.academy/post.mp4","origin":"live","state":"removed","liveSessionId":"live_01","levelId":"high","subjectId":"math","createdAtMillis":1700000002000}}"""
                    "/api/v1/academy/reactions" -> """{"ok":true,"data":{"targetId":"vid_01","counts":{"useful":3,"like":1},"userReaction":"useful"}}"""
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

        val social = SocialAcademyRepository(
            auth = auth,
            firestore = firestore,
            apiClient = ImiApiClient("https://imi.example.test", mockClient),
            currentUidProvider = { "teacher_1" },
            idTokenProvider = { "fake_token_123" }
        )
        val liveRepo = ApiBackedLiveSessionsRepository(social)
        val videosRepo = ApiBackedTeacherVideosRepository(social)
        val reactionsRepo = ApiBackedReactionsRepository(social)

        val created = liveRepo.createLiveSession(
            title = "حصة الجبر",
            levelId = "high",
            subjectId = "math",
            subjectName = "الرياضيات",
            streamUrl = "https://cdn.imi.academy/live.m3u8",
            startsAtMillis = 1700000000000L
        )
        assertTrue(created.isSuccess)
        assertEquals("live_01", created.getOrNull()?.id)

        val transitioned = liveRepo.updateLiveSessionStatus(
            sessionId = "live_01",
            currentStatus = LiveSessionStatus.SCHEDULED,
            nextStatus = LiveSessionStatus.LIVE
        )
        assertTrue(transitioned.isSuccess)
        assertEquals(LiveSessionStatus.LIVE.wireValue, transitioned.getOrNull()?.status)

        val invalidTransition = liveRepo.updateLiveSessionStatus(
            sessionId = "live_01",
            currentStatus = LiveSessionStatus.ENDED,
            nextStatus = LiveSessionStatus.LIVE
        )
        assertTrue(invalidTransition.isFailure)

        val published = videosRepo.publishRecordedVideo(
            title = "درس الدوال",
            description = "شرح",
            sourceUrl = "https://cdn.imi.academy/vid.mp4",
            levelId = "high",
            subjectId = "math"
        )
        assertTrue(published.isSuccess)
        assertEquals(TeacherVideoState.SAVED.wireValue, published.getOrNull()?.state)

        val decided = videosRepo.decidePostLiveVideo("vid_02", saveToPage = false)
        assertTrue(decided.isSuccess)
        assertEquals(TeacherVideoState.REMOVED.wireValue, decided.getOrNull()?.state)

        val reacted = reactionsRepo.toggleReaction(
            targetId = "vid_01",
            targetType = "video",
            currentUserReaction = null,
            selectedReaction = ReactionType.USEFUL
        )
        assertTrue(reacted.isSuccess)
        assertEquals(ReactionType.USEFUL, reacted.getOrNull()?.userReaction)
        assertEquals(3, reacted.getOrNull()?.counts?.get(ReactionType.USEFUL))

        assertEquals(
            listOf(
                "/api/v1/academy/live-sessions",
                "/api/v1/academy/live-sessions/status",
                "/api/v1/academy/videos",
                "/api/v1/academy/videos/decision",
                "/api/v1/academy/reactions"
            ),
            requestedPaths
        )
    }
}
