package com.walid.chat.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

object ImiNotificationHelper {
    const val CHANNEL_MESSAGES = "imi_messages"
    const val CHANNEL_CALLS = "imi_calls"
    const val CHANNEL_ACADEMY = "imi_academy"

    const val EXTRA_CHAT_ID = "imi_extra_chat_id"
    const val EXTRA_MESSAGE_ID = "imi_extra_message_id"
    const val EXTRA_CALL_ID = "imi_extra_call_id"
    const val EXTRA_ACCOUNT_UID = "imi_extra_account_uid"
    const val KEY_TEXT_REPLY = "imi_key_text_reply"

    const val ACTION_DIRECT_REPLY = "com.walid.chat.action.DIRECT_REPLY"
    const val ACTION_MARK_READ = "com.walid.chat.action.MARK_READ"
    const val ACTION_DECLINE_CALL = "com.walid.chat.action.DECLINE_CALL"

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            val messagesChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                "رسائل IMI",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "إشعارات الرسائل الفورية والمجموعات"
                enableVibration(true)
            }

            val callsChannel = NotificationChannel(
                CHANNEL_CALLS,
                "مكالمات IMI",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "إشعارات المكالمات الواردة"
                enableVibration(true)
            }

            val academyChannel = NotificationChannel(
                CHANNEL_ACADEMY,
                "الأكاديمية والدروس المباشرة",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "إشعارات البث المباشر والدروس الجديدة"
            }

            notificationManager.createNotificationChannels(
                listOf(messagesChannel, callsChannel, academyChannel)
            )
        }
    }

    fun callNotificationId(callId: String, fallbackKey: String): Int {
        val key = callId.ifBlank { fallbackKey }.ifBlank { "imi_incoming_call" }
        return ("call_$key").hashCode()
    }

    fun cancelCallNotification(context: Context, callId: String?) {
        if (callId.isNullOrBlank()) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(callNotificationId(callId, callId))
    }
}


internal fun isNotificationActionForActiveAccount(expectedUid: String?, activeUid: String?): Boolean =
    !expectedUid.isNullOrBlank() && expectedUid == activeUid
