package com.walid.chat.core

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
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
        "تم إنهاء الجلسة القديمة؛ يرجى تسجيل الدخول بالبريد الإلكتروني أو Google."
    const val EMAIL_VERIFICATION_REQUIRED_NOTICE =
        "يرجى تأكيد بريدك الإلكتروني أو المتابعة عبر Google."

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
                FirebaseBootstrapResult(
                    firebaseApp = null,
                    auth = null,
                    setupError = "تعذّر الاتصال، حاول لاحقاً"
                )
            } else {
                installAppCheckSafely(firebaseApp, isDebugBuild)
                val firebaseAuth = FirebaseAuth.getInstance(firebaseApp)
                FirebaseBootstrapResult(
                    firebaseApp = firebaseApp,
                    auth = firebaseAuth,
                    setupError = null
                )
            }
        } catch (error: Exception) {
            val message = if (isDebugBuild) {
                error.localizedMessage ?: "تعذر تهيئة الخدمة السحابية."
            } else {
                "تعذّر الاتصال، حاول لاحقاً"
            }
            FirebaseBootstrapResult(firebaseApp = null, auth = null, setupError = message)
        }
    }

    private fun installAppCheckSafely(firebaseApp: FirebaseApp, isDebugBuild: Boolean) {
        runCatching {
            val appCheck = FirebaseAppCheck.getInstance(firebaseApp)
            val factory = if (isDebugBuild) {
                DebugAppCheckProviderFactory.getInstance()
            } else {
                PlayIntegrityAppCheckProviderFactory.getInstance()
            }
            appCheck.installAppCheckProviderFactory(factory)
        }.onFailure { error ->
            Log.w(TAG, "Skipping Firebase App Check initialization: ${error.message}")
        }
    }

    fun evaluateSession(
        auth: FirebaseAuth,
        signOutUnverified: Boolean = false
    ): SessionCheckResult {
        val result = SessionGuard.evaluate(auth.currentUser)
        if (result is SessionCheckResult.AnonymousRejected ||
            (signOutUnverified && result is SessionCheckResult.EmailVerificationRequired)
        ) {
            runCatching { auth.signOut() }
        }
        return result
    }

    fun syncPushTokenIfSignedIn(context: Context) {
        val appContext = context.applicationContext ?: context
        val cachedToken = PushTokenPreferences.getToken(appContext)
        if (!cachedToken.isNullOrBlank()) {
            val app = runCatching {
                FirebaseApp.getApps(appContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
            }.getOrNull() ?: return
            val session = SessionGuard.evaluate(runCatching { FirebaseAuth.getInstance(app).currentUser }.getOrNull())
            val uid = (session as? SessionCheckResult.Valid)?.uid ?: return
            if (!PushTokenPreferences.isRegisteredForUid(appContext, uid)) {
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
                PushTokenPreferences.markRegisteredForUid(appContext, uid, true)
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

