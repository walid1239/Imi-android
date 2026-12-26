package com.walid.chat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.firestore.FirebaseFirestoreException
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.Phase1AuthStrings
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.core.SessionCheckResult
import com.walid.chat.core.SessionGuard
import com.walid.chat.core.ThemePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Phase1AuthSecurityTest {

    @Test
    fun phase1StringsAreNonBlankAcrossAllSixLanguages() {
        for (lang in AppLanguage.entries) {
            val copy = Phase1AuthStrings.get(lang)
            assertTrue("confirmPasswordLabel blank for $lang", copy.confirmPasswordLabel.isNotBlank())
            assertTrue("passwordMismatchError blank for $lang", copy.passwordMismatchError.isNotBlank())
            assertTrue("passwordTooWeakError blank for $lang", copy.passwordTooWeakError.isNotBlank())
            assertTrue("verifyEmailTitle blank for $lang", copy.verifyEmailTitle.isNotBlank())
            assertTrue("verifyEmailBody blank for $lang", copy.verifyEmailBody.isNotBlank())
            assertTrue("verifyEmailCheckBtn blank for $lang", copy.verifyEmailCheckBtn.isNotBlank())
            assertTrue("verifyEmailResendCooldownFormat blank for $lang", copy.verifyEmailResendCooldownFormat.contains("%d"))
            assertTrue("verifyEmailStillPending blank for $lang", copy.verifyEmailStillPending.isNotBlank())
            assertTrue("verifyEmailSignOutBtn blank for $lang", copy.verifyEmailSignOutBtn.isNotBlank())
            assertTrue("profileLoadErrorMessage blank for $lang", copy.profileLoadErrorMessage.isNotBlank())
            assertTrue("retryBtn blank for $lang", copy.retryBtn.isNotBlank())
            assertTrue("phoneServiceUnavailableError blank for $lang", copy.phoneServiceUnavailableError.isNotBlank())
            assertTrue("phoneLinkedUnverifiedBadge blank for $lang", copy.phoneLinkedUnverifiedBadge.isNotBlank())
            assertTrue("accountDisabledError blank for $lang", copy.accountDisabledError.isNotBlank())
        }
    }

    @Test
    fun signupPasswordStrengthRequiresLengthLetterAndDigit() {
        assertFalse(Phase1AuthStrings.isStrongEnoughForSignup("123456"))
        assertFalse(Phase1AuthStrings.isStrongEnoughForSignup("abcdefg"))
        assertFalse(Phase1AuthStrings.isStrongEnoughForSignup("abcdefgh"))
        assertFalse(Phase1AuthStrings.isStrongEnoughForSignup("12345678"))
        assertFalse(Phase1AuthStrings.isStrongEnoughForSignup("ab12345"))
        assertTrue(Phase1AuthStrings.isStrongEnoughForSignup("Pass1234"))
        assertTrue(Phase1AuthStrings.isStrongEnoughForSignup("imi2026secure"))
    }

    @Test
    fun sessionGuardEnforcesEmailVerificationAndRejectsAnonymous() {
        val anon = SessionGuard.evaluateProviderSession(
            uid = "u1",
            isAnonymous = true,
            email = "a@example.com",
            providerIds = listOf("password"),
            isEmailVerified = true
        )
        assertEquals(SessionCheckResult.AnonymousRejected, anon)

        val unverified = SessionGuard.evaluateProviderSession(
            uid = "u2",
            isAnonymous = false,
            email = "user@example.com",
            providerIds = listOf("password"),
            isEmailVerified = false
        )
        assertEquals(SessionCheckResult.EmailVerificationRequired, unverified)

        val verified = SessionGuard.evaluateProviderSession(
            uid = "u3",
            isAnonymous = false,
            email = "user@example.com",
            providerIds = listOf("password"),
            isEmailVerified = true
        )
        assertEquals(SessionCheckResult.Valid("u3"), verified)

        val google = SessionGuard.evaluateProviderSession(
            uid = "u_google",
            isAnonymous = false,
            email = "user@gmail.com",
            providerIds = listOf("google.com"),
            isEmailVerified = false
        )
        assertEquals(SessionCheckResult.Valid("u_google"), google)

        val facebookNoEmail = SessionGuard.evaluateProviderSession(
            uid = "u_fb",
            isAnonymous = false,
            email = null,
            providerIds = listOf("facebook.com"),
            isEmailVerified = false
        )
        assertEquals(SessionCheckResult.Valid("u_fb"), facebookNoEmail)
    }

    @Test
    fun permissionDeniedNeverClaimsPhoneIsAlreadyRegistered() {
        val ex = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        for (lang in AppLanguage.entries) {
            val msg = ServerErrorMapper.toLocalizedMessage(ex, lang)
            assertFalse("Unexpected phone conflict message for $lang: $msg", msg.contains("مرتبط بحساب آخر"))
            assertFalse("Unexpected phone conflict message for $lang: $msg", msg.contains("already linked", ignoreCase = true))
            assertFalse("Unexpected phone conflict message for $lang: $msg", msg.contains("déjà associé", ignoreCase = true))
        }
    }

    @Test
    fun themePreferencesDefaultsToLightAndPersistsOverrides() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("imi_appearance_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals(AppThemeMode.LIGHT, ThemePreferences.read(ctx))
        ThemePreferences.write(ctx, AppThemeMode.DARK)
        assertEquals(AppThemeMode.DARK, ThemePreferences.read(ctx))
        ThemePreferences.write(ctx, AppThemeMode.SYSTEM)
        assertEquals(AppThemeMode.SYSTEM, ThemePreferences.read(ctx))
    }
}
