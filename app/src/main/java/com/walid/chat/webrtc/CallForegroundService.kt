package com.walid.chat.webrtc

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.walid.chat.MainActivity
import com.walid.chat.R
import com.walid.chat.core.ImiNotificationHelper
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LanguagePreferences
import java.util.concurrent.atomic.AtomicReference

/**
 * Play-policy-compliant Foreground Service (foregroundServiceType="microphone") keeping ongoing
 * audio/video calls alive when the user switches apps or turns the screen off.
 * Only started after RECORD_AUDIO runtime permission has been granted.
 */
class CallForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END_ACTIVE_CALL) {
            activeEndCallCallback.get()?.invoke()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val hasMicPermission = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) {
            stopSelf()
            return START_NOT_STICKY
        }

        val peerName = intent?.getStringExtra(EXTRA_PEER_NAME).orEmpty()
        val isVideo = intent?.getBooleanExtra(EXTRA_IS_VIDEO, false) == true
        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT).orEmpty()

        ImiNotificationHelper.createNotificationChannels(applicationContext)
        val strings = ImiTranslations.get(LanguagePreferences.read(applicationContext))

        val returnIntent = Intent(applicationContext, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val returnPendingIntent = PendingIntent.getActivity(
            applicationContext,
            NOTIFICATION_ID,
            returnIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(applicationContext, CallForegroundService::class.java).apply {
            action = ACTION_END_ACTIVE_CALL
        }
        val endPendingIntent = PendingIntent.getService(
            applicationContext,
            NOTIFICATION_ID + 1,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = peerName.ifBlank { strings.notifDefaultSenderName }
        val subtitle = statusText.ifBlank {
            if (isVideo) strings.callsVideoCallMode else strings.callsVoiceCallMode
        }

        val notification = NotificationCompat.Builder(applicationContext, ImiNotificationHelper.CHANNEL_ACTIVE_CALL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(returnPendingIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                strings.webrtcEndCallBtn,
                endPendingIntent
            )
            .build()

        val hasCameraPermission = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val fgsType = if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    isVideo &&
                    hasCameraPermission
                ) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    fgsType
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    override fun onDestroy() {
        stopForegroundCompat()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 41_902
        const val ACTION_END_ACTIVE_CALL = "com.walid.chat.webrtc.ACTION_END_ACTIVE_CALL"
        private const val EXTRA_PEER_NAME = "extra_peer_name"
        private const val EXTRA_IS_VIDEO = "extra_is_video"
        private const val EXTRA_STATUS_TEXT = "extra_status_text"

        private val activeEndCallCallback = AtomicReference<(() -> Unit)?>(null)

        fun setEndCallHandler(handler: (() -> Unit)?) {
            activeEndCallCallback.set(handler)
        }

        fun startOrUpdate(
            context: Context,
            peerName: String,
            isVideo: Boolean,
            statusText: String
        ) {
            val appCtx = context.applicationContext
            if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val intent = Intent(appCtx, CallForegroundService::class.java).apply {
                putExtra(EXTRA_PEER_NAME, peerName)
                putExtra(EXTRA_IS_VIDEO, isVideo)
                putExtra(EXTRA_STATUS_TEXT, statusText)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, CallForegroundService::class.java))
            }
        }
    }
}
