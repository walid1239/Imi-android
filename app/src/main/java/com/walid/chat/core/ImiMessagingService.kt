package com.walid.chat.core

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.walid.chat.MainActivity
import com.walid.chat.R

class ImiMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        PushTokenPreferences.saveToken(applicationContext, token)
        FirebaseBootstrap.syncPushTokenToFirestoreIfSignedIn(applicationContext, token)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)

        val data = remoteMessage.data
        val notification = remoteMessage.notification

        val chatId = data["chatId"] ?: data["chat_id"] ?: data["conversationId"].orEmpty()
        val messageId = data["messageId"] ?: data["message_id"].orEmpty()
        val senderUid = data["senderUid"] ?: data["sender_uid"].orEmpty()
        val senderName = data["senderName"] ?: data["sender_name"] ?: notification?.title ?: "مستخدم IMI"
        val messageText = data["text"] ?: data["message"] ?: data["body"] ?: notification?.body ?: "رسالة جديدة"
        val type = data["type"] ?: "message"

        val callId = data["callId"] ?: data["call_id"].orEmpty()
        val callKind = data["callType"] ?: data["kind"] ?: "audio"

        // Suppress notifications if the user is actively viewing this specific chat right now
        if (type != "call" && chatId.isNotBlank() && ActiveChatTracker.isChatActive(chatId)) {
            return
        }

        ImiNotificationHelper.createNotificationChannels(applicationContext)

        when (type) {
            "call" -> showCallNotification(chatId, callId, callKind, senderName, messageText)
            "academy" -> showAcademyNotification(senderName, messageText)
            else -> showChatNotification(chatId, messageId, senderUid, senderName, messageText)
        }
    }

    private fun showChatNotification(
        chatId: String,
        messageId: String,
        senderUid: String,
        senderName: String,
        messageText: String
    ) {
        val notificationId = if (chatId.isNotBlank()) chatId.hashCode() else System.currentTimeMillis().toInt()

        // Content intent (tap opens the app & conversation)
        val contentIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, chatId)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // MessagingStyle with Person
        val userPerson = Person.Builder().setName("أنا").build()
        val senderPerson = Person.Builder()
            .setName(senderName)
            .setKey(senderUid.ifBlank { senderName })
            .build()

        val style = NotificationCompat.MessagingStyle(userPerson)
            .setConversationTitle(if (chatId.startsWith("group_")) senderName else null)
            .addMessage(messageText, System.currentTimeMillis(), senderPerson)

        // Direct Reply Action
        val remoteInput = RemoteInput.Builder(ImiNotificationHelper.KEY_TEXT_REPLY)
            .setLabel("رد...")
            .build()

        val replyIntent = Intent(applicationContext, NotificationActionReceiver::class.java).apply {
            action = ImiNotificationHelper.ACTION_DIRECT_REPLY
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, chatId)
            putExtra(ImiNotificationHelper.EXTRA_MESSAGE_ID, messageId)
            putExtra(ImiNotificationHelper.EXTRA_ACCOUNT_UID, FirebaseAuth.getInstance().currentUser?.uid.orEmpty())
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            notificationId + 1,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "رد",
            replyPendingIntent
        ).addRemoteInput(remoteInput).build()

        // Mark as Read Action
        val markReadIntent = Intent(applicationContext, NotificationActionReceiver::class.java).apply {
            action = ImiNotificationHelper.ACTION_MARK_READ
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, chatId)
            putExtra(ImiNotificationHelper.EXTRA_MESSAGE_ID, messageId)
            putExtra(ImiNotificationHelper.EXTRA_ACCOUNT_UID, FirebaseAuth.getInstance().currentUser?.uid.orEmpty())
        }
        val markReadPendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            notificationId + 2,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val markReadAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_view,
            "قراءة",
            markReadPendingIntent
        ).build()

        val notification = NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setStyle(style)
            .setContentIntent(contentPendingIntent)
            .addAction(replyAction)
            .addAction(markReadAction)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(chatId.ifBlank { "imi_chat_group" })
            .build()

        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(notificationId, notification)
        }
    }

    private fun showCallNotification(
        chatId: String,
        callId: String,
        callKind: String,
        senderName: String,
        messageText: String
    ) {
        val notificationId = ImiNotificationHelper.callNotificationId(callId, chatId.ifBlank { senderName })
        val contentIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, chatId)
            putExtra(ImiNotificationHelper.EXTRA_CALL_ID, callId)
            putExtra(ImiNotificationHelper.EXTRA_ACCOUNT_UID, FirebaseAuth.getInstance().currentUser?.uid.orEmpty())
        }
        val answerPendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(applicationContext, NotificationActionReceiver::class.java).apply {
            action = ImiNotificationHelper.ACTION_DECLINE_CALL
            putExtra(ImiNotificationHelper.EXTRA_CALL_ID, callId)
            putExtra(ImiNotificationHelper.EXTRA_ACCOUNT_UID, FirebaseAuth.getInstance().currentUser?.uid.orEmpty())
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            notificationId + 1,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callerPerson = Person.Builder()
            .setName(senderName.ifBlank { "مستخدم IMI" })
            .build()

        val subtitle = if (callKind == "video") "مكالمة فيديو واردة عبر IMI" else messageText

        val builder = NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_CALLS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(senderName)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_CALLS)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("مكالمة واردة")
                    .setContentText("افتح IMI لعرض تفاصيل المكالمة")
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .build()
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(answerPendingIntent)
            .setTimeoutAfter(45_000L)
            .setAutoCancel(true)

        if (callId.isNotBlank()) {
            runCatching {
                val style = NotificationCompat.CallStyle.forIncomingCall(
                    callerPerson,
                    declinePendingIntent,
                    answerPendingIntent
                ).setIsVideo(callKind == "video")
                builder.setStyle(style)
            }.onFailure {
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "رفض", declinePendingIntent)
                builder.addAction(android.R.drawable.ic_menu_call, "رد", answerPendingIntent)
            }
        }

        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(notificationId, builder.build())
        }
    }

    private fun showAcademyNotification(title: String, messageText: String) {
        val notificationId = System.currentTimeMillis().toInt()
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_ACADEMY)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(messageText)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(notificationId, notification)
        }
    }
}
