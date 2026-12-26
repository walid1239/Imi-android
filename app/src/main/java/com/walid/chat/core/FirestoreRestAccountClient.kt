package com.walid.chat.core

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseUser
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.walid.chat.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

internal sealed interface RestUserDocResult {
    data class Exists(
        val phonePromptCompleted: Boolean,
        val phoneHash: String,
        val legacyPhone: String,
        val displayName: String,
        val city: String
    ) : RestUserDocResult

    data object NotFound : RestUserDocResult
    data class Failed(val diagnosticCode: String) : RestUserDocResult
}

/**
 * Standard HTTPS/1.1 fallback using the official Firestore REST v1 API when the
 * Android Firestore gRPC stream gets stuck in UNAVAILABLE/offline mode (common on
 * some emulators, VPNs, and restrictive NAT networks).
 *
 * Uses the signed-in user's real Firebase ID token (and App Check token if available),
 * so every read/write is enforced by the exact same `firestore.rules` on the server.
 */
internal object FirestoreRestAccountClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    private fun resolveProjectAndDb(context: Context): Pair<String, String>? {
        val app = runCatching { FirebaseApp.getInstance() }.getOrNull() ?: return null
        val projectId = app.options.projectId?.trim().orEmpty()
        if (projectId.isBlank()) return null
        val dbId = runCatching {
            context.applicationContext.getString(R.string.firestore_database_id).trim()
        }.getOrDefault("(default)").ifBlank { "(default)" }
        return projectId to dbId
    }

    private suspend fun getAppCheckTokenOrNull(): String? = withTimeoutOrNull(2_000L) {
        runCatching {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await()?.token
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun encodeSegment(raw: String): String =
        URLEncoder.encode(raw, Charsets.UTF_8.name())

    internal fun formatDatabasePathSegment(dbId: String): String {
        val clean = dbId.trim().ifBlank { "(default)" }
        return if (clean == "(default)") "(default)" else encodeSegment(clean)
    }

    internal fun buildUserDocumentUrl(projectId: String, dbId: String, uid: String): String =
        "https://firestore.googleapis.com/v1/projects/${encodeSegment(projectId)}" +
            "/databases/${formatDatabasePathSegment(dbId)}/documents/users/${encodeSegment(uid)}"

    suspend fun fetchUserDocument(
        context: Context,
        user: FirebaseUser
    ): RestUserDocResult {
        val (projectId, dbId) = resolveProjectAndDb(context)
            ?: return RestUserDocResult.Failed("NO_PROJECT_ID")
        val idToken = withTimeoutOrNull(5_000L) {
            runCatching { user.getIdToken(false).await()?.token }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: return RestUserDocResult.Failed("NO_ID_TOKEN")
        val appCheckToken = getAppCheckTokenOrNull()
        val url = buildUserDocumentUrl(projectId, dbId, user.uid)

        return withContext(Dispatchers.IO) {
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Bearer $idToken")
                    .header("Accept", "application/json")
                if (!appCheckToken.isNullOrBlank()) {
                    reqBuilder.header("X-Firebase-AppCheck", appCheckToken)
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    parseUserDocumentResponse(resp.code, resp.body?.string().orEmpty())
                }
            } catch (e: Exception) {
                RestUserDocResult.Failed(
                    "REST_${e.javaClass.simpleName.uppercase(Locale.ROOT).take(20)}"
                )
            }
        }
    }

    suspend fun commitUserDocument(
        context: Context,
        user: FirebaseUser,
        stringFields: Map<String, String>,
        boolFields: Map<String, Boolean>
    ): Result<Unit> {
        val (projectId, dbId) = resolveProjectAndDb(context)
            ?: return Result.failure(IllegalStateException("NO_PROJECT_ID"))
        val idToken = withTimeoutOrNull(5_000L) {
            runCatching { user.getIdToken(false).await()?.token }.getOrNull()
        }?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("NO_ID_TOKEN"))
        val appCheckToken = getAppCheckTokenOrNull()
        val docName = "projects/$projectId/databases/$dbId/documents/users/${user.uid}"
        val url = "https://firestore.googleapis.com/v1/projects/${encodeSegment(projectId)}" +
            "/databases/${formatDatabasePathSegment(dbId)}/documents:commit"
        val bodyJson = buildCommitBodyJson(docName, stringFields, boolFields)

        return withContext(Dispatchers.IO) {
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .header("Authorization", "Bearer $idToken")
                    .header("Accept", "application/json")
                if (!appCheckToken.isNullOrBlank()) {
                    reqBuilder.header("X-Firebase-AppCheck", appCheckToken)
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code in 200..299) {
                        Result.success(Unit)
                    } else {
                        val code = when (resp.code) {
                            401 -> "UNAUTHENTICATED"
                            403 -> "PERMISSION_DENIED"
                            404 -> "NOT_FOUND"
                            else -> "REST_HTTP_${resp.code}"
                        }
                        Result.failure(IllegalStateException(code))
                    }
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    internal fun parseUserDocumentResponse(statusCode: Int, body: String): RestUserDocResult {
        if (statusCode == 404) {
            val lower = body.lowercase(Locale.ROOT)
            val isMissingDb = (lower.contains("database") && lower.contains("does not exist")) ||
                (lower.contains("database") && lower.contains("not found"))
            return if (isMissingDb) {
                RestUserDocResult.Failed("DB_NOT_FOUND")
            } else {
                RestUserDocResult.NotFound
            }
        }
        if (statusCode == 401) return RestUserDocResult.Failed("UNAUTHENTICATED")
        if (statusCode == 403) return RestUserDocResult.Failed("PERMISSION_DENIED")
        if (statusCode !in 200..299) return RestUserDocResult.Failed("REST_HTTP_$statusCode")
        return runCatching {
            val root = JsonParser.parseString(body).asJsonObject
            val fields = root.getAsJsonObject("fields") ?: JsonObject()
            val promptCompleted = fields.getAsJsonObject("phonePromptCompleted")
                ?.get("booleanValue")?.asBoolean == true
            val phoneHash = fields.getAsJsonObject("phoneHash")
                ?.get("stringValue")?.asString?.trim().orEmpty()
            val legacyPhone = fields.getAsJsonObject("phone")
                ?.get("stringValue")?.asString?.trim().orEmpty()
            val displayName = fields.getAsJsonObject("displayName")
                ?.get("stringValue")?.asString?.trim().orEmpty()
            val city = fields.getAsJsonObject("city")
                ?.get("stringValue")?.asString?.trim().orEmpty()
            RestUserDocResult.Exists(
                phonePromptCompleted = promptCompleted,
                phoneHash = phoneHash,
                legacyPhone = legacyPhone,
                displayName = displayName,
                city = city
            )
        }.getOrElse {
            RestUserDocResult.Failed("REST_PARSE_ERROR")
        }
    }

    internal fun buildCommitBodyJson(
        documentName: String,
        stringFields: Map<String, String>,
        boolFields: Map<String, Boolean>
    ): String {
        val fieldsObj = JsonObject()
        val maskPaths = JsonArray()
        for ((k, v) in stringFields) {
            fieldsObj.add(k, JsonObject().apply { addProperty("stringValue", v) })
            maskPaths.add(k)
        }
        for ((k, v) in boolFields) {
            fieldsObj.add(k, JsonObject().apply { addProperty("booleanValue", v) })
            maskPaths.add(k)
        }
        val updateObj = JsonObject().apply {
            addProperty("name", documentName)
            add("fields", fieldsObj)
        }
        val serverTimeTransform = JsonObject().apply {
            addProperty("fieldPath", "updatedAt")
            addProperty("setToServerValue", "REQUEST_TIME")
        }
        val updateWrite = JsonObject().apply {
            add("update", updateObj)
            add("updateMask", JsonObject().apply { add("fieldPaths", maskPaths) })
            add("updateTransforms", JsonArray().apply { add(serverTimeTransform) })
        }
        return JsonObject().apply {
            add("writes", JsonArray().apply {
                add(updateWrite)
            })
        }.toString()
    }
}
