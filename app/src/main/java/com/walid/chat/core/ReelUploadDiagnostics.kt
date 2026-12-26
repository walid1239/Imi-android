package com.walid.chat.core

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

class ReelUploadDiagnosticException(
    val diagnosticCode: String,
    val stage: String,
    cause: Throwable? = null
) : IOException(diagnosticCode, cause)

object ReelUploadDiagnostics {
    const val CODE_BASE = "R06"
    const val CODE_PERMISSION_DENIED = "R06-PERMISSION_DENIED"
    const val CODE_UNAUTHENTICATED = "R06-UNAUTHENTICATED"
    const val CODE_UNAVAILABLE = "R06-UNAVAILABLE"
    const val CODE_DEADLINE_EXCEEDED = "R06-DEADLINE_EXCEEDED"
    const val CODE_RESOURCE_EXHAUSTED = "R06-RESOURCE_EXHAUSTED"
    const val CODE_FAILED_PRECONDITION = "R06-FAILED_PRECONDITION"
    const val CODE_NOT_FOUND = "R06-NOT_FOUND"
    const val CODE_ABORTED = "R06-ABORTED"
    const val CODE_TIMEOUT = "R06-TIMEOUT"
    const val CODE_NETWORK = "R06-NETWORK"
    const val CODE_INVALID_MEDIA = "R06-INVALID_MEDIA"
    const val CODE_INCOMPLETE_CHUNKS = "R06-INCOMPLETE_CHUNKS"
    const val CODE_CLOUDINARY_UNAVAILABLE = "R06-CLOUDINARY_UNAVAILABLE"
    const val CODE_SIGNATURE_EXPIRED = "R06-SIGNATURE_EXPIRED"
    const val CODE_QUOTA_EXCEEDED = "R06-QUOTA_EXCEEDED"
    const val CODE_DRAFT_FAILED = "R06-DRAFT_FAILED"
    const val CODE_UPLOAD_TOO_LARGE = "R06-TOO_LARGE"
    const val CODE_VERIFICATION_FAILED = "R06-VERIFY_FAILED"

