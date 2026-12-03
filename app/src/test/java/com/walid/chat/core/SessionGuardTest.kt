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
    fun googleProviderStillMustUseGmailDomain() {
        assertEquals(
            SessionCheckResult.InvalidEmailDomain,
            evaluateProviderSession("uid-1", false, listOf("google.com"), "user@yahoo.com", true)
        )
        assertEquals(
            SessionCheckResult.Valid("uid-1"),
            evaluateProviderSession("uid-1", false, listOf("google.com"), "user@gmail.com", true)
        )
        assertEquals(
            SessionCheckResult.EmailVerificationRequired,
            evaluateProviderSession("uid-1", false, listOf("password"), "user@gmail.com", false)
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
