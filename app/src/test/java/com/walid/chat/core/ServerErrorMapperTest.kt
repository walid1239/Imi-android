package com.walid.chat.core

import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.walid.chat.data.repository.ImiApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerErrorMapperTest {

    @Test
    fun mapsFirestoreUnavailableAndAuthErrorsToArabic() {
        val unavailable = FirebaseFirestoreException(
            "Service unavailable",
            FirebaseFirestoreException.Code.UNAVAILABLE
        )
        assertTrue(ServerErrorMapper.toArabicMessage(unavailable).contains("الخادم غير متاح"))

        val unauthenticated = FirebaseFirestoreException(
            "Unauthenticated",
            FirebaseFirestoreException.Code.UNAUTHENTICATED
        )
        assertTrue(ServerErrorMapper.toArabicMessage(unauthenticated).contains("انتهت جلسة الدخول"))

        val permissionDenied = FirebaseFirestoreException(
            "Missing or insufficient permissions",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        assertTrue(ServerErrorMapper.toArabicMessage(permissionDenied).contains("صلاحية"))

        val providerDisabled = FirebaseAuthException(
            "ERROR_OPERATION_NOT_ALLOWED",
            "This operation is not allowed."
        )
        assertTrue(ServerErrorMapper.toArabicMessage(providerDisabled).contains("غير مفعّلة"))

        val emailInUse = FirebaseAuthException(
            "ERROR_EMAIL_ALREADY_IN_USE",
            "The email address is already in use by another account."
        )
        assertTrue(ServerErrorMapper.toArabicMessage(emailInUse).contains("مسجل مسبقاً"))
    }

    @Test
    fun mapsNetworkExceptionsAndPreservesArabicMessages() {
        val networkErr = UnknownHostException("api.example.test")
        assertTrue(ServerErrorMapper.toArabicMessage(networkErr).contains("الخادم غير متاح"))

        val apiErr = ImiApiException("الخادم غير متاح مؤقتاً", statusCode = 503, isServerUnavailable = true)
        assertEquals("الخادم غير متاح مؤقتاً", ServerErrorMapper.toArabicMessage(apiErr))

        val rawEnglish = IllegalStateException("Unexpected internal failure")
        assertEquals("الخادم غير متاح الآن", ServerErrorMapper.toArabicMessage(rawEnglish, "الخادم غير متاح الآن"))
    }

    @Test
    fun translatesFirestoreAuthAndRepositoryErrorsAcrossAllLanguagesWithoutArabicLeak() {
        val arabicRegex = Regex("[\\u0600-\\u06FF]")
        val errors = listOf(
            FirebaseFirestoreException("Denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
            FirebaseAuthException("ERROR_WRONG_PASSWORD", "Bad credentials"),
            IllegalArgumentException("الاسم الظاهر يجب أن يكون بين حرفين و60 حرفاً"),
            IllegalArgumentException("لا يمكن إرسال رسالة فارغة"),
            UnsupportedOperationException("رفع مقاطع Reels عبر التخزين السحابي غير متاح حالياً."),
            IllegalArgumentException("اكتب PUBLISH بالحروف الكبيرة للتأكيد.")
        )

        val nonArabic = listOf(
            AppLanguage.ENGLISH,
            AppLanguage.FRENCH,
            AppLanguage.SPANISH,
            AppLanguage.GERMAN,
            AppLanguage.TURKISH
        )

        val mappedDenied = nonArabic.map { lang ->
            ServerErrorMapper.toLocalizedMessage(errors[0], lang)
        }.toSet()
        assertEquals(5, mappedDenied.size)

        for (lang in nonArabic) {
            for (err in errors) {
                val msg = ServerErrorMapper.toLocalizedMessage(err, lang)
                assertTrue("Empty error mapping for $lang", msg.isNotBlank())
                assertTrue("Leaked Arabic char for $lang: $msg", !arabicRegex.containsMatchIn(msg))
            }
        }
    }

    @Test
    fun mapsSmsRegionDisabledAndInvalidCertHashAcrossAllLanguages() {
        val arabicRegex = Regex("[\\u0600-\\u06FF]")
        val smsRegionErr = FirebaseAuthException(
            "ERROR_OPERATION_NOT_ALLOWED",
            "This operation is not allowed. [ SMS unable to be sent until this region enabled by the app developer. ]"
        )
        val certHashErr = FirebaseAuthException(
            "ERROR_APP_NOT_AUTHORIZED",
            "Error getting project config. Failed with INVALID_CERT_HASH 400"
        )

        val arSms = ServerErrorMapper.toLocalizedMessage(smsRegionErr, AppLanguage.ARABIC)
        assertTrue(arSms.contains("SMS") && arSms.contains("Google"))

        val arCert = ServerErrorMapper.toLocalizedMessage(certHashErr, AppLanguage.ARABIC)
        assertTrue(arCert.contains("توقيع") && arCert.contains("Google"))

        for (lang in listOf(
            AppLanguage.ENGLISH,
            AppLanguage.FRENCH,
            AppLanguage.SPANISH,
            AppLanguage.GERMAN,
            AppLanguage.TURKISH
        )) {
            val smsMsg = ServerErrorMapper.toLocalizedMessage(smsRegionErr, lang)
            val certMsg = ServerErrorMapper.toLocalizedMessage(certHashErr, lang)
            assertTrue(smsMsg.contains("Google"))
            assertTrue(certMsg.contains("Google"))
            assertTrue(!arabicRegex.containsMatchIn(smsMsg))
            assertTrue(!arabicRegex.containsMatchIn(certMsg))
        }
    }
}
