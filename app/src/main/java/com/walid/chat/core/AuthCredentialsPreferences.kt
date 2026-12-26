package com.walid.chat.core

import android.content.Context

object AuthCredentialsPreferences {
    private const val PREFS_NAME = "imi_auth_credentials_prefs"
    private const val KEY_SAVED_EMAIL = "saved_email"
    private const val KEY_REMEMBER_ME = "remember_me"

    fun getEmail(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SAVED_EMAIL, "").orEmpty()
    }

    fun isRemembered(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_REMEMBER_ME, false)
    }

    fun save(context: Context, email: String, remember: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_SAVED_EMAIL, if (remember) email else "")
            .putBoolean(KEY_REMEMBER_ME, remember)
            .apply()
    }

    fun clear(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
    }
}
