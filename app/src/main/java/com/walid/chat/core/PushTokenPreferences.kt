package com.walid.chat.core

import android.content.Context
import android.content.SharedPreferences

object PushTokenPreferences {
    private const val PREFS_NAME = "imi_push_token_prefs"
    private const val KEY_FCM_TOKEN = "fcm_token"
    private const val KEY_TOKEN_REGISTERED = "fcm_token_registered"
    private const val KEY_BLOCKED_UNTIL = "fcm_blocked_until"
    private const val BLOCK_COOLDOWN_MS = 24L * 60L * 60L * 1000L

    private fun getPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveToken(context: Context, token: String) {
        if (token.isBlank()) return
        val current = getToken(context)
        val isNew = current != token
        getPrefs(context).edit()
            .putString(KEY_FCM_TOKEN, token)
            .putBoolean(KEY_TOKEN_REGISTERED, !isNew && isRegistered(context))
            .remove(KEY_BLOCKED_UNTIL)
            .apply()
    }

    fun getToken(context: Context): String? {
        return getPrefs(context).getString(KEY_FCM_TOKEN, null)
    }

    fun markRegistered(context: Context, registered: Boolean = true) {
        getPrefs(context).edit()
            .putBoolean(KEY_TOKEN_REGISTERED, registered)
            .apply()
    }

    fun isRegistered(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_TOKEN_REGISTERED, false)
    }

    fun markRegistrationQuotaBlocked(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        getPrefs(context).edit()
            .putLong(KEY_BLOCKED_UNTIL, nowMillis + BLOCK_COOLDOWN_MS)
            .apply()
    }

    fun isRegistrationQuotaBlocked(context: Context, nowMillis: Long = System.currentTimeMillis()): Boolean {
        return getPrefs(context).getLong(KEY_BLOCKED_UNTIL, 0L) > nowMillis
    }
}
