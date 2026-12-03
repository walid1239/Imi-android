package com.walid.chat.core

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import com.walid.chat.BuildConfig

data class FirebaseBootstrapResult(
    val firebaseApp: FirebaseApp? = null,
    val auth: FirebaseAuth? = null,
    val setupError: String? = null
)

/**
 * Centralized, order-safe Firebase and background-sync startup helper.
 *
 * Ensures notification channels, periodic sync scheduling, [FirebaseApp], [FirebaseAuth],
 * and FCM token caching run in deterministic order so startup never touches Firebase APIs
 * before [FirebaseApp] is initialized.
 */
object FirebaseBootstrap {
    private const val TAG = "FirebaseBootstrap"
    const val ANONYMOUS_REJECTED_NOTICE =
        "تم إنهاء الجلسة المجهولة القديمة؛ يرجى تسجيل الدخول بحساب Google أو بريد Gmail."
    const val EMAIL_VERIFICATION_REQUIRED_NOTICE =
        "يرجى تأكيد بريد Gmail أولاً عبر رابط التفعيل المرسل إلى بريدك ثم إعادة تسجيل الدخول."
    const val INVALID_EMAIL_DOMAIN_NOTICE = "يُسمح فقط بتسجيل الدخول ببريد Gmail أو Google المرتبط ببريد Gmail."

