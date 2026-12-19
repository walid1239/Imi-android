package com.walid.chat.data.repository

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ImiApiClientTest {

    @Test
    fun isConfiguredReflectsNonBlankBaseUrl() {
        assertFalse(ImiApiClient(baseUrl = "").isConfigured())
        assertFalse(ImiApiClient(baseUrl = "   ").isConfigured())
        assertTrue(ImiApiClient(baseUrl = "https://imi.example.test").isConfigured())
        assertEquals("https://imi-api-preview.vercel.app", ImiApiClient.DEFAULT_API_BASE_URL)
        val endpoint = java.net.URI(com.walid.chat.BuildConfig.IMI_API_BASE_URL)
        assertEquals("https", endpoint.scheme)
        assertFalse(endpoint.host.isNullOrBlank())
        assertTrue(endpoint.userInfo == null && endpoint.query == null && endpoint.fragment == null)
        assertTrue(ImiApiClient().isConfigured())
    }

    @Test
    fun postBuildsRequestWithBearerTokenAndParsesData() = runBlocking {
        var capturedUrl = ""
        var capturedAuth = ""
        var capturedAccept = ""
        var capturedBody = ""

        val client = ImiApiClient(
            baseUrl = "https://imi.example.test/",
            httpClient = mockClient { request ->
                capturedUrl = request.url.toString()
                capturedAuth = request.header("Authorization").orEmpty()
                capturedAccept = request.header("Accept").orEmpty()
                val buffer = Buffer()
                request.body?.writeTo(buffer)
                capturedBody = buffer.readUtf8()

                jsonResponse(request, 200, """{"ok":true,"data":{"conversationId":"conv_1"}}""")
            }
        )

        val result = client.post("/api/v1/conversations/direct", "tok_abc", """{"otherUid":"u2"}""")
        assertEquals("https://imi.example.test/api/v1/conversations/direct", capturedUrl)
        assertEquals("Bearer tok_abc", capturedAuth)
        assertEquals("application/json", capturedAccept)
        assertEquals("""{"otherUid":"u2"}""", capturedBody)
        assertEquals("conv_1", result.get("conversationId").asString)
    }

    @Test
    fun postSupportsCurriculumPublishPath() = runBlocking {
        val client = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { request ->
                assertEquals("https://imi.example.test/api/v1/admin/curriculum/publish", request.url.toString())
                jsonResponse(request, 200, """{"ok":true,"data":{"dryRun":true,"scopeId":"primary","count":12}}""")
            }
        )

        val result = client.post(
            "/api/v1/admin/curriculum/publish",
            "admin_token",
            """{"scopeId":"primary","dryRun":true}"""
        )
        assertEquals(12, result.get("count").asInt)
    }

    @Test
    fun postWithTokenRefreshRetriesOnceAfter401AndSucceeds() = runBlocking {
        val tokensUsed = mutableListOf<String>()
        var refreshCalls = 0

        val client = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { request ->
                val auth = request.header("Authorization").orEmpty()
                tokensUsed += auth
                if (auth == "Bearer expired_tok") {
                    jsonResponse(request, 401, """{"ok":false,"error":"Token expired"}""")
                } else {
                    jsonResponse(request, 200, """{"ok":true,"data":{"statusId":"st_9"}}""")
                }
            }
        )

        val result = client.postWithTokenRefresh(
            path = "/api/v1/status",
            payloadJson = """{"text":"تجربة"}"""
        ) { forceRefresh ->
            if (forceRefresh) {
                refreshCalls += 1
                "fresh_tok"
            } else {
                "expired_tok"
            }
        }

        assertEquals(1, refreshCalls)
        assertEquals(listOf("Bearer expired_tok", "Bearer fresh_tok"), tokensUsed)
        assertEquals("st_9", result.get("statusId").asString)
    }

    @Test
    fun postWithTokenRefreshThrowsArabicUnauthorizedWhenRetryStillFails401() = runBlocking {
        val client = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { request ->
                jsonResponse(request, 401, """{"ok":false,"error":"Invalid token"}""")
            }
        )

        try {
            client.postWithTokenRefresh("/api/v1/status", """{"text":"hi"}""") { forceRefresh ->
                if (forceRefresh) "still_bad" else "bad"
            }
            fail("Expected ImiApiException for persistent 401")
        } catch (error: ImiApiException) {
            assertEquals(401, error.statusCode)
            assertTrue(error.isUnauthorized)
            assertTrue(error.message!!.contains("انتهت جلسة الدخول"))
        }
    }

    @Test
    fun networkFailureMapsToArabicServerUnavailableError() = runBlocking {
        val unknownHostClient = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { throw UnknownHostException("imi.example.test") }
        )
        try {
            unknownHostClient.post("/api/v1/status", "tok", """{}""")
            fail("Expected ImiApiException on UnknownHostException")
        } catch (error: ImiApiException) {
            assertTrue(error.isServerUnavailable)
            assertTrue(error.message!!.contains("الخادم غير متاح"))
        }

        val timeoutClient = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { throw SocketTimeoutException("timeout") }
        )
        try {
            timeoutClient.post("/api/v1/status", "tok", """{}""")
            fail("Expected ImiApiException on SocketTimeoutException")
        } catch (error: ImiApiException) {
            assertTrue(error.isServerUnavailable)
            assertTrue(error.message!!.contains("الخادم غير متاح"))
        }
    }

    @Test
    fun serverErrorsMapToArabicMessages() = runBlocking {
        val codesAndExpected = listOf(
            403 to "صلاحية",
            404 to "الخادم غير متاح",
            413 to "الحد المسموح",
            429 to "طلبات كثيرة",
            503 to "الخادم غير متاح"
        )
        for ((code, expected) in codesAndExpected) {
            val client = ImiApiClient(
                baseUrl = "https://imi.example.test",
                httpClient = mockClient { request ->
                    jsonResponse(request, code, """{"ok":false,"error":"HTTP $code"}""")
                }
            )
            try {
                client.post("/api/v1/status", "tok", """{}""")
                fail("Expected error for HTTP $code")
            } catch (error: ImiApiException) {
                assertEquals(code, error.statusCode)
                assertTrue("Expected '$expected' in '${error.message}'", error.message!!.contains(expected))
            }
        }
    }

    @Test
    fun fetchReelsUploadAvailableFailsClosedAndReadsHealthFlag() = runBlocking {
        assertFalse(ImiApiClient(baseUrl = "").fetchReelsUploadAvailable())

        val unavailableClient = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { request ->
                assertEquals("GET", request.method)
                assertEquals("/api/health", request.url.encodedPath)
                jsonResponse(request, 200, """{"status":"ok","reelsUploadAvailable":false}""")
            }
        )
        assertFalse(unavailableClient.fetchReelsUploadAvailable())

        val offlineClient = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { throw IOException("offline") }
        )
        assertFalse(offlineClient.fetchReelsUploadAvailable())

        val availableClient = ImiApiClient(
            baseUrl = "https://imi.example.test",
            httpClient = mockClient { request ->
                jsonResponse(request, 200, """{"status":"ok","reelsUploadAvailable":true}""")
            }
        )
        assertTrue(availableClient.fetchReelsUploadAvailable())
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
