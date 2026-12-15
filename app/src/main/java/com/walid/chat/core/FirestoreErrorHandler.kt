package com.walid.chat.core

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun isOfflineFirestoreException(exception: Throwable?): Boolean {
    if (exception == null) return false
    val causes = generateSequence(exception) { it.cause }.toList()
    return causes.any { cause ->
        val firestoreCode = (cause as? FirebaseFirestoreException)?.code
        val msg = cause.message.orEmpty()
        firestoreCode == FirebaseFirestoreException.Code.UNAVAILABLE ||
            msg.contains("client is offline", ignoreCase = true) ||
            msg.contains("Failed to get document because the client is offline", ignoreCase = true)
    }
}

fun isSessionUnavailableException(exception: Throwable?): Boolean {
    if (exception == null) return false
    val causes = generateSequence(exception) { it.cause }.toList()
    return causes.any { cause ->
        val msg = cause.message.orEmpty()
        msg.contains("الجلسة السحابية غير متاحة", ignoreCase = true) ||
            msg.contains("الجلسات المجهولة مرفوضة", ignoreCase = true) ||
            msg.contains("User is not signed in", ignoreCase = true)
    }
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    if (isOfflineFirestoreException(rootError)) {
        Log.w("FirestoreError", "Firestore Offline: $jsonString")
    } else if (isSessionUnavailableException(rootError)) {
        Log.w("FirestoreError", "Firestore Session: $jsonString")
    } else {
        Log.e("FirestoreError", "Firestore Error: $jsonString")
    }
    return jsonString
}
