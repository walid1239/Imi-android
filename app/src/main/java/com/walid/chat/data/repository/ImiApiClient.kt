package com.walid.chat.data.repository

import android.os.SystemClock
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.walid.chat.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class ImiApiException(
    message: String,
    val statusCode: Int? = null,
    val isUnauthorized: Boolean = false,
    val isServerUnavailable: Boolean = false,
    val retryAfterMs: Long? = null,
    cause: Throwable? = null
) : IOException(message, cause)

/** Bearer-authenticated client for the IMI server API. */
class ImiApiClient(
    baseUrl: String? = null,
    private val httpClient: OkHttpClient = OkHttpClient()
) {
    private val effectiveBaseUrl = (baseUrl ?: BuildConfig.IMI_API_BASE_URL.ifBlank { DEFAULT_API_BASE_URL })
        .trim()
        .trimEnd('/')

    internal val hasExplicitExternalMediaServer: Boolean = !baseUrl.isNullOrBlank()

    private val baseUrl = if (baseUrl == "") "" else effectiveBaseUrl

    fun isConfigured(): Boolean = baseUrl != "" && effectiveBaseUrl.isNotBlank()

    suspend fun post(path: String, idToken: String, payloadJson: String): JsonObject =
        withContext(Dispatchers.IO) {
            val request = ImiApiHttp.buildRequest(baseUrl, path, idToken, payloadJson)
            try {
                httpClient.newCall(request).execute().use { response ->
                    ImiApiHttp.parseResponse(response.code, response.body?.string().orEmpty())
                }
            } catch (error: ImiApiException) {
                throw error
            } catch (error: IOException) {
                throw ImiApiException(
                    message = "الخادم غير متاح حالياً؛ تحقق من اتصال الشبكة أو عنوان الخادم.",
                    isServerUnavailable = true,
                    cause = error
                )
            }
        }

    suspend fun postWithTokenRefresh(
        path: String,
        payloadJson: String,
        fetchToken: suspend (forceRefresh: Boolean) -> String?
    ): JsonObject {
        val initialToken = fetchToken(false)?.takeIf { it.isNotBlank() }
            ?: fetchToken(true)?.takeIf { it.isNotBlank() }
            ?: throw ImiApiException(
                message = "انتهت جلسة الدخول؛ أعد تسجيل الدخول ثم حاول مجدداً.",
                statusCode = 401,
                isUnauthorized = true
            )

        return try {
            post(path, initialToken, payloadJson)
        } catch (error: ImiApiException) {
            if (!error.isUnauthorized) throw error
            val refreshedToken = fetchToken(true)?.takeIf { it.isNotBlank() }
                ?: throw error
            post(path, refreshedToken, payloadJson)
        }
    }

    /**
     * Reads authoritative server epoch time from the HTTP `Date` response header
     * without trusting the device's wall clock. Redirects (e.g. HTTP 302 captive
     * portals) are rejected so callers fall back safely to Firestore snapshot time.
     */
    suspend fun fetchServerTimeMillis(): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val targetUrl = if (cleanBase.isNotBlank()) {
                val root = cleanBase.toHttpUrlOrNull()
                    ?: throw IllegalStateException("عنوان خادم IMI غير مضبوط.")
                require(root.isHttps) { "يجب أن يستخدم خادم IMI اتصال HTTPS." }
                root.newBuilder().addPathSegments("api/v1/status").build()
            } else {
                "https://firestore.googleapis.com/".toHttpUrlOrNull()!!
            }
            val request = Request.Builder()
                .url(targetUrl)
                .head()
                .build()
            val noRedirectClient = httpClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            val t0 = SystemClock.elapsedRealtime()
            noRedirectClient.newCall(request).execute().use { response ->
                val t1 = SystemClock.elapsedRealtime()
                if (response.isRedirect || response.code in 300..399) {
                    throw IllegalStateException("ترويسة Date مرفوضة بسبب إعادة توجيه HTTP ${response.code}.")
                }
                val dateHeader = response.headers.getDate("Date")
                    ?: throw IllegalStateException("لا توجد ترويسة Date من الخادم.")
                val halfRtt = ((t1 - t0).coerceAtLeast(0L)) / 2L
                dateHeader.time + halfRtt
            }
        }
    }

    /**
     * Checks server capabilities via `/api/health`. Fails closed (`false`) if offline,
     * unconfigured, or if media storage is not explicitly enabled on the backend.
     */
    suspend fun fetchReelsUploadAvailable(): Boolean = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isBlank()) return@withContext false
        val root = cleanBase.toHttpUrlOrNull() ?: return@withContext false
        if (!root.isHttps) return@withContext false
        val url = root.newBuilder().addPathSegments("api/health").build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (response.code !in 200..299) return@use false
                val body = response.body?.string().orEmpty()
                val json = JsonParser.parseString(body).asJsonObject
                json.get("reelsUploadAvailable")?.takeIf { !it.isJsonNull }?.asBoolean == true
            }
        }.getOrDefault(false)
    }

    data class BackendHealthInfo(
        val ok: Boolean,
        val apiVersion: String?,
        val minAndroidVersionCode: Int?,
        val contactsMatchConfigured: Boolean,
        val reelsUploadAvailable: Boolean,
        val emailVerificationEnforced: Boolean,
        val reelsUploadMode: String? = null,
        val cloudinaryConfigured: Boolean = false
    )

    suspend fun fetchBackendHealth(): BackendHealthInfo? = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isBlank()) return@withContext null
        val root = cleanBase.toHttpUrlOrNull() ?: return@withContext null
        if (!root.isHttps) return@withContext null
        val url = root.newBuilder().addPathSegments("api/health").build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (response.code !in 200..299) return@use null
                val json = JsonParser.parseString(response.body?.string().orEmpty()).asJsonObject
                BackendHealthInfo(
                    ok = json.get("status")?.takeIf { !it.isJsonNull }?.asString == "ok",
                    apiVersion = json.get("apiVersion")?.takeIf { !it.isJsonNull }?.asString,
                    minAndroidVersionCode = json.get("minAndroidVersionCode")?.takeIf { !it.isJsonNull }?.asInt,
                    contactsMatchConfigured = json.get("contactsMatchConfigured")?.takeIf { !it.isJsonNull }?.asBoolean == true,
                    reelsUploadAvailable = json.get("reelsUploadAvailable")?.takeIf { !it.isJsonNull }?.asBoolean == true,
                    emailVerificationEnforced = json.get("emailVerificationEnforced")?.takeIf { !it.isJsonNull }?.asBoolean == true,
                    reelsUploadMode = json.get("reelsUploadMode")?.takeIf { !it.isJsonNull }?.asString,
                    cloudinaryConfigured = json.get("cloudinaryConfigured")?.takeIf { !it.isJsonNull }?.asBoolean == true
                )
            }
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_API_BASE_URL = ""
        const val EXPECTED_API_VERSION = "2026.12-phase1"
        const val CALLS_BACKEND_SUPPORTED = true
        const val NOTIFICATIONS_DISPATCH_SUPPORTED = true
    }
}

