package com.walid.chat.core

import android.content.Context

data class PrivacyAndNotificationSettings(
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true,
    val showReadReceipts: Boolean = true,
    val phoneDiscoverable: Boolean = true,
    val pushMessagesEnabled: Boolean = true,
    val pushCallsEnabled: Boolean = true
)

object PrivacyPreferences {
    private const val PREFS_NAME = "imi_privacy_preferences"

    private fun key(uid: String, name: String) = "${uid}_$name"

    fun read(context: Context, uid: String): PrivacyAndNotificationSettings {
        if (uid.isBlank()) return PrivacyAndNotificationSettings()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return PrivacyAndNotificationSettings(
            showOnlineStatus = prefs.getBoolean(key(uid, "online"), true),
            showLastSeen = prefs.getBoolean(key(uid, "last_seen"), true),
            showReadReceipts = prefs.getBoolean(key(uid, "read_receipts"), true),
            phoneDiscoverable = prefs.getBoolean(key(uid, "phone_discoverable"), true),
            pushMessagesEnabled = prefs.getBoolean(key(uid, "push_messages"), true),
            pushCallsEnabled = prefs.getBoolean(key(uid, "push_calls"), true)
        )
    }

    fun save(context: Context, uid: String, settings: PrivacyAndNotificationSettings) {
        if (uid.isBlank()) return
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(key(uid, "online"), settings.showOnlineStatus)
            .putBoolean(key(uid, "last_seen"), settings.showLastSeen)
            .putBoolean(key(uid, "read_receipts"), settings.showReadReceipts)
            .putBoolean(key(uid, "phone_discoverable"), settings.phoneDiscoverable)
            .putBoolean(key(uid, "push_messages"), settings.pushMessagesEnabled)
            .putBoolean(key(uid, "push_calls"), settings.pushCallsEnabled)
            .apply()
    }

    fun clearAll(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
