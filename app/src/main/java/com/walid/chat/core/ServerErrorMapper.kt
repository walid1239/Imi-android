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

    /** Support codes may identify the service and result, never the account or request body. */
    fun ownerSaveMessage(error: Throwable, language: AppLanguage, fallback: String): String {
        val message = toLocalizedMessage(error, language, fallback)
        val dbError = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
        if (dbError != null) return "$message [Firebase ${dbError.code.name}]"
        if (error is ImiApiException && error.statusCode != null) {
            val detail = if (error.isServerUnavailable) defaultUnavailableFallback(language) else message
            return "$detail [IMI HTTP ${error.statusCode}]"
        }
        return message
    }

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

        if (error is ReelUploadDiagnosticException) {
            return ReelUploadDiagnostics.localizedMessage(error.diagnosticCode, language)
        }
        val nestedReelError = generateSequence(error) { it.cause }
            .filterIsInstance<ReelUploadDiagnosticException>()
            .firstOrNull()
        if (nestedReelError != null) {
            return ReelUploadDiagnostics.localizedMessage(nestedReelError.diagnosticCode, language)
        }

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
            val authMsg = authError.message.orEmpty()
            if (authError.errorCode.contains("CERT_HASH", ignoreCase = true) ||
                authMsg.contains("INVALID_CERT_HASH", ignoreCase = true) ||
                authMsg.contains("certificate hash", ignoreCase = true)
            ) {
                return missingCertHashMessage(language)
            }
            if (authMsg.contains("SMS unable to be sent until this region", ignoreCase = true) ||
                authMsg.contains("17006", ignoreCase = true)
            ) {
                return smsRegionDisabledMessage(language)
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
        "ERROR_INVALID_LOGIN_CREDENTIALS",
        "INVALID_LOGIN_CREDENTIALS" -> when (language) {
            AppLanguage.ARABIC -> "البريد الإلكتروني أو كلمة المرور غير صحيحة. تأكد من كلمة المرور، أو جرّب الدخول بـ Google إن أنشأت حسابك به، أو اضغط «نسيت كلمة المرور؟» أو «إنشاء حساب»."
            AppLanguage.FRENCH -> "E-mail ou mot de passe incorrect. Vérifiez votre mot de passe, essayez Google si vous l'avez utilisé, utilisez « Mot de passe oublié ? » ou créez un compte."
            AppLanguage.SPANISH -> "Correo o contraseña incorrectos. Revisa tu contraseña, prueba con Google si lo usaste antes, pulsa «¿Olvidaste tu contraseña?» o crea una cuenta."
            AppLanguage.GERMAN -> "E-Mail oder Passwort falsch. Prüfe dein Passwort, versuche Google (falls genutzt), nutze „Passwort vergessen?“ oder erstelle ein Konto."
            AppLanguage.TURKISH -> "E-posta veya şifre hatalı. Şifrenizi kontrol edin, daha önce kullandıysanız Google ile girin, \"Şifremi unuttum\" seçeneğini kullanın veya hesap oluşturun."
            AppLanguage.ENGLISH -> "Incorrect email or password. Check your password, try Google Sign-In if you used it before, tap \"Forgot password?\" to reset it, or choose Create Account if you are new."
        }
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
        "ERROR_INVALID_VERIFICATION_CODE" -> when (language) {
            AppLanguage.ARABIC -> "رمز التحقق غير صحيح؛ تأكد من الأرقام الستة وأعد المحاولة."
            AppLanguage.FRENCH -> "Code de vérification invalide ; vérifiez les 6 chiffres et réessayez."
            AppLanguage.SPANISH -> "Código de verificación no válido; comprueba los 6 dígitos e inténtalo de nuevo."
            AppLanguage.GERMAN -> "Ungültiger Bestätigungscode; überprüfe die 6 Ziffern und versuche es erneut."
            AppLanguage.TURKISH -> "Doğrulama kodu geçersiz; 6 haneyi kontrol edip tekrar deneyin."
            AppLanguage.ENGLISH -> "Invalid verification code; check the 6 digits and try again."
        }
        "ERROR_SESSION_EXPIRED" -> when (language) {
            AppLanguage.ARABIC -> "انتهت صلاحية رمز التحقق؛ اطلب رمزاً جديداً."
            AppLanguage.FRENCH -> "Le code de vérification a expiré ; demandez un nouveau code."
            AppLanguage.SPANISH -> "El código ha caducado; solicita uno nuevo."
            AppLanguage.GERMAN -> "Der Bestätigungscode ist abgelaufen; fordere einen neuen Code an."
            AppLanguage.TURKISH -> "Doğrulama kodunun süresi doldu; yeni bir kod isteyin."
            AppLanguage.ENGLISH -> "The verification code expired; please request a new one."
        }
        "ERROR_INVALID_PHONE_NUMBER" -> when (language) {
            AppLanguage.ARABIC -> "صيغة رقم الهاتف غير صحيحة؛ أدخل الرقم بالصيغة الدولية مثل +212612345678."
            AppLanguage.FRENCH -> "Format de numéro invalide ; saisissez-le au format international (ex. +212612345678)."
            AppLanguage.SPANISH -> "Formato de teléfono no válido; introdúcelo en formato internacional (ej. +212612345678)."
            AppLanguage.GERMAN -> "Ungültige Telefonnummer; bitte im internationalen Format eingeben (z. B. +212612345678)."
            AppLanguage.TURKISH -> "Geçersiz telefon numarası; uluslararası biçimde girin (ör. +212612345678)."
            AppLanguage.ENGLISH -> "Invalid phone number format; use international format like +212612345678."
        }
        "ERROR_MISSING_CLIENT_IDENTIFIER",
        "ERROR_CAPTCHA_CHECK_FAILED",
        "ERROR_APP_NOT_AUTHORIZED" -> when (language) {
            AppLanguage.ARABIC -> "تعذر التحقق الأمني للتطبيق (بصمة التوقيع أو إعدادات الأمان)؛ تأكد من إضافة SHA-1 وSHA-256 في إعدادات المشروع."
            AppLanguage.FRENCH -> "Échec de la vérification de sécurité de l'application ; vérifiez l'enregistrement des empreintes de signature."
            AppLanguage.SPANISH -> "Error en la verificación de seguridad de la app; comprueba las huellas de firma del proyecto."
            AppLanguage.GERMAN -> "Sicherheitsprüfung der App fehlgeschlagen; prüfe die Signatur-Fingerabdrücke im Projekt."
            AppLanguage.TURKISH -> "Uygulama güvenlik doğrulaması başarısız; proje imza parmak izlerini kontrol edin."
            AppLanguage.ENGLISH -> "App security check failed; verify app signing fingerprints and authentication provider setup."
        }
        "ERROR_CREDENTIAL_ALREADY_IN_USE",
        "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" -> when (language) {
            AppLanguage.ARABIC -> "هذا الرقم أو الحساب مرتبط مسبقاً بحساب آخر؛ سجّل الدخول بذلك الحساب لتفادي تكرار الحسابات."
            AppLanguage.FRENCH -> "Ce numéro ou compte est déjà associé à un autre profil ; connectez-vous avec ce profil existant."
            AppLanguage.SPANISH -> "Este número o cuenta ya está vinculado a otro perfil; inicia sesión con esa cuenta."
            AppLanguage.GERMAN -> "Diese Nummer oder dieses Konto ist bereits verknüpft; melde dich mit dem vorhandenen Konto an."
            AppLanguage.TURKISH -> "Bu numara veya hesap başka bir profile zaten bağlı; mevcut hesabınızla giriş yapın."
            AppLanguage.ENGLISH -> "This phone number or credential is already linked to another account; sign in with that existing account."
        }
        "ERROR_PROVIDER_ALREADY_LINKED" -> when (language) {
            AppLanguage.ARABIC -> "هذا الحساب مرتبط بالفعل بطريقة تسجيل الدخول هذه."
            AppLanguage.FRENCH -> "Ce compte est déjà lié à cette méthode de connexion."
            AppLanguage.SPANISH -> "Esta cuenta ya está vinculada con este método."
            AppLanguage.GERMAN -> "Dieses Konto ist bereits mit dieser Anmeldemethode verknüpft."
            AppLanguage.TURKISH -> "Bu hesap zaten bu giriş yöntemiyle bağlı."
            AppLanguage.ENGLISH -> "This account is already linked to this sign-in method."
        }
        "ERROR_QUOTA_EXCEEDED" -> when (language) {
            AppLanguage.ARABIC -> "تم بلوغ الحد المؤقت للطلبات حالياً؛ انتظر قليلاً ثم أعد المحاولة."
            AppLanguage.FRENCH -> "Quota temporairement atteint ; réessayez plus tard."
            AppLanguage.SPANISH -> "Se alcanzó el límite temporal; inténtalo más tarde."
            AppLanguage.GERMAN -> "Temporäres Kontingent erreicht; bitte später erneut versuchen."
            AppLanguage.TURKISH -> "Geçici kota doldu; lütfen daha sonra tekrar deneyin."
            AppLanguage.ENGLISH -> "Temporary request quota reached; please try again later."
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
        AppLanguage.ARABIC -> "تعذر التحقق من توقيع التطبيق لتسجيل الدخول السحابي؛ تحقق من إعدادات المشروع ثم سجّل الدخول بالبريد الإلكتروني وكلمة المرور."
        AppLanguage.FRENCH -> "Impossible de vérifier la signature de l'application ; vérifiez la configuration puis connectez-vous par e-mail et mot de passe."
        AppLanguage.SPANISH -> "No se pudo verificar la firma de la aplicación; revisa la configuración e inicia sesión con correo y contraseña."
        AppLanguage.GERMAN -> "Die App-Signatur konnte nicht überprüft werden; prüfe die Einstellungen und melde dich per E-Mail und Passwort an."
        AppLanguage.TURKISH -> "Uygulama imzası doğrulanamadı; ayarları kontrol edip e-posta ve şifreyle giriş yapın."
        AppLanguage.ENGLISH -> "Unable to verify app signature for cloud sign-in; check configuration and sign in with email and password."
    }

    private fun smsRegionDisabledMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> "التحقق عبر رسائل SMS غير مفعّل ضمن الخطة المجانية؛ استخدم البريد الإلكتروني وكلمة المرور."
        AppLanguage.FRENCH -> "La vérification par SMS n'est pas activée dans le forfait gratuit ; utilisez votre e-mail et mot de passe."
        AppLanguage.SPANISH -> "La verificación por SMS no está habilitada en el plan gratuito; usa tu correo y contraseña."
        AppLanguage.GERMAN -> "Die SMS-Bestätigung ist im kostenlosen Tarif nicht aktiviert; nutze E-Mail und Passwort."
        AppLanguage.TURKISH -> "SMS doğrulaması ücretsiz planda etkin değil; e-posta ve şifrenizle giriş yapın."
        AppLanguage.ENGLISH -> "SMS verification is not enabled on the free plan; use your email and password."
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
            raw.contains("مكالمات") || raw.contains("/api/v1") ->
                strings.academyServerErrorFallback
            (raw.contains("رقم الهاتف") || raw.contains("هذا الرقم")) && raw.contains("حساب آخر") ->
                strings.phoneAlreadyInUseError
            raw.contains("تغيير رقم الهاتف") -> localizedSimple(
                language,
                en = "Your registered phone number cannot be changed after confirmation.",
                fr = "Votre numéro de téléphone enregistré ne peut pas être modifié après confirmation.",
                es = "Tu número de teléfono registrado no se puede cambiar después de confirmarlo.",
                de = "Deine registrierte Telefonnummer kann nach der Bestätigung nicht geändert werden.",
                tr = "Kayıtlı telefon numaranız onaylandıktan sonra değiştirilemez."
            )
            raw.contains("تأكيد بريدك الإلكتروني") -> localizedSimple(
                language, "Verify your email address first.", "Confirmez d’abord votre adresse e-mail.",
                "Confirma primero tu correo electrónico.", "Bestätige zunächst deine E-Mail-Adresse.",
                "Önce e-posta adresinizi doğrulayın."
            )
            raw.contains("انتهت جلسة الدخول") ->
                mapFirestoreError(FirebaseFirestoreException.Code.UNAUTHENTICATED, language, strings.academyServerErrorFallback)
            raw.contains("تأكيد ربط رقم الهاتف") -> strings.phoneAvailabilityCheckError
            raw.contains("اسم المستخدم") && raw.contains("مستخدم بالفعل") -> localizedSimple(
                language, "That username is already taken.", "Ce nom d’utilisateur est déjà pris.",
                "Este nombre de usuario ya está en uso.", "Dieser Benutzername ist bereits vergeben.",
                "Bu kullanıcı adı zaten alınmış."
            )
            raw.contains("رقم الهاتف") && (raw.contains("غير صالح") || raw.contains("الالتزام")) ->
                strings.phoneOnboardingInvalid
            raw.contains("Cloudinary") || raw.contains("تخزين الفيديو") || raw.contains("مفاتيح") -> localizedSimple(
                language,
                en = "Cloud video upload is not configured on the server yet.",
                fr = "Le téléversement vidéo cloud n'est pas encore configuré sur le serveur.",
                es = "La subida de vídeo en la nube aún no está configurada en el servidor.",
                de = "Der Cloud-Video-Upload ist auf dem Server noch nicht eingerichtet.",
                tr = "Bulut video yükleme henüz sunucuda yapılandırılmamış."
            )
            raw.contains("12 MB") -> localizedSimple(
                language,
                en = "Recording exceeds the 12 MB free-plan direct publish limit.",
                fr = "L'enregistrement dépasse la limite de 12 Mo de l'offre gratuite.",
                es = "La grabación supera el límite de 12 MB del plan gratuito.",
                de = "Die Aufnahme überschreitet das 12-MB-Limit des kostenlosen Tarifs.",
                tr = "Kayıt, ücretsiz planın 12 MB sınırını aşıyor."
            )
            raw.contains("95 MB") || raw.contains("95 ميغابايت") -> localizedSimple(
                language,
                en = "Recording exceeds the 95 MB upload limit.",
                fr = "L'enregistrement dépasse la limite de 95 Mo.",
                es = "La grabación supera el límite de 95 MB.",
                de = "Die Aufnahme überschreitet das Limit von 95 MB.",
                tr = "Kayıt 95 MB yükleme sınırını aşıyor."
            )
            raw.contains("فشل رفع التسجيل") || raw.contains("تعذر رفع") -> localizedSimple(
                language,
                en = "Replay upload failed; please check your connection and try again.",
                fr = "L'envoi de la rediffusion a échoué ; vérifiez votre connexion et réessayez.",
                es = "Error al subir la repetición; comprueba tu conexión e inténtalo de nuevo.",
                de = "Upload der Aufzeichnung fehlgeschlagen; prüfe deine Verbindung und versuche es erneut.",
                tr = "Tekrar yükleme başarısız; bağlantınızı kontrol edip tekrar deneyin."
            )
            raw.contains("ملف التسجيل") || raw.contains("التسجيل المؤقت") -> localizedSimple(
                language,
                en = "Temporary recording file is missing or not ready.",
                fr = "Le fichier d'enregistrement temporaire est manquant ou indisponible.",
                es = "El archivo de grabación temporal falta o no está listo.",
                de = "Die temporäre Aufnahmedatei fehlt oder ist nicht bereit.",
                tr = "Geçici kayıt dosyası eksik veya hazır değil."
            )
            raw.contains("انتهت مهلة الموافقة") -> localizedSimple(
                language,
                en = "Approval window expired and the temporary recording was scheduled for deletion.",
                fr = "Le délai de validation a expiré et l'enregistrement temporaire a été supprimé.",
                es = "El plazo de aprobación expiró y la grabación temporal fue descartada.",
                de = "Die Freigabefrist ist abgelaufen und die temporäre Aufnahme wurde verworfen.",
                tr = "Onay süresi doldu ve geçici kayıt silinmek üzere işaretlendi."
            )
            raw.contains("رفع مقاطع Reels") || raw.contains("الصورة الشخصية") ||
                raw.contains("التخزين السحابي") || raw.contains("المرفقات والوسائط") ||
                raw.contains("Storage") ->
                strings.sparkMediaBlockerBody
            raw.contains("صفحة الأستاذ أولاً") -> localizedSimple(
                language,
                en = "Create your teacher page first before starting a live session.",
                fr = "Créez d'abord votre page professeur avant de démarrer un direct.",
                es = "Crea primero tu página de profesor antes de iniciar un directo.",
                de = "Erstelle zuerst deine Lehrerseite, bevor du einen Live-Kurs startest.",
                tr = "Canlı yayın başlatmadan önce öğretmen sayfanızı oluşturun."
            )
            raw.contains("اسم الأستاذ") -> localizedSimple(
                language,
                en = "Teacher name must be between 2 and 80 characters.",
                fr = "Le nom du professeur doit comporter entre 2 et 80 caractères.",
                es = "El nombre del profesor debe tener entre 2 y 80 caracteres.",
                de = "Der Name der Lehrkraft muss zwischen 2 und 80 Zeichen lang sein.",
                tr = "Öğretmen adı 2 ile 80 karakter arasında olmalıdır."
            )
            raw.contains("مادة صالحة") -> localizedSimple(
                language,
                en = "Select a valid Academy subject.",
                fr = "Sélectionnez une matière valide de l'académie.",
                es = "Selecciona una asignatura válida de la academia.",
                de = "Wähle ein gültiges Akademiefach aus.",
                tr = "Geçerli bir akademi dersi seçin."
            )
            raw.contains("صورة الأستاذ") -> localizedSimple(
                language,
                en = "Teacher photo URL must be a valid HTTPS link.",
                fr = "L'URL de la photo doit être un lien HTTPS valide.",
                es = "La URL de la foto debe ser un enlace HTTPS válido.",
                de = "Die Foto-URL muss ein gültiger HTTPS-Link sein.",
                tr = "Fotoğraf bağlantısı geçerli bir HTTPS adresi olmalıdır."
            )
            raw.contains("بانتظار التوثيق") || raw.contains("توثيق حساب الأستاذ") -> localizedSimple(
                language,
                en = "Your teacher account is awaiting admin verification before going live.",
                fr = "Votre compte professeur est en attente de validation avant de pouvoir diffuser.",
                es = "Tu cuenta de profesor está pendiente de verificación antes de emitir en directo.",
                de = "Dein Lehrerkonto wartet noch auf die Freigabe durch das Team.",
                tr = "Canlı yayın başlatmak için öğretmen hesabınızın onaylanması bekleniyor."
            )
            raw.contains("بث مباشر نشط") || raw.contains("بث نشط") -> localizedSimple(
                language,
                en = "You already have an active live broadcast; end it before starting a new one.",
                fr = "Vous avez déjà un direct actif ; terminez-le avant d'en lancer un nouveau.",
                es = "Ya tienes un directo activo; finalízalo antes de iniciar uno nuevo.",
                de = "Du hast bereits einen aktiven Live-Kurs; beende ihn zuerst.",
                tr = "Zaten aktif bir canlı yayınınız var; yenisini başlatmadan önce onu bitirin."
            )
            raw.contains("عنوان الحصة") -> localizedSimple(
                language,
                en = "Session title must be between 3 and 120 characters.",
                fr = "Le titre de la séance doit comporter entre 3 et 120 caractères.",
                es = "El título de la sesión debe tener entre 3 y 120 caracteres.",
                de = "Der Titel der Sitzung muss zwischen 3 und 120 Zeichen lang sein.",
                tr = "Oturum başlığı 3 ile 120 karakter arasında olmalıdır."
            )
            raw.contains("المسار الدراسي") || raw.contains("الدرس المختار") -> localizedSimple(
                language,
                en = "The selected level, track, or lesson does not match this teacher's subject.",
                fr = "Le niveau, la filière ou la leçon sélectionné ne correspond pas à la matière du professeur.",
                es = "El nivel, rama o lección seleccionado no coincide con la asignatura del profesor.",
                de = "Stufe, Zweig oder Lektion passt nicht zum Fach der Lehrkraft.",
                tr = "Seçilen seviye, alan veya ders öğretmenin dersiyle eşleşmiyor."
            )
            raw.contains("رابط البث") || raw.contains("YouTube") -> localizedSimple(
                language,
                en = "Broadcast link must be a valid HTTPS stream URL.",
                fr = "Le lien de diffusion doit être une adresse HTTPS valide.",
                es = "El enlace de emisión debe ser una URL HTTPS válida.",
                de = "Der Stream-Link muss eine gültige HTTPS-Adresse sein.",
                tr = "Yayın bağlantısı geçerli bir HTTPS adresi olmalıdır."
            )
            raw.contains("جلسة البث غير موجودة") || raw.contains("الحصة المباشرة غير موجودة") ||
                raw.contains("الإعادة غير موجودة") -> localizedSimple(
                language,
                en = "Live session or replay was not found.",
                fr = "La séance en direct ou la rediffusion est introuvable.",
                es = "No se encontró la sesión en directo o la repetición.",
                de = "Die Live-Sitzung oder Aufzeichnung wurde nicht gefunden.",
                tr = "Canlı oturum veya tekrar bulunamadı."
            )
            raw.contains("لست مالك") || raw.contains("المالك فقط") -> localizedSimple(
                language,
                en = "Only the owner of this session can perform this action.",
                fr = "Seul le propriétaire de cette séance peut effectuer cette action.",
                es = "Solo el propietario de esta sesión puede realizar esta acción.",
                de = "Nur der Eigentümer dieser Sitzung kann diese Aktion ausführen.",
                tr = "Bu işlemi yalnızca oturum sahibi gerçekleştirebilir."
            )
            raw.contains("حالته الحالية") || raw.contains("هذه الحالة") || raw.contains("انتقال حالة") ||
                raw.contains("إنهاء البث قبل") || raw.contains("حالة الموافقة") -> localizedSimple(
                language,
                en = "This live session cannot change to the requested state right now.",
                fr = "Cette séance en direct ne peut pas passer à cet état actuellement.",
                es = "Esta sesión en directo no puede cambiar al estado solicitado ahora.",
                de = "Diese Live-Sitzung kann derzeit nicht in den gewünschten Zustand wechseln.",
                tr = "Bu canlı oturum şu anda istenen duruma geçemez."
            )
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