internal object ImiApiHttp {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * Strict allowlist matching only real, non-Storage POST routes present in `web/src/app/api/v1/`.
     */
    internal val allowedPaths = setOf(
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

    fun buildRequest(baseUrl: String, path: String, idToken: String, payloadJson: String): Request {
        require(idToken.isNotBlank()) { "الجلسة السحابية غير صالحة؛ أعد تسجيل الدخول." }
        require(path in allowedPaths) {
            "الخدمة المطلوبة غير متاحة لهذا العميل."
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isBlank()) {
            throw IllegalStateException("الخادم غير متاح: عنوان خادم IMI غير مضبوط. أعد البناء مع IMI_API_BASE_URL.")
        }
        val root = cleanBase.toHttpUrlOrNull()
            ?: throw IllegalStateException("عنوان خادم IMI غير مضبوط. أعد البناء مع IMI_API_BASE_URL.")
        require(root.isHttps) { "يجب أن يستخدم خادم IMI اتصال HTTPS." }
        require(root.encodedPath == "/" && root.encodedQuery == null && root.encodedFragment == null
            && root.username.isEmpty() && root.password.isEmpty()) {
            "يجب أن يكون عنوان خادم IMI أساسياً دون مسار أو بيانات اعتماد إضافية."
        }
        val url = root.newBuilder().addPathSegments(path.removePrefix("/")).build()
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $idToken")
            .header("Accept", "application/json")
            .post(payloadJson.toRequestBody(jsonMediaType))
            .build()
    }

    fun parseResponse(statusCode: Int, responseBody: String): JsonObject {
        val json = try {
            JsonParser.parseString(responseBody).asJsonObject
        } catch (_: Exception) {
            val isServerDown = statusCode >= 500 || statusCode == 404
            throw ImiApiException(
                message = if (isServerDown) {
                    "الخادم غير متاح حالياً (HTTP $statusCode)."
                } else {
                    "تعذر فهم استجابة خادم IMI (HTTP $statusCode)."
                },
                statusCode = statusCode,
                isUnauthorized = statusCode == 401,
                isServerUnavailable = isServerDown
            )
        }
        if (statusCode !in 200..299 || !(json.get("ok")?.asBoolean == true)) {
            val errorEl = json.get("error")?.takeIf { !it.isJsonNull }
            val serverMessage = when {
                errorEl == null -> ""
                errorEl.isJsonPrimitive -> errorEl.asString.trim()
                errorEl.isJsonObject -> errorEl.asJsonObject
                    .get("message")
                    ?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                    ?.asString
                    ?.trim()
                    .orEmpty()
                else -> ""
            }
            val message = when {
                Regex("[\\u0600-\\u06FF]").containsMatchIn(serverMessage) -> serverMessage
                statusCode == 400 -> "البيانات المدخلة غير صالحة."
                statusCode == 401 -> "انتهت جلسة الدخول؛ أعد تسجيل الدخول ثم حاول مجدداً."
                statusCode == 403 -> "ليست لديك صلاحية لتنفيذ هذا الإجراء."
                statusCode == 404 -> "الخادم غير متاح أو الخدمة المطلوبة غير موجودة."
                statusCode == 409 -> "تعذر إتمام الطلب بسبب تعارض في البيانات."
                statusCode == 412 -> "الخدمة السحابية غير مهيأة بعد على الخادم."
                statusCode == 413 -> "حجم الطلب أكبر من الحد المسموح."
                statusCode == 429 -> "أرسلت طلبات كثيرة؛ انتظر قليلاً ثم حاول."
                statusCode >= 500 -> "الخادم غير متاح حالياً بسبب مشكلة مؤقتة؛ حاول لاحقاً."
                serverMessage.isNotBlank() -> serverMessage
                else -> "رفض خادم IMI الطلب (HTTP $statusCode)."
            }
            throw ImiApiException(
                message = message,
                statusCode = statusCode,
                isUnauthorized = statusCode == 401,
                isServerUnavailable = statusCode >= 500 || statusCode == 404
            )
        }
        return json.getAsJsonObject("data")
            ?: throw ImiApiException(
                message = "استجابة خادم IMI لا تحتوي على بيانات صالحة.",
                statusCode = statusCode
            )
    }
}
