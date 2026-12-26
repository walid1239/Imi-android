package com.walid.chat.core

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.google.firebase.auth.FirebaseAuth
import com.walid.chat.data.repository.FirebaseChatRepositoryFactory
import com.walid.chat.webrtc.CallSignalingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext ?: context
        val bootstrap = FirebaseBootstrap.initialize(appContext)
        val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

        if (action == ImiNotificationHelper.ACTION_DECLINE_CALL) {
            val callId = intent.getStringExtra(ImiNotificationHelper.EXTRA_CALL_ID) ?: return
            ImiNotificationHelper.cancelCallNotification(appContext, callId)
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    runCatching {
                        CallSignalingRepository.create(appContext).declineCallFromNotification(callId)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        val chatId = intent.getStringExtra(ImiNotificationHelper.EXTRA_CHAT_ID) ?: return
        val messageId = intent.getStringExtra(ImiNotificationHelper.EXTRA_MESSAGE_ID) ?: ""

        when (action) {
            ImiNotificationHelper.ACTION_MARK_READ -> {
                notificationManager?.cancel(chatId.hashCode())
                if (messageId.isBlank()) return
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        runCatching {
                            val repo = FirebaseChatRepositoryFactory.create(appContext)
                            repo.markConversationRead(chatId, messageId)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ImiNotificationHelper.ACTION_DIRECT_REPLY -> {
                val remoteInput = RemoteInput.getResultsFromIntent(intent)
                val replyText = remoteInput?.getCharSequence(ImiNotificationHelper.KEY_TEXT_REPLY)?.toString()?.trim()
                if (!replyText.isNullOrBlank()) {
                    val currentUser = bootstrap.auth?.currentUser
                        ?: runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
                    val uid = currentUser?.takeIf { !it.isAnonymous }?.uid
                    if (uid.isNullOrBlank()) {
                        android.util.Log.w("NotificationReply", "Kept notification because no authenticated user is active")
                        return
                    }
                    val convType = intent.getStringExtra(ImiNotificationHelper.EXTRA_CONVERSATION_TYPE)
                        .orEmpty().trim().lowercase()
                    val wireText = resolveEncryptedReplyWireText(
                        context = appContext,
                        uid = uid,
                        chatId = chatId,
                        conversationType = convType,
                        replyText = replyText
                    )
                    if (wireText.isNullOrBlank()) {
                        android.util.Log.w("NotificationReply", "Blocked unencrypted notification reply because active E2EE key is unavailable")
                        return
                    }
                    val outbox = ChatOutboxManager.getInstance(appContext)
                    val enqueued = runCatching {
                        outbox.enqueue(
                            chatId = chatId,
                            senderUid = uid,
                            text = wireText
                        )
                    }.isSuccess
                    if (enqueued) {
                        notificationManager?.cancel(chatId.hashCode())
                        OutboxSyncWorker.enqueueSync(appContext)
                    } else {
                        android.util.Log.e("NotificationReply", "Failed to persist direct reply to outbox; keeping notification")
                    }
                }
            }
        }
    }

    internal companion object {
        internal fun resolveEncryptedReplyWireText(
            context: Context,
            uid: String,
            chatId: String,
            conversationType: String,
            replyText: String
        ): String? {
            val normalizedType = conversationType.trim().lowercase()
            val isExplicitGroup = normalizedType == "group" || chatId.startsWith("group_")
            if (isExplicitGroup) {
                val latestGroup = com.walid.chat.core.crypto.ImiE2eeEngine.getLatestGroupKey(context, uid, chatId)
                    ?: return null
                return runCatching {
                    com.walid.chat.core.crypto.ImiE2eeEngine.encryptGroupMessage(
                        groupKey = latestGroup.second,
                        chatId = chatId,
                        epoch = latestGroup.first,
                        plaintext = replyText
                    )
                }.getOrNull()
            }

            val peerPub = com.walid.chat.core.crypto.ImiE2eeEngine.getPeerPublicKey(context, uid, chatId)
            if (!peerPub.isNullOrBlank()) {
                val myPair = com.walid.chat.core.crypto.ImiE2eeEngine.getOrCreateIdentityKeyPair(context, uid)
                return runCatching {
                    com.walid.chat.core.crypto.ImiE2eeEngine.encryptPairwise(
                        myPrivateKey = myPair.privateKey,
                        peerPubBase64 = peerPub,
                        plaintext = replyText,
                        contextId = chatId
                    )
                }.getOrNull()
            }

            // Fallback when conversationType extra was omitted on a server-generated group ID
            if (normalizedType.isBlank()) {
                val latestGroup = com.walid.chat.core.crypto.ImiE2eeEngine.getLatestGroupKey(context, uid, chatId)
                if (latestGroup != null) {
                    return runCatching {
                        com.walid.chat.core.crypto.ImiE2eeEngine.encryptGroupMessage(
                            groupKey = latestGroup.second,
                            chatId = chatId,
                            epoch = latestGroup.first,
                            plaintext = replyText
                        )
                    }.getOrNull()
                }
            }
            return null
        }
    }
}
