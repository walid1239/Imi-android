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
        return if (!user.email.isNullOrBlank() && user.providerData.any { it.providerId == "password" }) {
            base
        } else SessionCheckResult.AnonymousRejected
    }
}
