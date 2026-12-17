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

    fun evaluate(user: FirebaseUser?): SessionCheckResult {
        val base = evaluate(uid = user?.uid, isAnonymous = user?.isAnonymous == true)
        if (base !is SessionCheckResult.Valid || user == null) return base
        val isGoogleProvider = user.providerId == "google.com" ||
            user.providerData.any { it.providerId == "google.com" }
        val isPhoneProvider = user.providerId == "phone" && !user.phoneNumber.isNullOrBlank() ||
            (user.providerData.any { it.providerId == "phone" } && !user.phoneNumber.isNullOrBlank())
        if (isGoogleProvider || isPhoneProvider) return base
        val email = user.email.orEmpty()
        return if (user.isEmailVerified && InputSanitizer.isGmailAddress(email)) {
            base
        } else {
            SessionCheckResult.EmailVerificationRequired
        }
    }
}
