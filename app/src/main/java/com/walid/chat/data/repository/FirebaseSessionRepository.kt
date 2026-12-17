package com.walid.chat.data.repository

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await

/** Requires a verified email account. */
class FirebaseSessionRepository(
    private val auth: FirebaseAuth
) {
    suspend fun ensureSignedIn(): Result<String> = runCatching {
        val user = auth.currentUser ?: error("سجل الدخول أولاً")
        user.reload().await()
        check(!user.isAnonymous && user.isEmailVerified) { "يجب تأكيد البريد الإلكتروني" }
        user.uid
    }

    fun currentUid(): String? = auth.currentUser?.takeIf { !it.isAnonymous && it.isEmailVerified }?.uid

    companion object {
        fun create(context: Context): FirebaseSessionRepository {
            check(FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
                "Firebase غير مهيأ. أضف google-services.json لتطبيق com.walid.chat."
            }
            return FirebaseSessionRepository(FirebaseAuth.getInstance())
        }
    }
}