    fun initialize(
        context: Context,
        isDebugBuild: Boolean = BuildConfig.DEBUG
    ): FirebaseBootstrapResult {
        val appContext = context.applicationContext ?: context

        runCatching {
            ImiNotificationHelper.createNotificationChannels(appContext)
            PeriodicSyncWorker.schedule(appContext)
            if (PushTokenPreferences.getToken(appContext).isNullOrBlank() ||
                PushTokenPreferences.isRegistrationQuotaBlocked(appContext)
            ) {
                appContext.getSharedPreferences("com.google.firebase.messaging", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("auto_init", false)
                    .apply()
            }
        }

        return try {
            val firebaseApp = FirebaseApp.getApps(appContext)
                .firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
                ?: FirebaseApp.initializeApp(appContext)

            if (firebaseApp == null) {
                FirebaseBootstrapResult(firebaseApp = null, auth = null, setupError = null)
            } else {
                val firebaseAuth = FirebaseAuth.getInstance(firebaseApp)
                FirebaseBootstrapResult(
                    firebaseApp = firebaseApp,
                    auth = firebaseAuth,
                    setupError = null
                )
            }
        } catch (error: Exception) {
            val message = if (isDebugBuild) {
                error.localizedMessage ?: "تعذر تهيئة Firebase."
            } else {
                "تعذّر الاتصال، حاول لاحقاً"
            }
            FirebaseBootstrapResult(firebaseApp = null, auth = null, setupError = message)
        }
    }

    fun evaluateSession(
        auth: FirebaseAuth,
        signOutUnverified: Boolean = false
    ): SessionCheckResult {
        val result = SessionGuard.evaluate(auth.currentUser)
        if (result is SessionCheckResult.AnonymousRejected ||
            result is SessionCheckResult.InvalidEmailDomain ||
            (signOutUnverified && result is SessionCheckResult.EmailVerificationRequired)
        ) {
            runCatching { auth.signOut() }
        }
        return result
    }

    fun syncPushTokenIfSignedIn(context: Context) {
        val appContext = context.applicationContext ?: context
        val activeUid = runCatching {
            val app = FirebaseApp.getApps(appContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
                ?: return
            (SessionGuard.evaluate(FirebaseAuth.getInstance(app).currentUser) as? SessionCheckResult.Valid)?.uid
        }.getOrNull() ?: return
        val cachedToken = PushTokenPreferences.getToken(appContext)
        if (!cachedToken.isNullOrBlank()) {
            val previousUid = PushTokenPreferences.getRegisteredUid(appContext)
            if (shouldUnregisterPushTokenForAccountSwitch(previousUid, activeUid)) {
                val oldTokenRef = runCatching {
                    FirestoreProvider.get(appContext)
                        .collection("users")
                        .document(previousUid!!)
                        .collection("fcmTokens")
                        .document(cachedToken)
                }.getOrNull()
                if (oldTokenRef == null) {
                    revokeTokenBeforeAccountSwitch(appContext, FirebaseApp.getInstance(), activeUid)
                    return
                }
                oldTokenRef.delete().addOnCompleteListener { deletion ->
                    val currentUid = runCatching {
                        (SessionGuard.evaluate(FirebaseAuth.getInstance(FirebaseApp.getInstance()).currentUser)
                            as? SessionCheckResult.Valid)?.uid
                    }.getOrNull()
                    if (currentUid != activeUid) return@addOnCompleteListener
                    if (deletion.isSuccessful) {
                        PushTokenPreferences.markRegistered(appContext, false)
                        syncPushTokenToFirestoreIfSignedIn(appContext, cachedToken)
                    } else {
                        revokeTokenBeforeAccountSwitch(appContext, FirebaseApp.getInstance(), activeUid)
                    }
                }
                return
            }
            if (!PushTokenPreferences.isRegisteredFor(appContext, activeUid)) {
                syncPushTokenToFirestoreIfSignedIn(appContext, cachedToken)
            }
            return
        }
        if (PushTokenPreferences.isRegistrationQuotaBlocked(appContext)) return
        runCatching {
            val messaging = FirebaseMessaging.getInstance()
            messaging.token
                .addOnSuccessListener { token ->
                    if (!token.isNullOrBlank()) {
                        PushTokenPreferences.saveToken(appContext, token)
                        runCatching { messaging.isAutoInitEnabled = true }
                        syncPushTokenToFirestoreIfSignedIn(appContext, token)
                    }
                }
                .addOnFailureListener { error ->
                    if (error.message?.contains("TOO_MANY_REGISTRATIONS") == true) {
                        PushTokenPreferences.markRegistrationQuotaBlocked(appContext)
                        runCatching { messaging.isAutoInitEnabled = false }
                    }
                    Log.w(TAG, "Skipping FCM token sync: ${error.message}")
                }
        }
    }

    private fun revokeTokenBeforeAccountSwitch(context: Context, app: FirebaseApp, activeUid: String) {
        FirebaseMessaging.getInstance(app).deleteToken().addOnCompleteListener { deletion ->
            val currentUid = runCatching {
                (SessionGuard.evaluate(FirebaseAuth.getInstance(app).currentUser) as? SessionCheckResult.Valid)?.uid
            }.getOrNull()
            if (currentUid != activeUid) return@addOnCompleteListener
            if (deletion.isSuccessful) {
                PushTokenPreferences.clearToken(context)
                syncPushTokenIfSignedIn(context)
            } else {
                // Fail closed: do not attach the old token to the new account.
                Log.w(TAG, "Unable to revoke previous account FCM token during account switch.")
            }
        }
    }

    fun syncPushTokenToFirestoreIfSignedIn(context: Context, token: String) {
        val appContext = context.applicationContext ?: context
        val cleanToken = token.trim()
        if (!FcmTokenDocumentContract.isValidToken(cleanToken)) return
        val app = runCatching {
            FirebaseApp.getApps(appContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        }.getOrNull() ?: return
        val session = SessionGuard.evaluate(runCatching { FirebaseAuth.getInstance(app).currentUser }.getOrNull())
        val uid = (session as? SessionCheckResult.Valid)?.uid ?: return

        val docRef = runCatching {
            FirestoreProvider.get(appContext)
                .collection("users")
                .document(uid)
                .collection("fcmTokens")
                .document(cleanToken)
        }.getOrNull() ?: return

        docRef.get().addOnSuccessListener { snap ->
            val now = com.google.firebase.firestore.FieldValue.serverTimestamp()
            val task = if (snap != null && snap.exists()) {
                docRef.update(FcmTokenDocumentContract.buildUpdateFields(now))
            } else {
                docRef.set(FcmTokenDocumentContract.buildCreateFields(cleanToken, now))
            }
            task.addOnSuccessListener {
                PushTokenPreferences.markRegistered(appContext, true, uid)
            }.addOnFailureListener { err ->
                Log.w(TAG, "FCM Firestore token sync failed: ${err.message}")
            }
        }.addOnFailureListener { err ->
            Log.w(TAG, "FCM Firestore token check failed: ${err.message}")
        }
    }
}

internal object FcmTokenDocumentContract {
    private const val MIN_TOKEN_LENGTH = 21
    private const val MAX_TOKEN_LENGTH = 4096

    fun isValidToken(token: String): Boolean {
        val clean = token.trim()
        if (clean.length !in MIN_TOKEN_LENGTH..MAX_TOKEN_LENGTH) return false
        if (clean == "." || clean == "..") return false
        return !clean.contains('/') && !clean.contains('\\')
    }

    fun buildCreateFields(token: String, serverTimeValue: Any): Map<String, Any> {
        val clean = token.trim()
        require(isValidToken(clean)) { "رمز الإشعارات غير صالح." }
        return mapOf(
            "token" to clean,
            "createdAt" to serverTimeValue,
            "updatedAt" to serverTimeValue
        )
    }

    fun buildUpdateFields(serverTimeValue: Any): Map<String, Any> =
        mapOf("updatedAt" to serverTimeValue)
}



internal fun shouldUnregisterPushTokenForAccountSwitch(registeredUid: String?, activeUid: String): Boolean =
    !registeredUid.isNullOrBlank() && registeredUid != activeUid
