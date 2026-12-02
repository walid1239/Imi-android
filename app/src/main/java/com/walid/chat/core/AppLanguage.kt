package com.walid.chat.core

import android.content.Context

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
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ARABIC
    }
}

object LanguagePreferences {
    private const val PREFS_NAME = "imi_language_prefs"
    private const val KEY_LANGUAGE = "app_language_code"

    fun read(context: Context): AppLanguage {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val code = prefs.getString(KEY_LANGUAGE, AppLanguage.ARABIC.code)
        return AppLanguage.fromCode(code)
    }

    fun write(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, language.code)
            .apply()
    }
}
