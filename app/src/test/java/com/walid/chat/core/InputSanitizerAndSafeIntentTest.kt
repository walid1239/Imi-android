package com.walid.chat.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InputSanitizerAndSafeIntentTest {

    @Test
    fun rejectsMalformedEmailsAndAcceptsValidOnes() {
        assertTrue(InputSanitizer.isValidEmail("student@imi.ma"))
        assertTrue(InputSanitizer.isValidEmail("first.last+1@mail.example.com"))

        assertFalse(InputSanitizer.isValidEmail("@"))
        assertFalse(InputSanitizer.isValidEmail("user@domain"))
        assertFalse(InputSanitizer.isValidEmail("user..name@domain.com"))
        assertFalse(InputSanitizer.isValidEmail(".user@domain.com"))
        assertFalse(InputSanitizer.isValidEmail("user @domain.com"))
        assertFalse(InputSanitizer.isValidEmail("user@-domain.com"))
    }

    @Test
    fun sanitizesStorageFileNamesAgainstPathTraversal() {
        assertEquals("passwd", InputSanitizer.sanitizeStorageFileName("../../etc/passwd"))
        assertEquals("photo.png", InputSanitizer.sanitizeStorageFileName("subdir/nested/photo.png"))
        assertEquals("video.mp4", InputSanitizer.sanitizeStorageFileName("..\\..\\video.mp4"))
        assertEquals("hidden.jpg", InputSanitizer.sanitizeStorageFileName("..hidden.jpg"))
        assertEquals("media_file", InputSanitizer.sanitizeStorageFileName("///...///"))
    }

    @Test
    fun validatesDocumentIdsAndStoragePaths() {
        assertTrue(InputSanitizer.isSafeDocumentId("conv_uid1_uid2"))
        assertFalse(InputSanitizer.isSafeDocumentId(""))
        assertFalse(InputSanitizer.isSafeDocumentId(".."))
        assertFalse(InputSanitizer.isSafeDocumentId("conv/../../admin"))
        assertFalse(InputSanitizer.isSafeDocumentId("conv\\sub"))

        assertTrue(InputSanitizer.isSafeStoragePath("chat_media/c1/123_photo.jpg"))
        assertFalse(InputSanitizer.isSafeStoragePath("/chat_media/c1/photo.jpg"))
        assertFalse(InputSanitizer.isSafeStoragePath("chat_media/../users/secret.jpg"))
        assertFalse(InputSanitizer.isSafeStoragePath("chat_media\\c1\\photo.jpg"))
    }

    @Test
    fun restrictsExternalUrlsToSafeHttpsHostsOnly() {
        assertTrue(InputSanitizer.isAllowedExternalHttpsUrl("https://maps.google.com/?q=33.57310,-7.58980"))
        assertTrue(InputSanitizer.isAllowedExternalHttpsUrl("https://academy.imi.ma/lesson/1.pdf"))

        assertFalse(InputSanitizer.isAllowedExternalHttpsUrl("http://imi.ma/insecure"))
        assertFalse(InputSanitizer.isAllowedExternalHttpsUrl("javascript:alert(1)"))
        assertFalse(InputSanitizer.isAllowedExternalHttpsUrl("file:///etc/hosts"))
        assertFalse(InputSanitizer.isAllowedExternalHttpsUrl("intent://scan/#Intent;end"))
        assertFalse(InputSanitizer.isAllowedExternalHttpsUrl("https://trusted.example@evil.example/login"))
        assertFalse(InputSanitizer.isAllowedExternalHttpsUrl("https://"))
    }

    @Test
    fun dialerPreservesPlusPrefixAndHandlesMissingActivitiesSafely() {
        assertEquals("+212612345678", InputSanitizer.sanitizePhoneForDialer(" +212 612-345-678 "))
        assertEquals("0612345678", InputSanitizer.sanitizePhoneForDialer("0612345678"))
        assertNull(InputSanitizer.sanitizePhoneForDialer("123"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = shadowOf(context.applicationContext as android.app.Application)

        // With no resolving dialer activity, Robolectric or SafeIntentHelper should handle without throwing.
        val blockedUrlResult = SafeIntentHelper.openExternalHttpsUrl(context, "javascript:alert(1)")
        assertFalse(blockedUrlResult)
        assertNull(app.nextStartedActivity)

        val opened = SafeIntentHelper.dialPhoneNumber(context, "+212612345678")
        assertTrue(opened)
        val startedDial = app.nextStartedActivity
        assertEquals("tel:+212612345678", startedDial.data.toString())
    }

    @Test
    fun firestoreErrorHandlerOmitsEmailFieldFromDiagnosticJson() {
        val json = handleFirestoreError(
            exception = IllegalStateException("Test diagnostic"),
            operationType = OperationType.GET,
            path = "users/test_uid"
        )
        assertFalse(json.contains("\"email\""))
        assertTrue(json.contains("\"operationType\":\"get\""))
    }

    @Test
    fun offlineFirestoreExceptionDetectedAndUserProfileCachePersists() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val offlineEx = com.google.firebase.firestore.FirebaseFirestoreException(
            "Failed to get document because the client is offline.",
            com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
        )
        assertTrue(isOfflineFirestoreException(offlineEx))
        assertTrue(isOfflineFirestoreException(RuntimeException("wrapped", offlineEx)))
        assertFalse(isOfflineFirestoreException(IllegalStateException("other error")))

        val sample = com.walid.chat.data.model.UserProfileData(
            uid = "uid_offline_test",
            displayName = "وليد",
            city = "الرباط",
            bio = "طالب",
            languages = listOf("العربية", "English"),
            role = "student",
            isTeacher = false
        )
        UserProfileCachePreferences.save(context, sample)
        val loaded = UserProfileCachePreferences.read(context, "uid_offline_test")
        assertEquals(sample, loaded)
        UserProfileCachePreferences.clear(context, "uid_offline_test")
    }
}
