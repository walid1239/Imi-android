package com.walid.chat.core

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.walid.chat.data.repository.ImiApiException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ServerErrorMapper {
    private val arabicRegex = Regex("[\\u0600-\\u06FF]")

    fun toArabicMessage(
        error: Throwable?,
        fallback: String = "الخادم غير متاح حالياً؛ يرجى المحاولة لاحقاً."
    ): String {
        if (error == null) return fallback
        if (error is ImiApiException) {
            return error.message?.takeIf { it.isNotBlank() } ?: fallback
        }

        val causes = generateSequence(error) { it.cause }.toList()
        val firstArabicMessage = causes
            .mapNotNull { it.message?.trim() }
            .firstOrNull { it.isNotEmpty() && arabicRegex.containsMatchIn(it) }
        if (firstArabicMessage != null) {
            return firstArabicMessage
        }

        val firestoreError = causes.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
        if (firestoreError != null) {
            return when (firestoreError.code) {
                FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                    "انتهت جلسة الدخول؛ أعد تسجيل الدخول ثم حاول مجدداً."
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "ليست لديك صلاحية للوصول إلى هذه البيانات."
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
                FirebaseFirestoreException.Code.ABORTED ->
                    "الخادم غير متاح حالياً؛ تحقق من اتصالك بالإنترنت وحاول لاحقاً."
                else -> fallback
            }
        }

        val authError = causes.filterIsInstance<FirebaseAuthException>().firstOrNull()
        if (authError != null) {
            return when (authError.errorCode) {
                "ERROR_OPERATION_NOT_ALLOWED" ->
                    "طريقة تسجيل الدخول هذه غير مفعّلة في إعدادات المشروع حالياً."
                "ERROR_INVALID_CREDENTIAL",
                "ERROR_WRONG_PASSWORD",
                "ERROR_USER_NOT_FOUND" ->
                    "البريد الإلكتروني أو كلمة المرور غير صحيحة."
                "ERROR_INVALID_EMAIL" ->
                    "صيغة البريد الإلكتروني غير صحيحة."
                "ERROR_EMAIL_ALREADY_IN_USE" ->
                    "هذا البريد مسجل مسبقاً. انتقل إلى تسجيل الدخول."
                "ERROR_WEAK_PASSWORD" ->
                    "كلمة المرور ضعيفة؛ استخدم 6 أحرف على الأقل."
                "ERROR_USER_DISABLED" ->
                    "تم تعطيل هذا الحساب."
                "ERROR_TOO_MANY_REQUESTS" ->
                    "تم تجاوز عدد المحاولات المسموح به؛ انتظر قليلاً ثم أعد المحاولة."
                "ERROR_USER_TOKEN_EXPIRED",
                "ERROR_INVALID_USER_TOKEN",
                "ERROR_SESSION_COOKIE_EXPIRED" ->
                    "انتهت جلسة الدخول؛ أعد تسجيل الدخول بالبريد الإلكتروني."
                "ERROR_NETWORK_REQUEST_FAILED" ->
                    "الخادم غير متاح حالياً؛ تعذر الوصول إلى خدمة المصادقة."
                else -> "تعذر التحقق من جلسة الدخول عبر الخادم؛ حاول مجدداً."
            }
        }

        if (causes.any {
                it is FirebaseNetworkException ||
                    it is UnknownHostException ||
                    it is ConnectException ||
                    it is SocketTimeoutException ||
                    it is IOException
            }
        ) {
            return "الخادم غير متاح حالياً؛ تعذر الاتصال بالشبكة أو الوصول إلى الخادم."
        }

        return fallback
    }
}
