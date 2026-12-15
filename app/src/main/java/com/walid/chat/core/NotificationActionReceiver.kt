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
                    notificationManager?.cancel(chatId.hashCode())
                    val currentUser = bootstrap.auth?.currentUser
                        ?: runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
                    val uid = currentUser?.takeIf { !it.isAnonymous }?.uid
                    if (!uid.isNullOrBlank()) {
                        val wireText = if (!chatId.startsWith("group_")) {
                            val peerPub = com.walid.chat.core.crypto.ImiE2eeEngine.getPeerPublicKey(appContext, uid, chatId)
                            if (!peerPub.isNullOrBlank()) {
                                val myPair = com.walid.chat.core.crypto.ImiE2eeEngine.getOrCreateIdentityKeyPair(appContext, uid)
                                runCatching {
                                    com.walid.chat.core.crypto.ImiE2eeEngine.encryptPairwise(
                                        myPrivateKey = myPair.privateKey,
                                        peerPubBase64 = peerPub,
                                        plaintext = replyText,
                                        contextId = chatId
                                    )
                                }.getOrElse { replyText }
                            } else {
                                replyText
                            }
                        } else {
                            replyText
                        }
                        val outbox = ChatOutboxManager.getInstance(appContext)
                        outbox.enqueue(
                            chatId = chatId,
                            senderUid = uid,
                            text = wireText
                        )
                        OutboxSyncWorker.enqueueSync(appContext)
                    }
                }
            }
        }
    }
}
