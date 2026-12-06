package com.walid.chat.core

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class AppLanguage(
    val code: String,
    val nativeName: String,
    val englishName: String,
    val flag: String,
    val isRtl: Boolean
) {
    ARABIC("ar", "العربية", "Arabic", "🇲🇦", true),
    ENGLISH("en", "English", "English", "🇬🇧", false),
    FRENCH("fr", "Français", "French", "🇫🇷", false),
    SPANISH("es", "Español", "Spanish", "🇪🇸", false),
    GERMAN("de", "Deutsch", "German", "🇩🇪", false),
    TURKISH("tr", "Türkçe", "Turkish", "🇹🇷", false);

    companion object {
        fun fromCodeOrNull(code: String?): AppLanguage? =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) }

        fun fromCode(code: String?): AppLanguage =
            fromCodeOrNull(code) ?: ARABIC
    }
}

object LanguagePreferences {
    private const val PREFS_NAME = "imi_language_prefs"
    private const val KEY_LANGUAGE = "app_language_code"
    const val SYSTEM_LANGUAGE_CODE = "system"

    /**
     * Returns the explicit user-chosen language saved from Settings in "حسابي",
     * or null when the app should automatically follow the phone's system language.
     */
    fun readSelection(context: Context): AppLanguage? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LANGUAGE, SYSTEM_LANGUAGE_CODE)?.trim()
        if (raw.isNullOrEmpty() || raw.equals(SYSTEM_LANGUAGE_CODE, ignoreCase = true)) {
            return null
        }
        return AppLanguage.fromCodeOrNull(raw)
    }

    /**
     * Persists an explicit user language choice, or clears to [SYSTEM_LANGUAGE_CODE]
     * when [language] is null so the app follows the phone's system language automatically.
     */
    fun writeSelection(context: Context, language: AppLanguage?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, language?.code ?: SYSTEM_LANGUAGE_CODE)
            .apply()
    }

    /**
     * Maps the active Android device locale (or [Locale.getDefault]) to a supported [AppLanguage].
     */
    fun resolveSystemLanguage(configuration: Configuration? = null): AppLanguage {
        val systemLocale = configuration?.locales
            ?.takeIf { !it.isEmpty }
            ?.get(0)
            ?: Locale.getDefault()
        return when (systemLocale.language.lowercase(Locale.ROOT)) {
            "ar" -> AppLanguage.ARABIC
            "fr" -> AppLanguage.FRENCH
            "es" -> AppLanguage.SPANISH
            "de" -> AppLanguage.GERMAN
            "tr" -> AppLanguage.TURKISH
            "en" -> AppLanguage.ENGLISH
            else -> AppLanguage.ENGLISH
        }
    }

    fun resolveEffective(
        context: Context,
        configuration: Configuration? = context.resources.configuration
    ): AppLanguage = readSelection(context) ?: resolveSystemLanguage(configuration)

    fun read(context: Context): AppLanguage =
        resolveEffective(context, context.resources.configuration)

    fun write(context: Context, language: AppLanguage) {
        writeSelection(context, language)
    }
}
