package com.walid.chat.core

import android.content.Context

/**
 * Manages locally hidden messages ("حذف لدي" - Delete for me).
 * Persisted in SharedPreferences partitioned by the user's UID.
 */
object LocalMessagePreferences {
    private const val PREF_PREFIX = "imi_hidden_messages_"

    private fun getPrefs(context: Context, uid: String) =
        context.getSharedPreferences("$PREF_PREFIX$uid", Context.MODE_PRIVATE)

    fun hideMessage(context: Context, uid: String, messageId: String) {
        if (uid.isBlank() || messageId.isBlank()) return
        val prefs = getPrefs(context, uid)
        val currentSet = prefs.getStringSet("hidden_ids", emptySet()) ?: emptySet()
        prefs.edit()
            .putStringSet("hidden_ids", currentSet + messageId)
            .apply()
    }

    fun isMessageHidden(context: Context, uid: String, messageId: String): Boolean {
        if (uid.isBlank() || messageId.isBlank()) return false
        val prefs = getPrefs(context, uid)
        val currentSet = prefs.getStringSet("hidden_ids", emptySet()) ?: emptySet()
        return messageId in currentSet
    }

    fun getHiddenMessageIds(context: Context, uid: String): Set<String> {
        if (uid.isBlank()) return emptySet()
        val prefs = getPrefs(context, uid)
        return prefs.getStringSet("hidden_ids", emptySet()) ?: emptySet()
    }

    fun clearHiddenMessages(context: Context, uid: String) {
        if (uid.isBlank()) return
        getPrefs(context, uid).edit().clear().apply()
    }
}
