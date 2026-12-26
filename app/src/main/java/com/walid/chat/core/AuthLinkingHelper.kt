package com.walid.chat.core

internal data class PendingAccountLink(
    val providerId: String,
    val providerDisplayName: String,
    val email: String? = null
)

internal object AuthLinkingHelper {
    const val PROVIDER_GOOGLE = "google.com"
    const val PROVIDER_FACEBOOK = "facebook.com"
    const val PROVIDER_PASSWORD = "password"

    private val collisionErrorCodes = setOf(
        "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL",
        "ERROR_EMAIL_ALREADY_IN_USE",
        "ERROR_CREDENTIAL_ALREADY_IN_USE"
    )

    fun isCollisionErrorCode(errorCode: String?): Boolean =
        !errorCode.isNullOrBlank() && errorCode.trim() in collisionErrorCodes

    fun isValidFacebookAccessToken(token: String?): Boolean {
        val clean = token?.trim().orEmpty()
        if (clean.length < 16) return false
        if (clean.any { it.isWhitespace() }) return false
        return true
    }

    fun providerLabel(providerId: String): String = when (providerId) {
        PROVIDER_GOOGLE -> "Google"
        PROVIDER_FACEBOOK -> "Facebook"
        PROVIDER_PASSWORD -> "Email"
        else -> providerId
    }

    fun canSafelyLink(
        signedInEmail: String?,
        pendingEmail: String?,
        signedInProviderIds: Collection<String>,
        pendingProviderId: String
    ): Boolean {
        if (signedInProviderIds.any { it == pendingProviderId }) return false
        val cleanSignedIn = signedInEmail?.trim()?.lowercase().orEmpty()
        val cleanPending = pendingEmail?.trim()?.lowercase().orEmpty()
        if (cleanSignedIn.isNotEmpty() && cleanPending.isNotEmpty() && cleanSignedIn != cleanPending) {
            return false
        }
        return true
    }

    fun linkPromptMessage(language: AppLanguage, pending: PendingAccountLink): String {
        val provider = pending.providerDisplayName
        val emailHint = pending.email?.trim()?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return when (language) {
            AppLanguage.ARABIC ->
                "هذا الحساب$emailHint مسجّل بطريقة دخول أخرى. سجّل الدخول أولاً بطريقتك السابقة لإعادة التحقق، ثم سيتم ربط $provider تلقائياً وبأمان."
            AppLanguage.FRENCH ->
                "Ce compte$emailHint existe déjà avec une autre méthode. Connectez-vous d'abord avec votre méthode précédente pour lier $provider en toute sécurité."
            AppLanguage.SPANISH ->
                "Esta cuenta$emailHint ya existe con otro método. Inicia sesión primero con tu método anterior para vincular $provider de forma segura."
            AppLanguage.GERMAN ->
                "Dieses Konto$emailHint ist bereits mit einer anderen Methode verknüpft. Melde dich zuerst damit an, um $provider sicher zu verknüpfen."
            AppLanguage.TURKISH ->
                "Bu hesap$emailHint başka bir giriş yöntemiyle kayıtlı. $provider hesabını güvenle bağlamak için önce önceki yönteminizle giriş yapın."
            AppLanguage.ENGLISH ->
                "This account$emailHint already exists with another sign-in method. Sign in with your existing method first to securely link $provider."
        }
    }

    fun cancelLinkLabel(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> "إلغاء ربط الحساب"
        AppLanguage.FRENCH -> "Annuler la liaison"
        AppLanguage.SPANISH -> "Cancelar vinculación"
        AppLanguage.GERMAN -> "Verknüpfung abbrechen"
        AppLanguage.TURKISH -> "Bağlamayı iptal et"
        AppLanguage.ENGLISH -> "Cancel account linking"
    }

    fun linkSuccessMessage(language: AppLanguage, providerName: String): String = when (language) {
        AppLanguage.ARABIC -> "تم ربط حساب $providerName بحسابك بنجاح."
        AppLanguage.FRENCH -> "Votre compte $providerName a été lié avec succès."
        AppLanguage.SPANISH -> "Tu cuenta de $providerName se vinculó correctamente."
        AppLanguage.GERMAN -> "Dein $providerName-Konto wurde erfolgreich verknüpft."
        AppLanguage.TURKISH -> "$providerName hesabınız başarıyla bağlandı."
        AppLanguage.ENGLISH -> "Your $providerName account has been linked successfully."
    }

    fun linkFailedMessage(language: AppLanguage, providerName: String): String = when (language) {
        AppLanguage.ARABIC -> "تم تسجيل دخولك بنجاح، لكن تعذر ربط $providerName حالياً. يمكنك المحاولة لاحقاً من الإعدادات."
        AppLanguage.FRENCH -> "Connexion réussie, mais impossible de lier $providerName pour le moment."
        AppLanguage.SPANISH -> "Sesión iniciada, pero no se pudo vincular $providerName ahora."
        AppLanguage.GERMAN -> "Anmeldung erfolgreich, aber $providerName konnte derzeit nicht verknüpft werden."
        AppLanguage.TURKISH -> "Giriş başarılı, ancak $providerName şu anda bağlanamadı."
        AppLanguage.ENGLISH -> "Signed in successfully, but $providerName could not be linked right now."
    }

    fun facebookNoEmailNotice(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> "تم الدخول عبر Facebook بدون مشاركة البريد الإلكتروني. يمكنك إضافة بريد إلكتروني أو ربط Google من الإعدادات."
        AppLanguage.FRENCH -> "Connecté via Facebook sans adresse e-mail partagée. Vous pouvez associer Google dans les paramètres."
        AppLanguage.SPANISH -> "Conectado con Facebook sin correo compartido. Puedes vincular Google en Configuración."
        AppLanguage.GERMAN -> "Mit Facebook ohne geteilte E-Mail-Adresse angemeldet. Du kannst Google in den Einstellungen verknüpfen."
        AppLanguage.TURKISH -> "Facebook ile e-posta paylaşılmadan giriş yapıldı. Ayarlardan Google bağlayabilirsiniz."
        AppLanguage.ENGLISH -> "Signed in with Facebook without a shared email address. You can link Google later in Settings."
    }
}
