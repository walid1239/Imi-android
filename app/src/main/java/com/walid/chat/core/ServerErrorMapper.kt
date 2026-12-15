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
    ): String = toLocalizedMessage(
        error = error,
        language = AppLanguage.ARABIC,
        fallback = fallback
    )

    fun toLocalizedMessage(
        error: Throwable?,
        language: AppLanguage,
        fallback: String = defaultUnavailableFallback(language)
    ): String {
        val localizedFallback = if (language != AppLanguage.ARABIC && arabicRegex.containsMatchIn(fallback)) {
            defaultUnavailableFallback(language)
        } else {
            fallback
        }
        if (error == null) return localizedFallback

        if (error is ImiApiException) {
            val raw = error.message?.trim().orEmpty()
            if (raw.isNotEmpty()) {
                return translateKnownServerMessage(raw, language) ?: if (
                    language != AppLanguage.ARABIC && arabicRegex.containsMatchIn(raw)
                ) {
                    localizedFallback
                } else {
                    raw
                }
            }
            return localizedFallback
        }

        val causes = generateSequence(error) { it.cause }.toList()
        val firstArabicMessage = causes
            .mapNotNull { it.message?.trim() }
            .firstOrNull { it.isNotEmpty() && arabicRegex.containsMatchIn(it) }
        if (firstArabicMessage != null) {
            if (language == AppLanguage.ARABIC) {
                return firstArabicMessage
            }
            translateKnownServerMessage(firstArabicMessage, language)?.let { return it }
            return localizedFallback
        }

        val firestoreError = causes.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
        if (firestoreError != null) {
            return mapFirestoreError(firestoreError.code, language, localizedFallback)
        }

        val authError = causes.filterIsInstance<FirebaseAuthException>().firstOrNull()
        if (authError != null) {
            if (authError.errorCode.contains("CERT_HASH", ignoreCase = true) ||
                authError.message?.contains("certificate hash", ignoreCase = true) == true
            ) {
                return missingCertHashMessage(language)
            }
            return mapAuthError(authError.errorCode, language)
        }

        if (causes.any {
                it is FirebaseNetworkException ||
                    it is UnknownHostException ||
                    it is ConnectException ||
                    it is SocketTimeoutException ||
                    it is IOException
            }
        ) {
            return networkUnavailableMessage(language)
        }

        return localizedFallback
    }

    private fun mapFirestoreError(
        code: FirebaseFirestoreException.Code,
        language: AppLanguage,
        fallback: String
    ): String = when (code) {
        FirebaseFirestoreException.Code.UNAUTHENTICATED -> when (language) {
            AppLanguage.ARABIC -> "انتهت جلسة الدخول؛ أعد تسجيل الدخول ثم حاول مجدداً."
            AppLanguage.FRENCH -> "Votre session a expiré ; veuillez vous reconnecter."
            AppLanguage.SPANISH -> "Tu sesión ha caducado; vuelve a iniciar sesión."
            AppLanguage.GERMAN -> "Deine Sitzung ist abgelaufen; bitte melde dich erneut an."
            AppLanguage.TURKISH -> "Oturumunuzun süresi doldu; lütfen tekrar giriş yapın."
            AppLanguage.ENGLISH -> "Session expired; please sign in again."
        }
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> when (language) {
            AppLanguage.ARABIC -> "ليست لديك صلاحية للوصول إلى هذه البيانات."
            AppLanguage.FRENCH -> "Vous n'avez pas l'autorisation d'accéder à ces données."
            AppLanguage.SPANISH -> "No tienes permiso para acceder a estos datos."
            AppLanguage.GERMAN -> "Du hast keine Berechtigung für den Zugriff auf diese Daten."
            AppLanguage.TURKISH -> "Bu verilere erişim izniniz yok."
            AppLanguage.ENGLISH -> "You do not have permission to access this data."
        }
        FirebaseFirestoreException.Code.UNAVAILABLE,
        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
        FirebaseFirestoreException.Code.ABORTED -> when (language) {
            AppLanguage.ARABIC -> "الخادم غير متاح حالياً؛ تحقق من اتصالك بالإنترنت وحاول لاحقاً."
            AppLanguage.FRENCH -> "Le serveur est momentanément indisponible ; vérifiez votre connexion Internet."
            AppLanguage.SPANISH -> "El servidor no está disponible ahora; comprueba tu conexión e inténtalo de nuevo."
            AppLanguage.GERMAN -> "Der Server ist derzeit nicht erreichbar; überprüfe deine Internetverbindung."
            AppLanguage.TURKISH -> "Sunucu şu anda kullanılamıyor; internet bağlantınızı kontrol edip tekrar deneyin."
            AppLanguage.ENGLISH -> "Server is currently unavailable; check your internet connection and try again."
        }
        else -> fallback
    }

    private fun mapAuthError(errorCode: String, language: AppLanguage): String = when (errorCode) {
        "ERROR_OPERATION_NOT_ALLOWED" -> when (language) {
            AppLanguage.ARABIC -> "طريقة تسجيل الدخول هذه غير مفعّلة في إعدادات المشروع حالياً."
            AppLanguage.FRENCH -> "Cette méthode de connexion n'est pas activée actuellement."
            AppLanguage.SPANISH -> "Este método de inicio de sesión no está habilitado actualmente."
            AppLanguage.GERMAN -> "Diese Anmeldemethode ist derzeit nicht aktiviert."
            AppLanguage.TURKISH -> "Bu giriş yöntemi şu anda etkin değil."
            AppLanguage.ENGLISH -> "This sign-in method is not enabled right now."
        }
        "ERROR_INVALID_CREDENTIAL",
        "ERROR_WRONG_PASSWORD",
        "ERROR_USER_NOT_FOUND" -> when (language) {
            AppLanguage.ARABIC -> "البريد الإلكتروني أو كلمة المرور غير صحيحة."
            AppLanguage.FRENCH -> "Adresse e-mail ou mot de passe incorrect."
            AppLanguage.SPANISH -> "Correo electrónico o contraseña incorrectos."
            AppLanguage.GERMAN -> "E-Mail-Adresse oder Passwort ist falsch."
            AppLanguage.TURKISH -> "E-posta veya şifre hatalı."
            AppLanguage.ENGLISH -> "Incorrect email or password."
        }
        "ERROR_INVALID_EMAIL" -> when (language) {
            AppLanguage.ARABIC -> "صيغة البريد الإلكتروني غير صحيحة."
            AppLanguage.FRENCH -> "Format d'adresse e-mail invalide."
            AppLanguage.SPANISH -> "Formato de correo electrónico inválido."
            AppLanguage.GERMAN -> "Ungültiges E-Mail-Format."
            AppLanguage.TURKISH -> "Geçersiz e-posta biçimi."
            AppLanguage.ENGLISH -> "Invalid email format."
        }
        "ERROR_EMAIL_ALREADY_IN_USE" -> when (language) {
            AppLanguage.ARABIC -> "هذا البريد مسجل مسبقاً. انتقل إلى تسجيل الدخول."
            AppLanguage.FRENCH -> "Cette adresse e-mail est déjà enregistrée. Veuillez vous connecter."
            AppLanguage.SPANISH -> "Este correo ya está registrado. Inicia sesión en su lugar."
            AppLanguage.GERMAN -> "Diese E-Mail-Adresse ist bereits registriert. Bitte melde dich an."
            AppLanguage.TURKISH -> "Bu e-posta zaten kayıtlı. Lütfen giriş yapın."
            AppLanguage.ENGLISH -> "This email is already registered. Please sign in instead."
        }
        "ERROR_WEAK_PASSWORD" -> when (language) {
            AppLanguage.ARABIC -> "كلمة المرور ضعيفة؛ استخدم 6 أحرف على الأقل."
            AppLanguage.FRENCH -> "Mot de passe trop faible ; utilisez au moins 6 caractères."
            AppLanguage.SPANISH -> "Contraseña demasiado débil; usa al menos 6 caracteres."
            AppLanguage.GERMAN -> "Das Passwort ist zu schwach; verwende mindestens 6 Zeichen."
            AppLanguage.TURKISH -> "Şifre çok zayıf; en az 6 karakter kullanın."
            AppLanguage.ENGLISH -> "Password is too weak; use at least 6 characters."
        }
        "ERROR_USER_DISABLED" -> when (language) {
            AppLanguage.ARABIC -> "تم تعطيل هذا الحساب."
            AppLanguage.FRENCH -> "Ce compte a été désactivé."
            AppLanguage.SPANISH -> "Esta cuenta ha sido deshabilitada."
            AppLanguage.GERMAN -> "Dieses Konto wurde deaktiviert."
            AppLanguage.TURKISH -> "Bu hesap devre dışı bırakıldı."
            AppLanguage.ENGLISH -> "This account has been disabled."
        }
        "ERROR_TOO_MANY_REQUESTS" -> when (language) {
            AppLanguage.ARABIC -> "تم تجاوز عدد المحاولات المسموح به؛ انتظر قليلاً ثم أعد المحاولة."
            AppLanguage.FRENCH -> "Trop de tentatives ; veuillez patienter avant de réessayer."
            AppLanguage.SPANISH -> "Demasiados intentos; espera un momento e inténtalo de nuevo."
            AppLanguage.GERMAN -> "Zu viele Versuche; bitte warte kurz und versuche es erneut."
            AppLanguage.TURKISH -> "Çok fazla deneme yapıldı; lütfen biraz bekleyip tekrar deneyin."
            AppLanguage.ENGLISH -> "Too many attempts; please wait a moment and try again."
        }
        "ERROR_USER_TOKEN_EXPIRED",
        "ERROR_INVALID_USER_TOKEN",
        "ERROR_SESSION_COOKIE_EXPIRED" -> when (language) {
            AppLanguage.ARABIC -> "انتهت جلسة الدخول؛ أعد تسجيل الدخول بالبريد الإلكتروني."
            AppLanguage.FRENCH -> "La session a expiré ; veuillez vous reconnecter."
            AppLanguage.SPANISH -> "La sesión expiró; vuelve a iniciar sesión."
            AppLanguage.GERMAN -> "Anmeldesitzung abgelaufen; bitte melde dich erneut an."
            AppLanguage.TURKISH -> "Giriş oturumu sona erdi; lütfen tekrar giriş yapın."
            AppLanguage.ENGLISH -> "Sign-in session expired; please log in again."
        }
        "ERROR_NETWORK_REQUEST_FAILED" -> when (language) {
            AppLanguage.ARABIC -> "الخادم غير متاح حالياً؛ تعذر الوصول إلى خدمة المصادقة."
            AppLanguage.FRENCH -> "Impossible de joindre le service d'authentification ; vérifiez votre connexion."
            AppLanguage.SPANISH -> "No se pudo conectar con el servicio de autenticación ahora."
            AppLanguage.GERMAN -> "Der Authentifizierungsdienst ist derzeit nicht erreichbar."
            AppLanguage.TURKISH -> "Kimlik doğrulama hizmetine şu anda ulaşılamıyor."
            AppLanguage.ENGLISH -> "Unable to reach the authentication service right now."
        }
        else -> when (language) {
            AppLanguage.ARABIC -> "تعذر التحقق من جلسة الدخول عبر الخادم؛ حاول مجدداً."
            AppLanguage.FRENCH -> "Impossible de vérifier votre session ; veuillez réessayer."
            AppLanguage.SPANISH -> "No se pudo verificar tu sesión; inténtalo de nuevo."
            AppLanguage.GERMAN -> "Deine Sitzung konnte nicht überprüft werden; bitte erneut versuchen."
            AppLanguage.TURKISH -> "Oturumunuz doğrulanamadı; lütfen tekrar deneyin."
            AppLanguage.ENGLISH -> "Could not verify your session; please try again."
        }
    }

    private fun missingCertHashMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> "تعذر التحقق من توقيع التطبيق لتسجيل الدخول السحابي؛ تحقق من إعدادات الحساب ثم أعد المحاولة."
        AppLanguage.FRENCH -> "Impossible de vérifier la signature de l'application pour la connexion ; vérifiez la configuration et réessayez."
        AppLanguage.SPANISH -> "No se pudo verificar la firma de la aplicación para iniciar sesión; revisa la configuración e inténtalo de nuevo."
        AppLanguage.GERMAN -> "Die App-Signatur konnte für die Anmeldung nicht überprüft werden; bitte überprüfe die Einstellungen."
        AppLanguage.TURKISH -> "Giriş için uygulama imzası doğrulanamadı; ayarları kontrol edip tekrar deneyin."
        AppLanguage.ENGLISH -> "Unable to verify app signature for cloud sign-in; check configuration and try again."
    }

    private fun networkUnavailableMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> "الخادم غير متاح حالياً؛ تعذر الاتصال بالشبكة أو الوصول إلى الخادم."
        AppLanguage.FRENCH -> "Serveur indisponible ; impossible de se connecter au réseau."
        AppLanguage.SPANISH -> "Servidor no disponible; no se pudo conectar con la red."
        AppLanguage.GERMAN -> "Server nicht erreichbar; keine Netzwerkverbindung."
        AppLanguage.TURKISH -> "Sunucu kullanılamıyor; ağa bağlanılamadı."
        AppLanguage.ENGLISH -> "Server unavailable; unable to reach the network."
    }

    private fun defaultUnavailableFallback(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> "الخادم غير متاح حالياً؛ يرجى المحاولة لاحقاً."
        AppLanguage.FRENCH -> "Le serveur est momentanément indisponible ; veuillez réessayer plus tard."
        AppLanguage.SPANISH -> "El servidor no está disponible actualmente; inténtalo más tarde."
        AppLanguage.GERMAN -> "Der Server ist derzeit nicht erreichbar; bitte versuche es später erneut."
        AppLanguage.TURKISH -> "Sunucu şu anda kullanılamıyor; lütfen daha sonra tekrar deneyin."
        AppLanguage.ENGLISH -> "Server is currently unavailable; please try again later."
    }

    private fun translateKnownServerMessage(raw: String, language: AppLanguage): String? {
        if (language == AppLanguage.ARABIC) return raw
        val strings = ImiTranslations.get(language)
        return when {
            raw.contains("مكالمات") || raw.contains("البث") || raw.contains("/api/v1") ->
                strings.academyServerErrorFallback
            raw.contains("Cloudinary") || raw.contains("خدمة تخزين الفيديو") -> localizedSimple(
                language,
                en = "Cloud video upload is not configured on the server yet.",
                fr = "Le téléversement vidéo cloud n'est pas encore configuré sur le serveur.",
                es = "La subida de vídeo en la nube aún no está configurada en el servidor.",
                de = "Der Cloud-Video-Upload ist auf dem Server noch nicht eingerichtet.",
                tr = "Bulut video yükleme henüz sunucuda yapılandırılmamış."
            )
            raw.contains("رفع مقاطع Reels") || raw.contains("الصورة الشخصية") ||
                raw.contains("التخزين السحابي") || raw.contains("المرفقات والوسائط") ||
                raw.contains("Storage") ->
                strings.sparkMediaBlockerBody
            raw.contains("البريد") && raw.contains("Gmail") -> strings.authGmailOnlyError
            raw.contains("الجلسات المجهولة") || raw.contains("جلسة") ||
                raw.contains("Firebase غير مهيأ") ->
                mapFirestoreError(
                    FirebaseFirestoreException.Code.UNAUTHENTICATED,
                    language,
                    strings.academyServerErrorFallback
                )
            raw.contains("لا يمكن إرسال رسالة فارغة") -> localizedSimple(
                language,
                en = "Cannot send an empty message.",
                fr = "Impossible d'envoyer un message vide.",
                es = "No se puede enviar un mensaje vacío.",
                de = "Eine leere Nachricht kann nicht gesendet werden.",
                tr = "Boş mesaj gönderilemez."
            )
            raw.contains("الرسالة طويلة جداً") -> localizedSimple(
                language,
                en = "Message is too long (maximum 1000 characters).",
                fr = "Le message est trop long (1000 caractères maximum).",
                es = "El mensaje es demasiado largo (máximo 1000 caracteres).",
                de = "Nachricht zu lang (maximal 1000 Zeichen).",
                tr = "Mesaj çok uzun (en fazla 1000 karakter)."
            )
            raw.contains("نص الحالة") -> strings.statusWriteFirstError
            raw.contains("الاسم الظاهر") -> localizedSimple(
                language,
                en = "Display name must be between 2 and 60 characters.",
                fr = "Le nom affiché doit comporter entre 2 et 60 caractères.",
                es = "El nombre visible debe tener entre 2 y 60 caracteres.",
                de = "Der Anzeigename muss zwischen 2 und 60 Zeichen lang sein.",
                tr = "Görünen ad 2 ile 60 karakter arasında olmalıdır."
            )
            raw.contains("اكتب DELETE") -> localizedSimple(
                language,
                en = "Type DELETE in uppercase to confirm account deletion.",
                fr = "Tapez DELETE en majuscules pour confirmer la suppression.",
                es = "Escribe DELETE en mayúsculas para confirmar la eliminación.",
                de = "Gib DELETE in Großbuchstaben ein, um zu bestätigen.",
                tr = "Onaylamak için büyük harfle DELETE yazın."
            )
            raw.contains("اكتب PUBLISH") -> localizedSimple(
                language,
                en = "Type PUBLISH in uppercase to confirm.",
                fr = "Tapez PUBLISH en majuscules pour confirmer.",
                es = "Escribe PUBLISH en mayúsculas para confirmar.",
                de = "Gib PUBLISH in Großbuchstaben zur Bestätigung ein.",
                tr = "Onaylamak için büyük harfle PUBLISH yazın."
            )
            raw.contains("اسم المجموعة") -> localizedSimple(
                language,
                en = "Enter a group name of at least 2 characters.",
                fr = "Saisissez un nom de groupe d'au moins 2 caractères.",
                es = "Introduce un nombre de grupo de al menos 2 caracteres.",
                de = "Gib einen Gruppennamen mit mindestens 2 Zeichen ein.",
                tr = "En az 2 karakterli bir grup adı girin."
            )
            raw.contains("مشاركين اثنين") || raw.contains("مشاركاً واحداً") -> localizedSimple(
                language,
                en = "Select at least two participants to create a group.",
                fr = "Sélectionnez au moins deux participants pour créer un groupe.",
                es = "Selecciona al menos dos participantes para crear un grupo.",
                de = "Wähle mindestens zwei Teilnehmer für eine Gruppe aus.",
                tr = "Grup oluşturmak için en az iki katılımcı seçin."
            )
            raw.contains("اتفاقية المحتوى") || raw.contains("القاصرين") ->
                "${strings.academyContentAgreementLabel} • ${strings.academyChildSafetyAgreementLabel}"
            raw.contains("النبذة المهنية") -> localizedSimple(
                language,
                en = "Professional bio must be between 30 and 1200 characters.",
                fr = "La biographie professionnelle doit contenir entre 30 et 1200 caractères.",
                es = "La biografía profesional debe tener entre 30 y 1200 caracteres.",
                de = "Die Biografie muss zwischen 30 und 1200 Zeichen lang sein.",
                tr = "Mesleki biyografi 30 ile 1200 karakter arasında olmalıdır."
            )
            raw.contains("اختر مستوى") -> localizedSimple(
                language,
                en = "Select at least one academic level and subject.",
                fr = "Sélectionnez au moins un niveau et une matière.",
                es = "Selecciona al menos un nivel y una asignatura.",
                de = "Wähle mindestens eine Klassenstufe und ein Fach aus.",
                tr = "En az bir eğitim seviyesi ve ders seçin."
            )
            raw.contains("غير صالح") || raw.contains("الآخر") -> localizedSimple(
                language,
                en = "Invalid identifier or target account.",
                fr = "Identifiant ou compte cible invalide.",
                es = "Identificador o cuenta de destino no válido.",
                de = "Ungültige Kennung oder ungültiges Zielkonto.",
                tr = "Geçersiz kimlik veya hedef hesap."
            )
            raw.contains("طلب") || raw.contains("انتظر") || raw.contains("HTTP 429") -> localizedSimple(
                language,
                en = "Too many requests; please wait a moment and try again.",
                fr = "Trop de requêtes ; veuillez patienter un instant.",
                es = "Demasiadas solicitudes; espera un momento e inténtalo de nuevo.",
                de = "Zu viele Anfragen; bitte warte einen Moment.",
                tr = "Çok fazla istek gönderildi; lütfen biraz bekleyin."
            )
            raw.contains("صلاحية") || raw.contains("HTTP 403") ->
                mapFirestoreError(
                    FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    language,
                    strings.academyServerErrorFallback
                )
            raw.contains("الشبكة") || raw.contains("غير متاح") -> networkUnavailableMessage(language)
            else -> null
        }
    }

    private fun localizedSimple(
        language: AppLanguage,
        en: String,
        fr: String,
        es: String,
        de: String,
        tr: String
    ): String = when (language) {
        AppLanguage.FRENCH -> fr
        AppLanguage.SPANISH -> es
        AppLanguage.GERMAN -> de
        AppLanguage.TURKISH -> tr
        else -> en
    }
}
