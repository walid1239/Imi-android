package com.walid.chat.core

import com.google.firebase.auth.FirebaseUser

sealed class SessionCheckResult {
    data class Valid(val uid: String) : SessionCheckResult()
    data object SignedOut : SessionCheckResult()
    data object AnonymousRejected : SessionCheckResult()
    data object EmailVerificationRequired : SessionCheckResult()
    data object InvalidEmailDomain : SessionCheckResult()
}

object SessionGuard {
    fun evaluate(uid: String?, isAnonymous: Boolean): SessionCheckResult = when {
        uid.isNullOrBlank() -> SessionCheckResult.SignedOut
        isAnonymous -> SessionCheckResult.AnonymousRejected
        else -> SessionCheckResult.Valid(uid)
    }

    fun evaluate(user: FirebaseUser?): SessionCheckResult {
        if (user == null) return SessionCheckResult.SignedOut
        return evaluateProviderSession(
            uid = user.uid,
            isAnonymous = user.isAnonymous,
            providerIds = user.providerData.map { it.providerId },
            email = user.email,
            emailVerified = user.isEmailVerified
        )
    }
}


// Provider validation is shared by Google and password sessions and covered by unit tests.
internal fun evaluateProviderSession(
    uid: String?,
    isAnonymous: Boolean,
    providerIds: List<String>,
    email: String?,
    emailVerified: Boolean
): SessionCheckResult {
    val base = SessionGuard.evaluate(uid, isAnonymous)
    if (base !is SessionCheckResult.Valid) return base
    if (!InputSanitizer.isGmailAddress(email.orEmpty())) return SessionCheckResult.InvalidEmailDomain
    if (providerIds.contains("google.com")) return base
    return if (emailVerified) base else SessionCheckResult.EmailVerificationRequired
}
