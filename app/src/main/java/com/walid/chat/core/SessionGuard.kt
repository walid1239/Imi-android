package com.walid.chat.core

import com.google.firebase.auth.FirebaseUser

sealed class SessionCheckResult {
    data class Valid(val uid: String) : SessionCheckResult()
    data object SignedOut : SessionCheckResult()
    data object AnonymousRejected : SessionCheckResult()
    data object EmailVerificationRequired : SessionCheckResult()
}

object SessionGuard {
    fun evaluate(uid: String?, isAnonymous: Boolean): SessionCheckResult = when {
        uid.isNullOrBlank() -> SessionCheckResult.SignedOut
        isAnonymous -> SessionCheckResult.AnonymousRejected
        else -> SessionCheckResult.Valid(uid)
    }

    fun evaluateProviderSession(
        uid: String?,
        isAnonymous: Boolean,
        email: String?,
        providerIds: Collection<String>,
        isEmailVerified: Boolean = true
    ): SessionCheckResult {
        val base = evaluate(uid = uid, isAnonymous = isAnonymous)
        if (base !is SessionCheckResult.Valid) return base
        val cleanEmail = email.orEmpty().trim()
        val hasGoogleProvider = providerIds.any { it == "google.com" }
        val hasFacebookProvider = providerIds.any { it == "facebook.com" }
        val hasPasswordProvider = providerIds.any { it == "password" }
        return when {
            hasGoogleProvider || hasFacebookProvider -> base
            hasPasswordProvider &&
                cleanEmail.isNotBlank() &&
                InputSanitizer.isValidEmail(cleanEmail) &&
                isEmailVerified -> base
            else -> SessionCheckResult.EmailVerificationRequired
        }
    }

    fun evaluate(user: FirebaseUser?): SessionCheckResult {
        if (user == null) return SessionCheckResult.SignedOut
        val providers = buildList {
            add(user.providerId)
            user.providerData.forEach { add(it.providerId) }
        }
        return evaluateProviderSession(
            uid = user.uid,
            isAnonymous = user.isAnonymous,
            email = user.email,
            providerIds = providers,
            isEmailVerified = user.isEmailVerified
        )
    }
}
