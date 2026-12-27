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
    fun ownerSaveExplainsHttpAndFirestoreFailuresWithoutExposingPrivateDetails() {
        val server = ServerErrorMapper.ownerSaveMessage(
            ImiApiException("الخادم غير متاح", 503, isServerUnavailable = true),
            AppLanguage.FRENCH, "Erreur"
        )
        assertTrue(server.contains("IMI HTTP 503"))
        assertTrue(!server.contains("réseau"))
        val denied = ServerErrorMapper.ownerSaveMessage(
            FirebaseFirestoreException("private details", FirebaseFirestoreException.Code.PERMISSION_DENIED),
            AppLanguage.FRENCH, "Erreur"
        )
        assertTrue(denied.contains("autorisation"))
        assertTrue(denied.contains("Firebase PERMISSION_DENIED"))
        assertTrue(!denied.contains("private details"))
    }

    @Test
    fun phoneChangeAndNumberInUseAreDistinctEvenWhenBothReturn409() {
        val immutable = ImiApiException("لا يمكن تغيير رقم الهاتف بعد ربطه بالحساب.", 409)
        val used = ImiApiException("رقم الهاتف هذا مرتبط بحساب آخر بالفعل.", 409)
        for (lang in listOf(AppLanguage.ARABIC, AppLanguage.FRENCH)) {
            val first = ServerErrorMapper.ownerSaveMessage(immutable, lang, "Error")
            val second = ServerErrorMapper.ownerSaveMessage(used, lang, "Error")
            assertTrue(first != second && !first.contains("Error") && !second.contains("Error"))
        }
    }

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
        assertTrue(arSms.contains("SMS") && arSms.contains("البريد الإلكتروني") && !arSms.contains("Google"))

        val arCert = ServerErrorMapper.toLocalizedMessage(certHashErr, AppLanguage.ARABIC)
        assertTrue(arCert.contains("توقيع") && arCert.contains("البريد الإلكتروني") && !arCert.contains("Google"))

        val emailTokens = mapOf(
            AppLanguage.ENGLISH to "email",
            AppLanguage.FRENCH to "e-mail",
            AppLanguage.SPANISH to "correo",
            AppLanguage.GERMAN to "E-Mail",
            AppLanguage.TURKISH to "e-posta"
        )
        for ((lang, token) in emailTokens) {
            val smsMsg = ServerErrorMapper.toLocalizedMessage(smsRegionErr, lang)
            val certMsg = ServerErrorMapper.toLocalizedMessage(certHashErr, lang)
            assertTrue("Expected '$token' in $smsMsg", smsMsg.contains(token, ignoreCase = true))
            assertTrue("Expected '$token' in $certMsg", certMsg.contains(token, ignoreCase = true))
            assertTrue(!smsMsg.contains("Google", ignoreCase = true))
            assertTrue(!certMsg.contains("Google", ignoreCase = true))
            assertTrue(!arabicRegex.containsMatchIn(smsMsg))
            assertTrue(!arabicRegex.containsMatchIn(certMsg))
        }
    }

    @Test
    fun liveValidationMessagesAreNotHijackedAsServerUnavailableAndTranslateCleanly() {
        val arabicRegex = Regex("[\\u0600-\\u06FF]")
        val activeLiveErr = ImiApiException("يوجد بث مباشر نشط بالفعل. أنهِ البث الحالي أولاً.", statusCode = 409)
        val phoneInUseErr = ImiApiException("رقم الهاتف مستخدم مسبقاً في حساب آخر.", statusCode = 409)
        val teacherPageErr = ImiApiException("يجب إنشاء صفحة الأستاذ أولاً قبل بدء البث.", statusCode = 412)
        val replaySizeErr = ImiApiException("الحد الأقصى لحجم الفيديو المسجل هو 95 ميغابايت.", statusCode = 400)

        val frLive = ServerErrorMapper.toLocalizedMessage(activeLiveErr, AppLanguage.FRENCH)
        assertTrue("French live message must not become server unavailable: $frLive", !frLive.contains("momentanément indisponible", ignoreCase = true))
        assertTrue(frLive.contains("direct", ignoreCase = true))

        for (lang in AppLanguage.entries) {
            for (err in listOf(activeLiveErr, phoneInUseErr, teacherPageErr, replaySizeErr)) {
                val msg = ServerErrorMapper.toLocalizedMessage(err, lang)
                assertTrue(msg.isNotBlank())
                if (lang != AppLanguage.ARABIC) {
                    assertTrue("Leaked Arabic char for $lang: $msg", !arabicRegex.containsMatchIn(msg))
                }
            }
        }
    }
}
