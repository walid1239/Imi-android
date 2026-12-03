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
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val expectedUid = intent.getStringExtra(ImiNotificationHelper.EXTRA_ACCOUNT_UID)
        val activeUid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        if (!isNotificationActionForActiveAccount(expectedUid, activeUid)) return

        if (action == ImiNotificationHelper.ACTION_DECLINE_CALL) {
            val callId = intent.getStringExtra(ImiNotificationHelper.EXTRA_CALL_ID) ?: return
            ImiNotificationHelper.cancelCallNotification(context, callId)
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    runCatching {
                        CallSignalingRepository.create(context).declineCallFromNotification(callId)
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
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        runCatching {
                            val repo = FirebaseChatRepositoryFactory.create(context)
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
                    val uid = FirebaseAuth.getInstance().currentUser?.uid
                    if (!uid.isNullOrBlank()) {
                        val outbox = ChatOutboxManager.getInstance(context)
                        outbox.enqueue(
                            chatId = chatId,
                            senderUid = uid,
                            text = replyText
                        )
                        OutboxSyncWorker.enqueueSync(context)
                    }
                }
            }
        }
    }
}
