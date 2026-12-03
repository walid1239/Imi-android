package com.walid.chat.core

import android.content.Context
import android.content.SharedPreferences

object PushTokenPreferences {
    private const val PREFS_NAME = "imi_push_token_prefs"
    private const val KEY_FCM_TOKEN = "fcm_token"
    private const val KEY_TOKEN_REGISTERED = "fcm_token_registered"
    private const val KEY_REGISTERED_UID = "fcm_token_registered_uid"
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
            .apply {
                if (isNew) remove(KEY_REGISTERED_UID)
            }
            .remove(KEY_BLOCKED_UNTIL)
            .apply()
    }

    fun getToken(context: Context): String? {
        return getPrefs(context).getString(KEY_FCM_TOKEN, null)
    }

    fun clearToken(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_FCM_TOKEN)
            .remove(KEY_TOKEN_REGISTERED)
            .remove(KEY_REGISTERED_UID)
            .apply()
    }

    fun markRegistered(context: Context, registered: Boolean = true, uid: String? = null) {
        getPrefs(context).edit().apply {
            putBoolean(KEY_TOKEN_REGISTERED, registered)
            if (registered && !uid.isNullOrBlank()) {
                putString(KEY_REGISTERED_UID, uid)
            } else {
                remove(KEY_REGISTERED_UID)
            }
        }.apply()
    }

    fun getRegisteredUid(context: Context): String? =
        getPrefs(context).getString(KEY_REGISTERED_UID, null)

    fun isRegisteredFor(context: Context, uid: String): Boolean =
        isRegistered(context) && getRegisteredUid(context) == uid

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
