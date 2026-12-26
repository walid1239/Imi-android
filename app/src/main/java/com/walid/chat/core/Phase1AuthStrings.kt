package com.walid.chat.core

/**
 * Localized strings introduced in Phase 1 (Auth, Email Verification, Server-Authoritative
 * Account State, and HMAC Phone Onboarding) across all 6 supported IMI languages.
 */
data class Phase1Copy(
    val confirmPasswordLabel: String,
    val passwordMismatchError: String,
    val passwordTooWeakError: String,
    val verifyEmailTitle: String,
    val verifyEmailBody: String,
    val verifyEmailCheckBtn: String,
    val verifyEmailResendCooldownFormat: String,
    val verifyEmailStillPending: String,
    val verifyEmailSignOutBtn: String,
    val profileLoadingMessage: String,
    val profileLoadErrorMessage: String,
    val retryBtn: String,
    val phoneServiceUnavailableError: String,
    val phoneLinkedUnverifiedBadge: String,
    val accountDisabledError: String,
    val apiVersionOutdatedNotice: String
)

object Phase1AuthStrings {
    fun get(language: AppLanguage): Phase1Copy = when (language) {
        AppLanguage.ARABIC -> Phase1Copy(
            confirmPasswordLabel = "تأكيد كلمة المرور",
            passwordMismatchError = "كلمتا المرور غير متطابقتين.",
            passwordTooWeakError = "استخدم كلمة مرور من 8 أحرف على الأقل تتضمن حرفاً ورقماً.",
            verifyEmailTitle = "تأكيد البريد الإلكتروني",
            verifyEmailBody = "أرسلنا رابط التفعيل إلى بريدك الإلكتروني. افتح الرسالة واضغط الرابط ثم عد هنا واضغط «تحققت من بريدي».",
            verifyEmailCheckBtn = "تحققت من بريدي",
            verifyEmailResendCooldownFormat = "إعادة الإرسال (%d ث)",
            verifyEmailStillPending = "لم يتم تأكيد البريد الإلكتروني بعد. تحقق من البريد الوارد أو الرسائل غير المرغوب فيها ثم أعد المحاولة.",
            verifyEmailSignOutBtn = "استخدام حساب آخر",
            profileLoadingMessage = "جارٍ تحميل بيانات حسابك...",
            profileLoadErrorMessage = "تعذر التحقق من بيانات حسابك حالياً. تحقق من الاتصال ثم أعد المحاولة.",
            retryBtn = "إعادة المحاولة",
            phoneServiceUnavailableError = "خدمة التحقق من رقم الهاتف غير متاحة على الخادم حالياً. لم يتم ربط الرقم؛ حاول لاحقاً.",
            phoneLinkedUnverifiedBadge = "مرتبط (دون إثبات ملكية عبر SMS)",
            accountDisabledError = "تم تعطيل هذا الحساب. تواصل مع الدعم إذا كنت تعتقد أن ذلك خطأ.",
            apiVersionOutdatedNotice = "خادم IMI يحتاج إلى تحديث لدعم جميع مزايا الأمان الجديدة."
        )
        AppLanguage.ENGLISH -> Phase1Copy(
            confirmPasswordLabel = "Confirm password",
            passwordMismatchError = "Passwords do not match.",
            passwordTooWeakError = "Use at least 8 characters with at least one letter and one number.",
            verifyEmailTitle = "Verify your email",
            verifyEmailBody = "We sent a verification link to your email address. Open the message, tap the link, then return here and tap \"I verified my email\".",
            verifyEmailCheckBtn = "I verified my email",
            verifyEmailResendCooldownFormat = "Resend (%ds)",
            verifyEmailStillPending = "Your email is not verified yet. Check your inbox or spam folder and try again.",
            verifyEmailSignOutBtn = "Use another account",
            profileLoadingMessage = "Loading your account profile...",
            profileLoadErrorMessage = "Could not load your account state right now. Check your connection and retry.",
            retryBtn = "Retry",
            phoneServiceUnavailableError = "Phone verification service is currently unavailable on the server. Your number was not linked; please try again later.",
            phoneLinkedUnverifiedBadge = "Linked (not SMS ownership verified)",
            accountDisabledError = "This account has been disabled.",
            apiVersionOutdatedNotice = "The IMI server needs an update to support all new security features."
        )
        AppLanguage.FRENCH -> Phase1Copy(
            confirmPasswordLabel = "Confirmer le mot de passe",
            passwordMismatchError = "Les mots de passe ne correspondent pas.",
            passwordTooWeakError = "Utilisez au moins 8 caractères avec au moins une lettre et un chiffre.",
            verifyEmailTitle = "Vérifiez votre e-mail",
            verifyEmailBody = "Nous avons envoyé un lien de vérification à votre adresse e-mail. Ouvrez le message, cliquez sur le lien, puis revenez appuyer sur « J'ai vérifié mon e-mail ».",
            verifyEmailCheckBtn = "J'ai vérifié mon e-mail",
            verifyEmailResendCooldownFormat = "Renvoyer (%ds)",
            verifyEmailStillPending = "Votre e-mail n'est pas encore vérifié. Vérifiez votre boîte de réception ou les spams.",
            verifyEmailSignOutBtn = "Utiliser un autre compte",
            profileLoadingMessage = "Chargement de votre compte...",
            profileLoadErrorMessage = "Impossible de vérifier l'état du compte pour le moment. Vérifiez votre connexion.",
            retryBtn = "Réessayer",
            phoneServiceUnavailableError = "Le service de vérification du numéro est indisponible sur le serveur. Numéro non associé.",
            phoneLinkedUnverifiedBadge = "Lié (non vérifié par SMS)",
            accountDisabledError = "Ce compte a été désactivé.",
            apiVersionOutdatedNotice = "Le serveur IMI nécessite une mise à jour de sécurité."
        )
        AppLanguage.SPANISH -> Phase1Copy(
            confirmPasswordLabel = "Confirmar contraseña",
            passwordMismatchError = "Las contraseñas no coinciden.",
            passwordTooWeakError = "Usa al menos 8 caracteres con al menos una letra y un número.",
            verifyEmailTitle = "Verifica tu correo",
            verifyEmailBody = "Enviamos un enlace de verificación a tu correo. Ábrelo, pulsa el enlace y vuelve aquí para pulsar «Ya verifiqué mi correo».",
            verifyEmailCheckBtn = "Ya verifiqué mi correo",
            verifyEmailResendCooldownFormat = "Reenviar (%ds)",
            verifyEmailStillPending = "Tu correo aún no está verificado. Revisa tu bandeja de entrada o spam.",
            verifyEmailSignOutBtn = "Usar otra cuenta",
            profileLoadingMessage = "Cargando tu cuenta...",
            profileLoadErrorMessage = "No se pudo verificar el estado de tu cuenta. Revisa tu conexión e inténtalo de nuevo.",
            retryBtn = "Reintentar",
            phoneServiceUnavailableError = "El servicio de verificación de teléfono no está disponible en el servidor. Número no vinculado.",
            phoneLinkedUnverifiedBadge = "Vinculado (sin verificación SMS)",
            accountDisabledError = "Esta cuenta ha sido deshabilitada.",
            apiVersionOutdatedNotice = "El servidor IMI necesita una actualización de seguridad."
        )
        AppLanguage.GERMAN -> Phase1Copy(
            confirmPasswordLabel = "Passwort bestätigen",
            passwordMismatchError = "Die Passwörter stimmen nicht überein.",
            passwordTooWeakError = "Verwende mindestens 8 Zeichen mit mindestens einem Buchstaben und einer Zahl.",
            verifyEmailTitle = "E-Mail bestätigen",
            verifyEmailBody = "Wir haben einen Bestätigungslink an deine E-Mail-Adresse gesendet. Öffne die Nachricht, tippe auf den Link und kehre hierher zurück.",
            verifyEmailCheckBtn = "Ich habe meine E-Mail bestätigt",
            verifyEmailResendCooldownFormat = "Erneut senden (%ds)",
            verifyEmailStillPending = "Deine E-Mail ist noch nicht bestätigt. Prüfe Posteingang oder Spam-Ordner.",
            verifyEmailSignOutBtn = "Anderes Konto verwenden",
            profileLoadingMessage = "Kontodaten werden geladen...",
            profileLoadErrorMessage = "Der Kontostatus konnte nicht geladen werden. Prüfe deine Verbindung.",
            retryBtn = "Erneut versuchen",
            phoneServiceUnavailableError = "Der Telefondienst ist auf dem Server derzeit nicht verfügbar. Nummer wurde nicht verknüpft.",
            phoneLinkedUnverifiedBadge = "Verknüpft (nicht per SMS verifiziert)",
            accountDisabledError = "Dieses Konto wurde deaktiviert.",
            apiVersionOutdatedNotice = "Der IMI-Server benötigt ein Sicherheitsupdate."
        )
        AppLanguage.TURKISH -> Phase1Copy(
            confirmPasswordLabel = "Şifreyi onayla",
            passwordMismatchError = "Şifreler eşleşmiyor.",
            passwordTooWeakError = "En az bir harf ve bir rakam içeren en az 8 karakter kullanın.",
            verifyEmailTitle = "E-postanızı doğrulayın",
            verifyEmailBody = "E-posta adresinize bir doğrulama bağlantısı gönderdik. Mesajı açıp bağlantıya tıklayın, ardından buraya dönüp doğrulama durumunu kontrol edin.",
            verifyEmailCheckBtn = "E-postamı doğruladım",
            verifyEmailResendCooldownFormat = "Tekrar gönder (%ds)",
            verifyEmailStillPending = "E-postanız henüz doğrulanmadı. Gelen kutunuzu veya spam klasörünü kontrol edin.",
            verifyEmailSignOutBtn = "Başka hesap kullan",
            profileLoadingMessage = "Hesap bilgileriniz yükleniyor...",
            profileLoadErrorMessage = "Hesap durumunuz şu anda yüklenemedi. Bağlantınızı kontrol edip tekrar deneyin.",
            retryBtn = "Tekrar dene",
            phoneServiceUnavailableError = "Telefon doğrulama hizmeti şu anda sunucuda kullanılamıyor. Numara bağlanmadı.",
            phoneLinkedUnverifiedBadge = "Bağlı (SMS ile doğrulanmamış)",
            accountDisabledError = "Bu hesap devre dışı bırakıldı.",
            apiVersionOutdatedNotice = "IMI sunucusu güvenlik güncellemesi gerektiriyor."
        )
    }

    /** Password strength rule for new signups (login continues accepting legacy >= 6 chars). */
    fun isStrongEnoughForSignup(password: String): Boolean {
        if (password.length < 8) return false
        val hasLetter = password.any { it.isLetter() }
        val hasDigit = password.any { it.isDigit() }
        return hasLetter && hasDigit
    }
}
