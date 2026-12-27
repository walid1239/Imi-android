package com.walid.chat

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.ImiNotificationHelper
import com.walid.chat.core.IncomingCallAlerts
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35])
class IncomingCallAlertsTest {
    private lateinit var app: Application
    private lateinit var manager: NotificationManager

    @Before fun setup() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager = app.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        ImiNotificationHelper.createNotificationChannels(app)
    }

    private fun show(id: String, kind: String, remaining: Long = 45_000L) =
        IncomingCallAlerts.show(app, "demo-chat", id, kind, "Demo", "Incoming", remaining)

    @Test fun ringtoneUsesCallAudioButTheOngoingServiceIsSilent() {
        val ringing = manager.getNotificationChannel(ImiNotificationHelper.CHANNEL_CALLS)
        val active = manager.getNotificationChannel(ImiNotificationHelper.CHANNEL_ACTIVE_CALL)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, ringing.importance)
        assertEquals(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), ringing.sound)
        assertEquals(AudioAttributes.USAGE_NOTIFICATION_RINGTONE, ringing.audioAttributes.usage)
        assertTrue(ringing.shouldVibrate())
        assertNull(active.sound)
        assertFalse(active.shouldVibrate())
        assertEquals(NotificationManager.IMPORTANCE_LOW, active.importance)
    }

    @Test fun audioAndVideoAreActionableAndDoNotRestartOrRingAfterHangup() {
        for (kind in listOf("audio", "video")) {
            val id = "incoming-$kind"
            assertTrue(show(id, kind, 9_000))
            assertTrue(show(id, kind))
            val active = manager.activeNotifications.single()
            assertEquals(ImiNotificationHelper.callNotificationId(id, id), active.id)
            val notification = active.notification
            assertEquals(Notification.CATEGORY_CALL, notification.category)
            assertEquals(ImiNotificationHelper.CHANNEL_CALLS, notification.channelId)
            assertEquals(9_000L, notification.timeoutAfter)
            assertTrue(notification.flags and Notification.FLAG_INSISTENT != 0)
            assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
            assertTrue(notification.actions.size >= 2)
            assertNotNull(notification.contentIntent)
            IncomingCallAlerts.dismissFromOutside(app, id)
            assertTrue(manager.activeNotifications.isEmpty())
            assertFalse(show(id, kind))
            assertTrue(manager.activeNotifications.isEmpty())
        }
    }

    @Test fun expiryUsesOnlyRemainingTimeAndNeverRingsForOldEvents() {
        assertEquals(45_000L, IncomingCallAlerts.remainingMillis(0, 512_000))
        assertEquals(3_000L, IncomingCallAlerts.remainingMillis(2_000, 44_000))
        assertEquals(0L, IncomingCallAlerts.remainingMillis(10_000, 55_000))
        assertFalse(show("expired", "audio", 0))
        assertFalse(show("", "video"))
        assertTrue(manager.activeNotifications.isEmpty())
        for (status in listOf("ended", "missed", "declined", "cancelled", "accepted", "connected", "failed")) {
            assertTrue(IncomingCallAlerts.shouldDismiss(status))
        }
        assertFalse(IncomingCallAlerts.shouldDismiss("ringing"))
    }

    @Test fun deniedPermissionAndCancellationOfAnotherCallAreHandledSeparately() {
        assertTrue(show("wanted", "video"))
        IncomingCallAlerts.dismissFromOutside(app, "different")
        assertEquals(1, manager.activeNotifications.size)
        ImiNotificationHelper.cancelCallNotification(app, "wanted")
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(show("permission-test", "audio"))
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
