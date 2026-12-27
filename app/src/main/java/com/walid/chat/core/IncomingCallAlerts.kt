package com.walid.chat.core

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.ListenerRegistration
import com.walid.chat.MainActivity
import com.walid.chat.R

/** One audible alert per call, shared by Firestore and push delivery. */
internal object IncomingCallAlerts {
    const val RING_LIMIT_MS = 45_000L
    private val closed = linkedMapOf<String, Long>()
    private val watches = mutableMapOf<String, ListenerRegistration>()
    private val stops = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 16)
    val remoteStops: kotlinx.coroutines.flow.SharedFlow<String> get() = stops

    fun dismissFromOutside(context: Context, callId: String) {
        cancel(context, callId)
        stops.tryEmit(callId)
    }

    fun remainingMillis(sentMs: Long, nowMs: Long): Long =
        if (sentMs <= 0 || sentMs > nowMs) RING_LIMIT_MS
        else (RING_LIMIT_MS - (nowMs - sentMs)).coerceAtLeast(0)

    fun shouldDismiss(status: String): Boolean = status in setOf(
        "accepted", "connecting", "connected", "ended", "cancelled", "canceled",
        "missed", "declined", "rejected", "failed"
    )

    @Synchronized
    fun cancel(context: Context, callId: String) {
        // Ignore delivery of a late ringing packet after the stop packet for this call.
        watches.remove(callId)?.remove()
        closed[callId] = SystemClock.elapsedRealtime()
        if (closed.size > 64) closed.remove(closed.keys.first())
        context.getSystemService(NotificationManager::class.java)
            ?.cancel(ImiNotificationHelper.callNotificationId(callId, callId))
    }

    @Synchronized
    fun isClosed(callId: String): Boolean =
        closed[callId]?.let { SystemClock.elapsedRealtime() - it < 2 * RING_LIMIT_MS } == true

    /**
     * An older push sender may never send a stop packet. Follow this one document
     * only while the incoming notification is alive. Android's timeout remains
     * authoritative if the OS stops this process or the network drops.
     */
    @Synchronized
    fun watchWhileRinging(context: Context, callId: String, calleeUid: String, remainingMs: Long) {
        if (callId in watches || isClosed(callId) || !InputSanitizer.isSafeDocumentId(callId)) return
        val app = context.applicationContext
        val registration = runCatching {
            FirestoreProvider.get(app).collection("calls").document(callId)
                .addSnapshotListener { doc, error ->
                    if (error != null || doc == null || doc.metadata.isFromCache) return@addSnapshotListener
                    if (!doc.exists() || doc.getString("calleeUid") != calleeUid ||
                        doc.getString("status") != "ringing"
                    ) dismissFromOutside(app, callId)
                }
        }.getOrNull() ?: return
        watches[callId] = registration
        Handler(Looper.getMainLooper()).postDelayed({
            synchronized(this) {
                if (watches[callId] === registration) dismissFromOutside(app, callId)
            }
        }, remainingMs.coerceIn(1L, RING_LIMIT_MS))
    }

    /** False allows the visible incoming-call screen to provide local feedback without push permission. */
    @Synchronized
    fun show(
        applicationContext: Context, chatId: String, callId: String, callKind: String,
        senderName: String, messageText: String, remainingMs: Long
    ): Boolean {
        if (callId.isBlank() || remainingMs <= 0L || isClosed(callId)) return false
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                applicationContext, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) return false
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        ImiNotificationHelper.createNotificationChannels(applicationContext)
        val notificationId = ImiNotificationHelper.callNotificationId(callId, callId)
        if (manager.activeNotifications.any { it.id == notificationId }) return true
        val strings = ImiTranslations.get(LanguagePreferences.read(applicationContext))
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
            .setTimeoutAfter(remainingMs.coerceAtMost(RING_LIMIT_MS))
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)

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

        val notification = builder.build().apply {
            flags = flags or Notification.FLAG_INSISTENT
        }
        return try {
            manager.notify(notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
