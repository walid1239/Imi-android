package com.walid.chat.core

import android.content.Context
import com.walid.chat.ui.validPhone
import com.walid.chat.ui.boundPhoneLabel
import com.google.gson.JsonParser
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneContactsHelperTest {

    @Test fun phoneConfirmationNormalizesInternationalAndArabicInput() {
        assertEquals("+212612345678", validPhone("٠٦١٢٣٤٥٦٧٨","MA"))
        assertEquals("+212612345678", validPhone("00212 612345678","MA"))
        assertEquals("+33612345678", validPhone("06 12 34 56 78","FR"))
    }

    @Test fun rejectsCountryMismatchAndIncompletePhone() {
        assertEquals(null, validPhone("+212612345678","FR"))
        assertEquals(null, validPhone("0612","MA"))
        assertEquals(null, validPhone("0612345678abc","MA"))
    }

    @Test fun bindingLabelOnlyShowsSuffixWhenLocked() {
        val info = JsonParser.parseString("""{"locked":true,"last":"78"}""").asJsonObject
        assertEquals("•••• 78", info.boundPhoneLabel())
        info.addProperty("locked",false)
        assertEquals("", info.boundPhoneLabel())
    }

    @Test
    fun normalizesAndPersistsPhoneNumberOncePerUid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uid = "uid_phone_test_1"
        assertFalse(PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, uid))

        PhoneDirectoryPreferences.savePhone(context, uid, "+212 612-345-678")
        assertTrue(PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, uid))
        assertEquals("+212612345678", PhoneDirectoryPreferences.getPhone(context, uid))
        assertTrue(PhoneDirectoryPreferences.phonesMatch("+212612345678", "0612345678"))
    }

    @Test
    fun formatsAndParsesWhatsAppLocationMessage() {
        val formatted = LocationShareHelper.formatLocationMessage(33.57310, -7.58980)
        val parsed = LocationShareHelper.parseLocationMessage(formatted)
        assertNotNull(parsed)
        assertEquals(33.57310, parsed!!.latitude, 0.0001)
        assertEquals(-7.58980, parsed.longitude, 0.0001)
        assertEquals("https://maps.google.com/?q=33.57310,-7.58980", parsed.mapsUrl)
    }

    @Test
    fun phoneSaveKeepsCloudSyncFalseUntilConfirmedAndConsentDefaultsFalse() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uid = "uid_privacy_sync_1"
        assertFalse(PhoneDirectoryPreferences.isPhoneCloudSynced(context, uid))
        assertFalse(PhoneDirectoryPreferences.hasContactsUploadConsent(context, uid))

        PhoneDirectoryPreferences.savePhone(context, uid, "+212611223344")
        assertFalse(PhoneDirectoryPreferences.isPhoneCloudSynced(context, uid))

        PhoneDirectoryPreferences.markPhoneCloudSynced(context, uid, true)
        assertTrue(PhoneDirectoryPreferences.isPhoneCloudSynced(context, uid))

        // Saving a local number resets cloudSynced to false until server save completes
        PhoneDirectoryPreferences.savePhone(context, uid, "+212622334455")
        assertFalse(PhoneDirectoryPreferences.isPhoneCloudSynced(context, uid))

        PhoneDirectoryPreferences.setContactsUploadConsent(context, uid, true)
        assertTrue(PhoneDirectoryPreferences.hasContactsUploadConsent(context, uid))
    }

    @Test
    fun returningUserWithAuthOrRemoteOrLocalPhoneIsNeverPromptedAgain() {
        assertTrue(
            PhoneDirectoryPreferences.shouldShowOnboardingPrompt(
                hasLocalPromptCompleted = false,
                localPhone = "",
                firebaseAuthPhone = null,
                remotePhonePromptCompleted = false,
                remotePhoneHash = null
            )
        )
        assertFalse(
            PhoneDirectoryPreferences.shouldShowOnboardingPrompt(
                hasLocalPromptCompleted = true,
                localPhone = "",
                firebaseAuthPhone = null,
                remotePhonePromptCompleted = false,
                remotePhoneHash = null
            )
        )
        assertFalse(
            PhoneDirectoryPreferences.shouldShowOnboardingPrompt(
                hasLocalPromptCompleted = false,
                localPhone = "+212612345678",
                firebaseAuthPhone = null,
                remotePhonePromptCompleted = false,
                remotePhoneHash = null
            )
        )
        assertFalse(
            PhoneDirectoryPreferences.shouldShowOnboardingPrompt(
                hasLocalPromptCompleted = false,
                localPhone = "",
                firebaseAuthPhone = "+212612345678",
                remotePhonePromptCompleted = false,
                remotePhoneHash = null
            )
        )
        assertFalse(
            PhoneDirectoryPreferences.shouldShowOnboardingPrompt(
                hasLocalPromptCompleted = false,
                localPhone = "",
                firebaseAuthPhone = null,
                remotePhonePromptCompleted = true,
                remotePhoneHash = null
            )
        )
        assertFalse(
            PhoneDirectoryPreferences.shouldShowOnboardingPrompt(
                hasLocalPromptCompleted = false,
                localPhone = "",
                firebaseAuthPhone = null,
                remotePhonePromptCompleted = false,
                remotePhoneHash = PhoneDirectoryPreferences.sha256Hex("+212612345678")
            )
        )
    }

    @Test
    fun combineWithCountryCodeAvoidsDoublingCountryCode() {
        assertEquals("+212612345678", PhoneDirectoryPreferences.combineWithCountryCode("0612345678", "+212"))
        assertEquals("+212612345678", PhoneDirectoryPreferences.combineWithCountryCode("612345678", "+212"))
        assertEquals("+212612345678", PhoneDirectoryPreferences.combineWithCountryCode("+212 612345678", "+212"))
        assertEquals("+212612345678", PhoneDirectoryPreferences.combineWithCountryCode("212612345678", "+212"))
        assertEquals("+33612345678", PhoneDirectoryPreferences.combineWithCountryCode("+33612345678", "+212"))
    }

    @Test
    fun bindsPhonePermanentlyToEmailAndLocksEditing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uid = "uid_bound_email_test"
        assertFalse(PhoneDirectoryPreferences.isPhoneLocked(context, uid))
        assertEquals("", PhoneDirectoryPreferences.getBoundEmail(context, uid))

        PhoneDirectoryPreferences.savePhoneWithEmail(
            context = context,
            uid = uid,
            email = "user@example.com",
            rawPhone = "0612345678"
        )
        assertTrue(PhoneDirectoryPreferences.isPhoneLocked(context, uid))
        assertEquals("+212612345678", PhoneDirectoryPreferences.getPhone(context, uid))
        assertEquals("user@example.com", PhoneDirectoryPreferences.getBoundEmail(context, uid))
    }

    @Test
    fun generatesAccurateCandidateE164NumbersForSearch() {
        val candidatesLocal = PhoneDirectoryPreferences.generateE164Candidates("0612345678")
        assertTrue(candidatesLocal.contains("+212612345678"))

        val candidatesInternational = PhoneDirectoryPreferences.generateE164Candidates("+33612345678")
        assertTrue(candidatesInternational.contains("+33612345678"))

        val candidatesCleanCode = PhoneDirectoryPreferences.generateE164Candidates("212612345678")
        assertTrue(candidatesCleanCode.contains("+212612345678"))
    }
}
