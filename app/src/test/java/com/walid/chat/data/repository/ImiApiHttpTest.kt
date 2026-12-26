package com.walid.chat.data.repository

import okhttp3.Request
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class ImiApiHttpTest {
    @Test
    fun buildsHttpsBearerJsonRequest() {
        val request: Request = ImiApiHttp.buildRequest(
            "https://imi.example.test/",
            "/api/v1/status",
            "firebase-id-token",
            """{"text":"مرحبا"}"""
        )
        assertEquals("https://imi.example.test/api/v1/status", request.url.toString())
        assertEquals("Bearer firebase-id-token", request.header("Authorization"))
        assertEquals("application/json", request.header("Accept"))
        assertTrue(request.body!!.contentType().toString().startsWith("application/json"))
        val body = Buffer()
        request.body!!.writeTo(body)
        assertEquals("""{"text":"مرحبا"}""", body.readUtf8())
    }

    @Test
    fun rejectsMissingTokenAndNonHttpsBaseUrl() {
        try {
            ImiApiHttp.buildRequest("https://imi.example.test", "/api/v1/status", "", """{}""")
            fail("Expected missing token to be rejected")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("الجلسة السحابية"))
        }
        try {
            ImiApiHttp.buildRequest("https://imi.example.test", "/api/v1/../../admin", "token", """{}""")
            fail("Expected unknown API path to be rejected")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("الخدمة المطلوبة"))
        }
        try {
            ImiApiHttp.buildRequest("https://imi.example.test/base", "/api/v1/status", "token", """{}""")
            fail("Expected non-root API base URL to be rejected")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("عنوان خادم"))
        }
        try {
            ImiApiHttp.buildRequest("http://imi.example.test", "/api/v1/status", "token", """{}""")
            fail("Expected non-HTTPS URL to be rejected")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("HTTPS"))
        }
    }

    @Test
    fun extractsSuccessfulDataEnvelope() {
        val data = ImiApiHttp.parseResponse(
            200,
            """{"ok":true,"data":{"conversationId":"direct_123"}}"""
        )
        assertEquals("direct_123", data.get("conversationId").asString)
    }

    @Test
    fun mapsUnauthorizedAndRateLimitToArabicErrors() {
        assertError("انتهت جلسة الدخول", 401, """{"ok":false,"error":"Unauthorized"}""")
        assertError("أرسلت طلبات كثيرة", 429, """{"ok":false,"error":"Too many requests"}""")
    }

    @Test
    fun preservesArabicServerValidationErrors() {
        assertError("انتظر قليلاً", 429, """{"ok":false,"error":"انتظر قليلاً قبل نشر حالة أخرى."}""")
        assertError("رقم الهاتف مستخدم", 409, """{"ok":false,"error":{"code":"already-exists","message":"رقم الهاتف مستخدم مسبقاً في حساب آخر."}}""")
        assertError("غير مهيأة", 412, """{"ok":false,"error":{"code":"failed-precondition","message":"Cloudinary is not configured"}}""")
    }

    @Test
    fun allowsOnlyRealServerBackedPathsAndRejectsInventedRoutes() {
        val realExistingPaths = setOf(
            "/api/v1/status",
            "/api/v1/account/delete",
            "/api/v1/friends/requests",
            "/api/v1/friends/requests/accept",
            "/api/v1/friends/requests/reject",
            "/api/v1/friends/requests/cancel",
            "/api/v1/friends/remove",
            "/api/v1/users/block",
            "/api/v1/users/unblock",
            "/api/v1/users/profile",
            "/api/v1/contacts/match",
            "/api/v1/conversations/direct",
            "/api/v1/conversations/groups",
            "/api/v1/conversations/groups/members",
            "/api/v1/conversations/groups/members/remove",
            "/api/v1/conversations/notify",
            "/api/v1/conversations/voice/prepare",
            "/api/v1/conversations/voice/submit",
            "/api/v1/calls/create",
            "/api/v1/calls/respond",
            "/api/v1/calls/turn-credentials",
            "/api/v1/reels/prepare",
            "/api/v1/reels/submit",
            "/api/v1/reels/like",
            "/api/v1/reels/comment",
            "/api/v1/reels/view",
            "/api/v1/reels/report",
            "/api/v1/reels/delete",
            "/api/v1/reels/cancel",
            "/api/v1/reels/status",
            "/api/v1/reels/follow",
            "/api/v1/reels/review",
            "/api/v1/reels/cleanup",
            "/api/v1/teachers/applications",
            "/api/v1/teachers/profile",
            "/api/v1/admin/teachers/review",
            "/api/v1/admin/curriculum/publish",
            "/api/v1/academy/live-sessions",
            "/api/v1/academy/live-sessions/status",
            "/api/v1/academy/teacher-page",
            "/api/v1/academy/live-lifecycle",
            "/api/v1/academy/replays/prepare-upload",
            "/api/v1/academy/replays/confirm-upload",
            "/api/v1/academy/replays/delete",
            "/api/v1/academy/videos",
            "/api/v1/academy/videos/decision",
            "/api/v1/academy/reactions"
        )
        assertEquals(realExistingPaths, ImiApiHttp.allowedPaths)

        realExistingPaths.forEach { path ->
            val req = ImiApiHttp.buildRequest("https://imi.example.test", path, "tok", "{}")
            assertEquals("https://imi.example.test$path", req.url.toString())
        }

        val inventedOrStoragePaths = listOf(
            "/api/v1/calls/start",
            "/api/v1/calls/state",
            "/api/v1/academy/teachers/profile",
            "/api/v1/notifications/token",
            "/api/v1/notifications/push"
        )
        inventedOrStoragePaths.forEach { path ->
            try {
                ImiApiHttp.buildRequest("https://imi.example.test", path, "tok", "{}")
                fail("Expected non-existent/invented path $path to be rejected")
            } catch (error: IllegalArgumentException) {
                assertTrue(error.message!!.contains("الخدمة المطلوبة"))
            }
        }
    }

    private fun assertError(expected: String, status: Int, body: String) {
        try {
            ImiApiHttp.parseResponse(status, body)
            fail("Expected HTTP error")
        } catch (error: IOException) {
            assertTrue(error.message!!.contains(expected))
        }
    }
}
