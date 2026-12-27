package com.walid.chat.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

object ImiNotificationHelper {
    const val CHANNEL_MESSAGES = "imi_messages"
    const val CHANNEL_CALLS = "imi_calls"
    const val CHANNEL_ACTIVE_CALL = "imi_call_in_progress"
    const val CHANNEL_ACADEMY = "imi_academy"

    const val EXTRA_CHAT_ID = "imi_extra_chat_id"
    const val EXTRA_CONVERSATION_TYPE = "imi_extra_conversation_type"
    const val EXTRA_MESSAGE_ID = "imi_extra_message_id"
    const val EXTRA_CALL_ID = "imi_extra_call_id"
    const val KEY_TEXT_REPLY = "imi_key_text_reply"

    const val ACTION_DIRECT_REPLY = "com.walid.chat.action.DIRECT_REPLY"
    const val ACTION_MARK_READ = "com.walid.chat.action.MARK_READ"
    const val ACTION_DECLINE_CALL = "com.walid.chat.action.DECLINE_CALL"

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val strings = ImiTranslations.get(LanguagePreferences.read(context))

            val messagesChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                strings.notifChannelMessagesName,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = strings.notifChannelMessagesDesc
                enableVibration(true)
            }

            val callsChannel = NotificationChannel(
                CHANNEL_CALLS,
                strings.notifChannelCallsName,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = strings.notifChannelCallsDesc
                enableVibration(CallPreferences.read(context).vibrateOnIncoming)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }

            val activeCalls = NotificationChannel(
                CHANNEL_ACTIVE_CALL, strings.callsStatusConnected, NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }

            val academyChannel = NotificationChannel(
                CHANNEL_ACADEMY,
                strings.notifChannelAcademyName,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = strings.notifChannelAcademyDesc
            }

            notificationManager.createNotificationChannels(
                listOf(messagesChannel, callsChannel, activeCalls, academyChannel)
            )
        }
    }

    fun callNotificationId(callId: String, fallbackKey: String): Int {
        val key = callId.ifBlank { fallbackKey }.ifBlank { "imi_incoming_call" }
        return ("call_$key").hashCode()
    }

    fun cancelCallNotification(context: Context, callId: String?) {
        if (callId.isNullOrBlank()) return
        IncomingCallAlerts.cancel(context, callId)
    }
}
