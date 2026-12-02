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
}
