package com.walid.chat.core

import android.content.Context

enum class AppThemeMode(val storageValue: String) {
    LIGHT("light"),
    DARK("dark"),
    SYSTEM("system");

    companion object {
        fun fromStorage(value: String?): AppThemeMode = when (value) {
            DARK.storageValue -> DARK
            SYSTEM.storageValue -> SYSTEM
            else -> LIGHT
        }
    }
}

object ThemePreferences {
    private const val PREFS_NAME = "imi_appearance_prefs"
    private const val KEY_THEME_MODE = "theme_mode"

    fun read(context: Context): AppThemeMode {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppThemeMode.fromStorage(prefs.getString(KEY_THEME_MODE, AppThemeMode.LIGHT.storageValue))
    }

    fun write(context: Context, mode: AppThemeMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.storageValue)
            .apply()
    }
}
