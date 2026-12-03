package com.walid.chat.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PushTokenPreferencesTest {
    @Test
    fun registrationIsBoundToTheUidThatRegisteredTheToken() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("imi_push_token_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        PushTokenPreferences.saveToken(context, "fcm-token-abcdefghijklmnopqrstuvwxyz0123456789")
        PushTokenPreferences.markRegistered(context, true, "uid-a")

        assertTrue(PushTokenPreferences.isRegisteredFor(context, "uid-a"))
        assertFalse(PushTokenPreferences.isRegisteredFor(context, "uid-b"))

        PushTokenPreferences.saveToken(context, "fcm-token-replaced-abcdefghijklmnopqrstuvwxyz0123456789")
        assertFalse(PushTokenPreferences.isRegisteredFor(context, "uid-a"))
        assertFalse(PushTokenPreferences.isRegisteredFor(context, "uid-b"))
    }

    @Test
    fun clearTokenRemovesCachedRegistrationAndUid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PushTokenPreferences.saveToken(context, "fcm-token-abcdefghijklmnopqrstuvwxyz0123456789")
        PushTokenPreferences.markRegistered(context, true, "uid-a")

        PushTokenPreferences.clearToken(context)

        assertTrue(PushTokenPreferences.getToken(context) == null)
        assertFalse(PushTokenPreferences.isRegistered(context))
        assertTrue(PushTokenPreferences.getRegisteredUid(context) == null)
    }
}
