package com.walid.chat.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionGuardTest {
    @Test
    fun rejectsAnonymousSessionEvenWithNonBlankUid() {
        val result = SessionGuard.evaluate(uid = "anon_uid_123", isAnonymous = true)
        assertEquals(SessionCheckResult.AnonymousRejected, result)
    }

    @Test
    fun rejectsNullOrBlankUidAsSignedOut() {
        assertEquals(SessionCheckResult.SignedOut, SessionGuard.evaluate(uid = null, isAnonymous = false))
        assertEquals(SessionCheckResult.SignedOut, SessionGuard.evaluate(uid = "   ", isAnonymous = false))
    }

    @Test
    fun acceptsAuthenticatedNonAnonymousUid() {
        assertEquals(
            SessionCheckResult.Valid("user_abc_123"),
            SessionGuard.evaluate(uid = "user_abc_123", isAnonymous = false)
        )
    }

    @Test
    fun acceptsOnlyEmailAndPasswordProviderSessions() {
        assertEquals(
            SessionCheckResult.Valid("uid_email_1"),
            SessionGuard.evaluateProviderSession(
                uid = "uid_email_1",
                isAnonymous = false,
                email = "user@example.com",
                providerIds = listOf("firebase", "password")
            )
        )
        assertEquals(
            SessionCheckResult.Valid("uid_email_phone_1"),
            SessionGuard.evaluateProviderSession(
                uid = "uid_email_phone_1",
                isAnonymous = false,
                email = "user@outlook.com",
                providerIds = listOf("firebase", "password", "phone")
            )
        )
        assertEquals(
            SessionCheckResult.Valid("uid_google_1"),
            SessionGuard.evaluateProviderSession(
                uid = "uid_google_1",
                isAnonymous = false,
                email = "user@gmail.com",
                providerIds = listOf("firebase", "google.com")
            )
        )
        assertEquals(
            SessionCheckResult.Valid("uid_facebook_1"),
            SessionGuard.evaluateProviderSession(
                uid = "uid_facebook_1",
                isAnonymous = false,
                email = null,
                providerIds = listOf("firebase", "facebook.com")
            )
        )
        assertEquals(
            SessionCheckResult.EmailVerificationRequired,
            SessionGuard.evaluateProviderSession(
                uid = "uid_phone_only_1",
                isAnonymous = false,
                email = null,
                providerIds = listOf("firebase", "phone")
            )
        )
        assertEquals(
            SessionCheckResult.EmailVerificationRequired,
            SessionGuard.evaluateProviderSession(
                uid = "uid_unverified_1",
                isAnonymous = false,
                email = "user@example.com",
                providerIds = listOf("firebase", "password"),
                isEmailVerified = false
            )
        )
    }

    @Test
    fun acceptsOnlyGmailDomains() {
        assertTrue(InputSanitizer.isGmailAddress("Walid.User@Gmail.com "))
        assertTrue(InputSanitizer.isGmailAddress("user@googlemail.com"))
        assertFalse(InputSanitizer.isGmailAddress("user@yahoo.com"))
        assertFalse(InputSanitizer.isGmailAddress("anything@fake.org"))
        assertFalse(InputSanitizer.isGmailAddress("not-an-email"))
    }
}