    fun classifyFailureCode(error: Throwable?): String {
        if (error == null) return CODE_BASE
        val causes = generateSequence(error) { it.cause }.toList()
        causes.filterIsInstance<ReelUploadDiagnosticException>().firstOrNull()?.let {
            return it.diagnosticCode
        }
        val firestoreCode = causes.filterIsInstance<FirebaseFirestoreException>().firstOrNull()?.code
        if (firestoreCode != null) {
            return when (firestoreCode) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> CODE_PERMISSION_DENIED
                FirebaseFirestoreException.Code.UNAUTHENTICATED -> CODE_UNAUTHENTICATED
                FirebaseFirestoreException.Code.UNAVAILABLE -> CODE_UNAVAILABLE
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> CODE_DEADLINE_EXCEEDED
                FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> CODE_RESOURCE_EXHAUSTED
                FirebaseFirestoreException.Code.FAILED_PRECONDITION -> CODE_FAILED_PRECONDITION
                FirebaseFirestoreException.Code.NOT_FOUND -> CODE_NOT_FOUND
                FirebaseFirestoreException.Code.ABORTED -> CODE_ABORTED
                else -> CODE_BASE
            }
        }
        if (causes.any { it is TimeoutCancellationException }) return CODE_TIMEOUT
        if (causes.any {
                it is FirebaseNetworkException ||
                    it is UnknownHostException ||
                    it is ConnectException ||
                    it is SocketTimeoutException
            }
        ) {
            return CODE_NETWORK
        }
        if (causes.any { it is IllegalArgumentException }) return CODE_INVALID_MEDIA
        return CODE_BASE
    }

    fun classifyHttpStatus(statusCode: Int?, serverMessage: String? = null): String {
        val msg = serverMessage.orEmpty()
        if (msg.contains("صلاحية توقيع") || msg.contains("signature expired", ignoreCase = true)) {
            return CODE_SIGNATURE_EXPIRED
        }
        if (msg.contains("Cloudinary", ignoreCase = true) &&
            (msg.contains("غير مفعّل") || msg.contains("غير متوفرة") || msg.contains("غير مفعّلة"))
        ) {
            return CODE_CLOUDINARY_UNAVAILABLE
        }
        return when (statusCode) {
            401 -> CODE_UNAUTHENTICATED
            403 -> CODE_PERMISSION_DENIED
            402, 420, 429 -> CODE_QUOTA_EXCEEDED
            413 -> CODE_UPLOAD_TOO_LARGE
            400 -> CODE_INVALID_MEDIA
            404 -> CODE_NOT_FOUND
            408, 504 -> CODE_TIMEOUT
            409, 412 -> CODE_FAILED_PRECONDITION
            503 -> CODE_CLOUDINARY_UNAVAILABLE
            in 500..599 -> CODE_UNAVAILABLE
            else -> CODE_BASE
        }
    }

    fun isRetryableHttpStatus(statusCode: Int?): Boolean =
        statusCode in setOf(408, 500, 502, 503, 504)

    /**
     * Parses HTTP `Retry-After` header (delta-seconds or HTTP-date) into bounded milliseconds.
     * Returns null when absent, unparseable, or non-positive.
     */
    fun parseRetryAfterMs(
        headerValue: String?,
        nowMillis: Long = System.currentTimeMillis(),
        maxDelayMs: Long = 15_000L
    ): Long? {
        val raw = headerValue?.trim().orEmpty()
        if (raw.isEmpty()) return null
        raw.toLongOrNull()?.let { seconds ->
            if (seconds <= 0L) return null
            val millis = if (seconds > Long.MAX_VALUE / 1000L) maxDelayMs else seconds * 1000L
            return min(millis, maxDelayMs)
        }
        return runCatching {
            val parsedDate = java.time.ZonedDateTime.parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            val delta = parsedDate.toInstant().toEpochMilli() - nowMillis
            if (delta <= 0L) null else min(delta, maxDelayMs)
        }.getOrNull()
    }

    fun computeBackoffDelayMs(
        attempt: Int,
        baseDelayMs: Long = 800L,
        maxDelayMs: Long = 10_000L,
        jitterRatio: Double = 0.0,
        retryAfterMs: Long? = null
    ): Long {
        if (retryAfterMs != null && retryAfterMs > 0L) {
            return retryAfterMs.coerceAtMost(maxDelayMs.coerceAtLeast(retryAfterMs.coerceAtMost(15_000L)))
        }
        val safeAttempt = attempt.coerceIn(1, 6)
        val raw = (baseDelayMs * 2.0.pow((safeAttempt - 1).toDouble())).roundToLong()
        val capped = min(raw, maxDelayMs)
        val clampedJitter = jitterRatio.coerceIn(0.0, 1.0)
        return min(maxDelayMs, capped + (capped * 0.25 * clampedJitter).roundToLong())
    }

    fun isRetryableError(error: Throwable?): Boolean {
        val code = classifyFailureCode(error)
        return code in setOf(
            CODE_UNAVAILABLE,
            CODE_DEADLINE_EXCEEDED,
            CODE_ABORTED,
            CODE_TIMEOUT,
            CODE_NETWORK
        )
    }

    fun validateChunkSequence(expectedChunkCount: Int, observedIndices: List<Int>): Boolean {
        if (observedIndices.isEmpty()) return false
        val sorted = observedIndices.sorted()
        val targetCount = if (expectedChunkCount > 0) expectedChunkCount else sorted.size
        if (sorted.size != targetCount) return false
        for (i in 0 until targetCount) {
            if (sorted[i] != i) return false
        }
        return true
    }

    fun validateDraftMetadataKeys(metaData: Map<String, Any>): Boolean {
        val allowed = setOf(
            "ownerUid", "caption", "videoUrl", "contentType", "status", "storageMode",
            "chunkCount", "byteSize", "likesCount", "commentsCount", "viewsCount",
            "durationSec", "ownerHandle", "createdAt"
        )
        if (!metaData.keys.all { it in allowed }) return false
        val ownerUid = metaData["ownerUid"] as? String ?: return false
        val caption = metaData["caption"] as? String ?: return false
        val videoUrl = metaData["videoUrl"] as? String ?: return false
        val status = metaData["status"] as? String ?: return false
        if (ownerUid.isBlank() || caption.length > 300 || videoUrl.isBlank()) return false
        if (status !in setOf("uploading", "approved")) return false
        val storageMode = metaData["storageMode"] as? String
        if (storageMode == "firestore_chunks") {
            val chunkCount = (metaData["chunkCount"] as? Int) ?: return false
            val byteSize = (metaData["byteSize"] as? Int) ?: return false
            if (chunkCount !in 1..30 || byteSize !in 1..12_582_912) return false
            if (!videoUrl.startsWith("imi://firestore/reels/")) return false
        }
        return true
    }

    fun localizedMessage(code: String, language: AppLanguage): String = when (code) {
        CODE_CLOUDINARY_UNAVAILABLE -> when (language) {
            AppLanguage.ARABIC -> "رفع الفيديو السحابي غير مفعّل حالياً على الخادم (يتطلب إعداد Cloudinary). ($code)"
            AppLanguage.FRENCH -> "L'envoi vidéo cloud n'est pas encore activé sur le serveur (configuration Cloudinary requise). ($code)"
            AppLanguage.SPANISH -> "La subida de vídeo en la nube aún no está activada en el servidor (requiere Cloudinary). ($code)"
            AppLanguage.GERMAN -> "Der Cloud-Video-Upload ist auf dem Server noch nicht aktiviert (Cloudinary erforderlich). ($code)"
            AppLanguage.TURKISH -> "Bulut video yükleme şu anda sunucuda etkin değil (Cloudinary kurulumu gerekli). ($code)"
            AppLanguage.ENGLISH -> "Cloud video upload is currently unavailable on the server (Cloudinary setup required). ($code)"
        }
        CODE_SIGNATURE_EXPIRED -> when (language) {
            AppLanguage.ARABIC -> "انتهت صلاحية توقيع الرفع؛ أعد المحاولة لتجهيز رفع جديد. ($code)"
            AppLanguage.FRENCH -> "La signature d'envoi a expiré ; réessayez pour préparer un nouvel envoi. ($code)"
            AppLanguage.SPANISH -> "La firma de subida ha caducado; inténtalo de nuevo para generar una nueva. ($code)"
            AppLanguage.GERMAN -> "Die Upload-Signatur ist abgelaufen; versuche es erneut für eine neue Signatur. ($code)"
            AppLanguage.TURKISH -> "Yükleme imzasının süresi doldu; yeni bir yükleme başlatmak için tekrar deneyin. ($code)"
            AppLanguage.ENGLISH -> "Upload signature expired; please retry to prepare a fresh upload. ($code)"
        }
        CODE_QUOTA_EXCEEDED -> when (language) {
            AppLanguage.ARABIC -> "تم بلوغ الحد المجاني أو حد الطلبات للرفع؛ حاول لاحقاً. ($code)"
            AppLanguage.FRENCH -> "Quota gratuit ou limite de requêtes atteint ; réessayez plus tard. ($code)"
            AppLanguage.SPANISH -> "Se alcanzó el límite gratuito o de solicitudes; inténtalo más tarde. ($code)"
            AppLanguage.GERMAN -> "Kostenloses Kontingent oder Anfragelimit erreicht; bitte später erneut versuchen. ($code)"
            AppLanguage.TURKISH -> "Ücretsiz kota veya istek sınırına ulaşıldı; daha sonra tekrar deneyin. ($code)"
            AppLanguage.ENGLISH -> "Free quota or rate limit reached; please try again later. ($code)"
        }
        CODE_UPLOAD_TOO_LARGE -> when (language) {
            AppLanguage.ARABIC -> "حجم الفيديو يتجاوز الحد المسموح به للرفع (100 ميغابايت). ($code)"
            AppLanguage.FRENCH -> "La taille de la vidéo dépasse la limite autorisée (100 Mo). ($code)"
            AppLanguage.SPANISH -> "El tamaño del vídeo supera el límite permitido (100 MB). ($code)"
            AppLanguage.GERMAN -> "Die Videogröße überschreitet das zulässige Limit (100 MB). ($code)"
            AppLanguage.TURKISH -> "Video boyutu izin verilen sınırı (100 MB) aşıyor. ($code)"
            AppLanguage.ENGLISH -> "Video size exceeds the allowed upload limit (100 MB). ($code)"
        }
        CODE_VERIFICATION_FAILED -> when (language) {
            AppLanguage.ARABIC -> "تعذر التحقق من الفيديو المرفوع لدى مزود التخزين؛ أعد المحاولة. ($code)"
            AppLanguage.FRENCH -> "Impossible de vérifier la vidéo envoyée auprès du fournisseur. Réessayez. ($code)"
            AppLanguage.SPANISH -> "No se pudo verificar el vídeo subido con el proveedor. Inténtalo de nuevo. ($code)"
            AppLanguage.GERMAN -> "Das hochgeladene Video konnte beim Anbieter nicht bestätigt werden. Bitte erneut versuchen. ($code)"
            AppLanguage.TURKISH -> "Yüklenen video sağlayıcıda doğrulanamadı. Tekrar deneyin. ($code)"
            AppLanguage.ENGLISH -> "Could not verify the uploaded video with the storage provider. Please retry. ($code)"
        }
        CODE_DRAFT_FAILED -> when (language) {
            AppLanguage.ARABIC -> "تعذر إنشاء مسودة المقطع على الخادم؛ تحقق من الاتصال وأعد المحاولة. ($code)"
            AppLanguage.FRENCH -> "Impossible de créer le brouillon du Reel sur le serveur. Réessayez. ($code)"
            AppLanguage.SPANISH -> "No se pudo crear el borrador del Reel en el servidor. Inténtalo de nuevo. ($code)"
            AppLanguage.GERMAN -> "Der Reel-Entwurf konnte auf dem Server nicht erstellt werden. Bitte erneut versuchen. ($code)"
            AppLanguage.TURKISH -> "Sunucuda Reel taslağı oluşturulamadı. Tekrar deneyin. ($code)"
            AppLanguage.ENGLISH -> "Could not create the Reel draft on the server. Check connection and retry. ($code)"
        }
        CODE_PERMISSION_DENIED -> when (language) {
            AppLanguage.ARABIC -> "ليست لديك صلاحية لنشر هذا المقطع. ($code)"
            AppLanguage.FRENCH -> "Vous n'avez pas l'autorisation de publier cette vidéo. ($code)"
            AppLanguage.SPANISH -> "No tienes permiso para publicar este vídeo. ($code)"
            AppLanguage.GERMAN -> "Du hast keine Berechtigung, dieses Video zu veröffentlichen. ($code)"
            AppLanguage.TURKISH -> "Bu videoyu yayınlama izniniz yok. ($code)"
            AppLanguage.ENGLISH -> "You do not have permission to publish this video. ($code)"
        }
        CODE_UNAUTHENTICATED -> when (language) {
            AppLanguage.ARABIC -> "انتهت جلسة الدخول؛ أعد تسجيل الدخول ثم حاول نشر المقطع مجدداً. ($code)"
            AppLanguage.FRENCH -> "Votre session a expiré ; reconnectez-vous puis réessayez. ($code)"
            AppLanguage.SPANISH -> "Tu sesión ha caducado; vuelve a iniciar sesión e inténtalo de nuevo. ($code)"
            AppLanguage.GERMAN -> "Deine Sitzung ist abgelaufen; melde dich erneut an und versuche es wieder. ($code)"
            AppLanguage.TURKISH -> "Oturumunuzun süresi doldu; tekrar giriş yapıp deneyin. ($code)"
            AppLanguage.ENGLISH -> "Session expired; please sign in again and retry. ($code)"
        }
        CODE_TIMEOUT, CODE_DEADLINE_EXCEEDED -> when (language) {
            AppLanguage.ARABIC -> "انتهت مهلة تجهيز أو رفع الفيديو. تحقق من الشبكة أو اختر مقطعاً أقصر ثم أعد المحاولة. ($code)"
            AppLanguage.FRENCH -> "Délai dépassé lors de la préparation ou de l'envoi. Vérifiez le réseau ou choisissez une vidéo plus courte. ($code)"
            AppLanguage.SPANISH -> "Se agotó el tiempo al preparar o subir el vídeo. Comprueba la red o elige un clip más corto. ($code)"
            AppLanguage.GERMAN -> "Zeitüberschreitung beim Vorbereiten oder Hochladen. Netzwerk prüfen oder kürzeres Video wählen. ($code)"
            AppLanguage.TURKISH -> "Video hazırlama veya yükleme zaman aşımına uğradı. Ağı kontrol edin veya daha kısa klip seçin. ($code)"
            AppLanguage.ENGLISH -> "Timed out preparing or uploading video. Check your connection or pick a shorter clip. ($code)"
        }
        CODE_NETWORK -> when (language) {
            AppLanguage.ARABIC -> "لا يوجد اتصال مستقر بالإنترنت حالياً؛ تحقق من الشبكة وأعد المحاولة. ($code)"
            AppLanguage.FRENCH -> "Pas de connexion Internet stable ; vérifiez le réseau et réessayez. ($code)"
            AppLanguage.SPANISH -> "Sin conexión estable a Internet; comprueba tu red e inténtalo de nuevo. ($code)"
            AppLanguage.GERMAN -> "Keine stabile Internetverbindung; prüfe dein Netzwerk und versuche es erneut. ($code)"
            AppLanguage.TURKISH -> "Kararlı internet bağlantısı yok; ağınızı kontrol edip tekrar deneyin. ($code)"
            AppLanguage.ENGLISH -> "No stable internet connection; check your network and try again. ($code)"
        }
        CODE_RESOURCE_EXHAUSTED -> when (language) {
            AppLanguage.ARABIC -> "تم بلوغ الحصة المجانية المؤقتة للرفع؛ حاول لاحقاً أو اختر مقطعاً أقصر. ($code)"
            AppLanguage.FRENCH -> "Le quota gratuit temporaire est atteint ; réessayez plus tard ou choisissez une vidéo plus courte. ($code)"
            AppLanguage.SPANISH -> "Se alcanzó la cuota gratuita temporal; inténtalo más tarde o elige un vídeo más corto. ($code)"
            AppLanguage.GERMAN -> "Das kostenlose Kontingent wurde vorübergehend erreicht; bitte später erneut versuchen. ($code)"
            AppLanguage.TURKISH -> "Ücretsiz kota geçici olarak doldu; daha sonra tekrar deneyin veya daha kısa bir video seçin. ($code)"
            AppLanguage.ENGLISH -> "Temporary free quota reached; try again later or pick a shorter clip. ($code)"
        }
        CODE_INVALID_MEDIA -> when (language) {
            AppLanguage.ARABIC -> "حجم أو صيغة الفيديو غير صالحة للرفع. ($code)"
            AppLanguage.FRENCH -> "La taille ou le format de la vidéo n'est pas valide pour l'envoi. ($code)"
            AppLanguage.SPANISH -> "El tamaño o formato del vídeo no es válido para subirlo. ($code)"
            AppLanguage.GERMAN -> "Videogröße oder -format ist für den Upload ungültig. ($code)"
            AppLanguage.TURKISH -> "Video boyutu veya biçimi yükleme için geçersiz. ($code)"
            AppLanguage.ENGLISH -> "Video size or format is invalid for upload. ($code)"
        }
        CODE_INCOMPLETE_CHUNKS -> when (language) {
            AppLanguage.ARABIC -> "لم تصل جميع أجزاء الفيديو إلى الخادم؛ تحقق من الاتصال وأعد المحاولة. ($code)"
            AppLanguage.FRENCH -> "Tous les segments vidéo n'ont pas été confirmés par le serveur. Réessayez. ($code)"
            AppLanguage.SPANISH -> "No todos los fragmentos del vídeo fueron confirmados por el servidor. Inténtalo de nuevo. ($code)"
            AppLanguage.GERMAN -> "Nicht alle Videoteile wurden vom Server bestätigt. Bitte erneut versuchen. ($code)"
            AppLanguage.TURKISH -> "Tüm video parçaları sunucu tarafından doğrulanamadı. Tekrar deneyin. ($code)"
            AppLanguage.ENGLISH -> "Not all video segments were confirmed by the server. Please try again. ($code)"
        }
        CODE_FAILED_PRECONDITION -> when (language) {
            AppLanguage.ARABIC -> "تعذر استكمال نشر المقطع بسبب شرط غير مستوفى على الخادم. ($code)"
            AppLanguage.FRENCH -> "Publication impossible : une précondition du serveur n'est pas remplie. ($code)"
            AppLanguage.SPANISH -> "No se pudo publicar: falta una condición previa en el servidor. ($code)"
            AppLanguage.GERMAN -> "Veröffentlichung fehlgeschlagen: Eine Serverbedingung ist nicht erfüllt. ($code)"
            AppLanguage.TURKISH -> "Yayınlama başarısız: bir sunucu ön koşulu sağlanmadı. ($code)"
            AppLanguage.ENGLISH -> "Could not publish: a server precondition was not met. ($code)"
        }
        else -> when (language) {
            AppLanguage.ARABIC -> "لم يتم تأكيد الرفع من الخادم. تحقق من الاتصال وأعد المحاولة. ($code)"
            AppLanguage.FRENCH -> "Envoi non confirmé par le serveur. Vérifiez la connexion et réessayez. ($code)"
            AppLanguage.SPANISH -> "Envío no confirmado por el servidor. Comprueba la conexión e inténtalo de nuevo. ($code)"
            AppLanguage.GERMAN -> "Upload vom Server nicht bestätigt. Prüfe die Verbindung und versuche es erneut. ($code)"
            AppLanguage.TURKISH -> "Yükleme sunucu tarafından onaylanmadı. Bağlantınızı kontrol edip tekrar deneyin. ($code)"
            AppLanguage.ENGLISH -> "Upload not confirmed by the server. Check your connection and try again. ($code)"
        }
    }
}

