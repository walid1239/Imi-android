package com.walid.chat.data.repository

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.withTimeoutOrNull

/** Only for the phone link and teacher page, both explicitly allowed by the Spark owner rules. */
internal suspend fun <T : Any> saveOwnerRecord(
    uid: String,
    currentUid: () -> String?,
    apiConfigured: Boolean,
    apiWrite: suspend () -> T,
    firestoreWrite: suspend () -> T
): T {
    fun requireOwner() {
        if (uid.isBlank() || currentUid() != uid) {
            throw ImiApiException("انتهت جلسة الدخول، أعد تسجيل الدخول.", 401, isUnauthorized = true)
        }
    }
    requireOwner()
    if (apiConfigured) {
        try {
            val saved = apiWrite()
            requireOwner()
            return saved
        } catch (e: ImiApiException) {
            // Never bypass validation, session expiry, conflicts, permissions or rate limits.
            val unavailable = when (e.statusCode) {
                null -> e.isServerUnavailable
                404, 408, 500, 501, 502, 503, 504 -> true
                else -> false
            }
            if (e.isUnauthorized || !unavailable) throw e
        }
    }
    requireOwner()
    val saved = withTimeoutOrNull(15_000L) { firestoreWrite() }
        ?: throw FirebaseFirestoreException(
            "Owner write not confirmed", FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
        )
    requireOwner()
    return saved
}
