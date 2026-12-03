package com.walid.chat.core

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirebaseBootstrapTest {

    @Test
    fun initializeCreatesNotificationChannelsAndMatchesGoogleServicesState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val result = FirebaseBootstrap.initialize(context, isDebugBuild = true)

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(notificationManager.getNotificationChannel(ImiNotificationHelper.CHANNEL_MESSAGES))
        assertNotNull(notificationManager.getNotificationChannel(ImiNotificationHelper.CHANNEL_CALLS))
        assertNotNull(notificationManager.getNotificationChannel(ImiNotificationHelper.CHANNEL_ACADEMY))

        val hasGoogleAppId =
            context.resources.getIdentifier("google_app_id", "string", context.packageName) != 0
        if (hasGoogleAppId) {
            assertNotNull(result.firebaseApp)
            assertNotNull(result.auth)
            assertNull(result.setupError)
        } else {
            assertNull(result.firebaseApp)
            assertNull(result.auth)
            assertNull(result.setupError)
        }
    }

    @Test
    fun pushTokenMustBeDetachedBeforeRegisteringAnotherAccount() {
        assertEquals(true, shouldUnregisterPushTokenForAccountSwitch("uid-a", "uid-b"))
        assertEquals(false, shouldUnregisterPushTokenForAccountSwitch("uid-a", "uid-a"))
        assertEquals(false, shouldUnregisterPushTokenForAccountSwitch(null, "uid-b"))
        assertEquals(false, shouldUnregisterPushTokenForAccountSwitch("", "uid-b"))
    }

    @Test
    fun evaluateSessionReturnsSignedOutWhenUserIsNull() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testAppName = "imi-bootstrap-test"
        val app = FirebaseApp.getApps(context).firstOrNull { it.name == testAppName }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-imi-bootstrap")
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("AIzaSyDummyKeyForRobolectricTestOnly")
                    .build(),
                testAppName
            )
        try {
            val firebaseAuth = FirebaseAuth.getInstance(app)
            firebaseAuth.signOut()

            assertEquals(SessionCheckResult.SignedOut, FirebaseBootstrap.evaluateSession(firebaseAuth))
        } finally {
            runCatching { app.delete() }
        }
    }
}
