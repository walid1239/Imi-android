package com.walid.chat.data.repository

import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerRecordWriteTest {
    @Test fun phoneAndTeacherRecoverFromUnreachableApi() = runBlocking {
        val paths = listOf("/api/v1/academy/teacher-page", "/api/v1/users/profile")
        val client = ImiApiClient("https://imi.example.test", OkHttpClient.Builder()
            .addInterceptor { throw UnknownHostException("test-only failure") }
            .build())
        for (path in paths) {
            var attempts = 0
            val result = saveOwnerRecord("owner", { "owner" }, true, {
                client.postWithTokenRefresh(path, "{}") { "demo-token" }
                "api"
            }, { attempts++; "committed" })
            assertEquals("committed", result)
            assertEquals(1, attempts)
        }
    }

    @Test fun acceptedRequestAndUnconfiguredApiUseOnlyOnePath() = runBlocking {
        assertEquals("api", saveOwnerRecord("a", { "a" }, true, { "api" }, { error("unexpected write") }))
        assertEquals("db", saveOwnerRecord("a", { "a" }, false, { error("no API") }, { "db" }))
    }

    @Test fun onlyServiceAvailabilityErrorsAllowDirectSave() = runBlocking {
        for (status in listOf(404, 408, 500, 501, 502, 503, 504)) {
            val result = saveOwnerRecord("a", { "a" }, true,
                { ImiApiHttp.parseResponse(status, "") }, { "committed" })
            assertEquals("committed", result)
        }
        for (status in listOf(400, 401, 403, 409, 412, 413, 422, 429)) {
            val refusal = ImiApiException("server refused", status, isServerUnavailable = true)
            val error = runCatching {
                saveOwnerRecord<String>("a", { "a" }, true, { throw refusal }, { error("bypassed refusal") })
            }.exceptionOrNull()
            assertSame(refusal, error)
        }
    }

    @Test fun noSilentSuccessAfterCancellationMalformedReplyOrFailedCommit() = runBlocking {
        for (failure in listOf(CancellationException(), IllegalStateException("bad reply"),
            ImiApiException("unauthorized", isUnauthorized = true, isServerUnavailable = true))) {
            val error = runCatching {
                saveOwnerRecord<String>("a", { "a" }, true, { throw failure }, { error("unexpected write") })
            }.exceptionOrNull()
            assertSame(failure, error)
        }
        val denied = IllegalStateException("denied")
        val failure = runCatching {
            saveOwnerRecord<String>("a", { "a" }, true, { throw ImiApiException("down", 503) }, { throw denied })
        }.exceptionOrNull()
        // Coroutine stack-trace recovery may clone an exception with the original as cause.
        assertTrue(failure is IllegalStateException)
        assertEquals(denied.message, failure?.message)
        assertTrue(generateSequence(failure) { it.cause }.any { it === denied })
    }

    @Test fun accountChangesBlockFallbackAndLocalConfirmation() = runBlocking {
        for (stage in listOf("before", "between", "after")) {
            var user = if (stage == "before") "b" else "a"
            var writes = 0
            val failure = runCatching {
                saveOwnerRecord("a", { user }, true, {
                    if (stage == "between") user = "b"
                    throw ImiApiException("down", 503)
                }, { writes++; user = "b"; "ok" })
            }.exceptionOrNull()
            assertTrue(failure is ImiApiException && failure.isUnauthorized)
            assertEquals(if (stage == "after") 1 else 0, writes)
        }
    }
}
