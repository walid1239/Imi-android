package com.walid.chat.core

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.walid.chat.MainActivity
import com.walid.chat.R
import com.walid.chat.data.repository.FirebaseChatRepositoryFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class ImiMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        PushTokenPreferences.saveToken(applicationContext, token)
        FirebaseBootstrap.syncPushTokenToFirestoreIfSignedIn(applicationContext, token)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val strings = ImiTranslations.get(LanguagePreferences.read(applicationContext))

        val data = remoteMessage.data
        val notification = remoteMessage.notification

        val chatId = data["chatId"] ?: data["chat_id"] ?: data["conversationId"].orEmpty()
        val conversationType = (data["conversationType"] ?: data["conversation_type"]).orEmpty().trim().lowercase()
        val isGroupConversation = conversationType == "group" || chatId.startsWith("group_")
        val messageId = data["messageId"] ?: data["message_id"].orEmpty()
        val senderUid = data["senderUid"] ?: data["sender_uid"].orEmpty()
        val senderName = data["senderName"] ?: data["sender_name"] ?: data["title"] ?: notification?.title ?: strings.notifDefaultSenderName
        val messageText = data["text"] ?: data["message"] ?: data["body"] ?: notification?.body ?: strings.notifDefaultNewMessage
        val type = data["type"] ?: "message"

        val callId = data["callId"] ?: data["call_id"].orEmpty()
        val callKind = data["callType"] ?: data["kind"] ?: "audio"

        if (type != "call" && chatId.isNotBlank() && ActiveChatTracker.isChatActive(chatId)) {
            return
        }

        val bootstrap = runCatching { FirebaseBootstrap.initialize(applicationContext) }.getOrNull()
        val myUid = bootstrap?.auth?.currentUser?.takeIf { !it.isAnonymous }?.uid
        if (myUid.isNullOrBlank()) {
            return
        }
        val targetUid = (data["targetUid"] ?: data["recipientUid"] ?: data["toUid"]).orEmpty().trim()
        if (targetUid.isNotBlank() && targetUid != myUid) {
            return
        }

        val callStatus = (data["status"] ?: data["callStatus"]).orEmpty().lowercase().trim()
        if (type == "call_ended" || (type == "call" && callStatus in setOf("ended", "cancelled", "canceled", "missed", "declined", "rejected"))) {
            if (callId.isNotBlank()) {
                ImiNotificationHelper.cancelCallNotification(applicationContext, callId)
            }
            return
        }
        if (type == "call" && remoteMessage.sentTime > 0L &&
            (System.currentTimeMillis() - remoteMessage.sentTime) > com.walid.chat.webrtc.CallStateMachine.STALE_RING_WINDOW_MS
        ) {
            if (callId.isNotBlank()) {
                ImiNotificationHelper.cancelCallNotification(applicationContext, callId)
            }
            return
        }

        if (type != "call" && type != "call_ended" && messageId.isNotBlank() && isDuplicateMessageId(messageId)) {
            return
        }

        ImiNotificationHelper.createNotificationChannels(applicationContext)

        when (type) {
            "call" -> showCallNotification(strings, chatId, callId, callKind, senderName, messageText)
            "academy" -> showAcademyNotification(senderName, messageText)
            else -> {
                val displayText = com.walid.chat.core.crypto.ImiE2eeEngine.resolveNotificationText(
                    context = applicationContext,
                    uid = myUid,
                    chatId = chatId,
                    rawText = messageText,
                    encryptedPlaceholder = strings.e2eeEncryptedPlaceholder
                ) ?: return

                showChatNotification(
                    strings = strings,
                    chatId = chatId,
                    messageId = messageId,
                    senderUid = senderUid,
                    senderName = senderName,
                    messageText = displayText,
                    isGroupConversation = isGroupConversation
                )
                if (chatId.isNotBlank() && messageId.isNotBlank() && myUid != senderUid) {
                    runCatching {
                        runBlocking(Dispatchers.IO) {
                            withTimeoutOrNull(2_500L) {
                                FirebaseChatRepositoryFactory.create(applicationContext)
                                    .markMessageDelivered(chatId, messageId)
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_DEDUP_IDS = 128
        private val recentMessageIds = LinkedHashSet<String>()

        @Synchronized
        internal fun isDuplicateMessageId(messageId: String): Boolean {
            if (recentMessageIds.contains(messageId)) return true
            recentMessageIds.add(messageId)
            if (recentMessageIds.size > MAX_DEDUP_IDS) {
                val iterator = recentMessageIds.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
            return false
        }
    }

    private fun showChatNotification(
        strings: ImiStrings,
        chatId: String,
        messageId: String,
        senderUid: String,
        senderName: String,
        messageText: String,
        isGroupConversation: Boolean = chatId.startsWith("group_")
    ) {
        val notificationId = if (chatId.isNotBlank()) chatId.hashCode() else System.currentTimeMillis().toInt()
        val conversationTypeExtra = if (isGroupConversation) "group" else "direct"

        val contentIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, chatId)
            putExtra(ImiNotificationHelper.EXTRA_CONVERSATION_TYPE, conversationTypeExtra)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val userPerson = Person.Builder().setName(strings.notifMeName).build()
        val senderPerson = Person.Builder()
            .setName(senderName)
            .setKey(senderUid.ifBlank { senderName })
            .build()

        val style = NotificationCompat.MessagingStyle(userPerson)
            .setConversationTitle(if (isGroupConversation) senderName else null)
            .addMessage(messageText, System.currentTimeMillis(), senderPerson)

        val remoteInput = RemoteInput.Builder(ImiNotificationHelper.KEY_TEXT_REPLY)
            .setLabel(strings.notifReplyHint)
            .build()

        val replyIntent = Intent(applicationContext, NotificationActionReceiver::class.java).apply {
            action = ImiNotificationHelper.ACTION_DIRECT_REPLY
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, chatId)
            putExtra(ImiNotificationHelper.EXTRA_CONVERSATION_TYPE, conversationTypeExtra)
            putExtra(ImiNotificationHelper.EXTRA_MESSAGE_ID, messageId)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            notificationId + 1,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            strings.notifReplyAction,
            replyPendingIntent
        ).addRemoteInput(remoteInput).build()

        val markReadIntent = Intent(applicationContext, NotificationActionReceiver::class.java).apply {
            action = ImiNotificationHelper.ACTION_MARK_READ
            putExtra(ImiNotificationHelper.EXTRA_CHAT_ID, chatId)
            putExtra(ImiNotificationHelper.EXTRA_MESSAGE_ID, messageId)
        }
        val markReadPendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            notificationId + 2,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val markReadAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_view,
            strings.notifMarkReadAction,
            markReadPendingIntent
        ).build()

        val publicNotification = NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(strings.appName)
            .setContentText(strings.notifDefaultNewMessage)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notification = NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setStyle(style)
            .setContentIntent(contentPendingIntent)
            .addAction(replyAction)
            .addAction(markReadAction)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(chatId.ifBlank { "imi_chat_group" })
            .build()

        notifySafely(notificationId, notification)
    }

    private fun showCallNotification(
        strings: ImiStrings,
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
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            notificationId + 1,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callerPerson = Person.Builder()
            .setName(senderName.ifBlank { strings.notifDefaultSenderName })
            .build()

        val subtitle = if (callKind == "video") strings.notifIncomingVideoSubtitle else messageText

        val builder = NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_CALLS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(senderName)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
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
                builder.addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    strings.notifDeclineCallAction,
                    declinePendingIntent
                )
                builder.addAction(
                    android.R.drawable.ic_menu_call,
                    strings.notifReplyAction,
                    answerPendingIntent
                )
            }
        }

        notifySafely(notificationId, builder.build())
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

        notifySafely(notificationId, notification)
    }

    private fun notifySafely(notificationId: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        try {
            NotificationManagerCompat.from(applicationContext).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission revoked or unavailable at delivery time
        }
    }
}
