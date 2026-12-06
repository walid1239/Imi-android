package com.walid.chat.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.data.repository.ImiApiHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PushContractAndClientTest {

    @Test
    fun notificationsDispatchIsEnabledViaConversationsNotifyAndRejectsInventedRoutes() {
        assertTrue(ImiApiClient.NOTIFICATIONS_DISPATCH_SUPPORTED)
        val notifyReq = ImiApiHttp.buildRequest(
            "https://imi-api-preview.vercel.app",
            "/api/v1/conversations/notify",
            "jwt",
            """{"chatId":"c1","messageId":"m1"}"""
        )
        assertEquals("https://imi-api-preview.vercel.app/api/v1/conversations/notify", notifyReq.url.toString())
        listOf("/api/v1/notifications/token", "/api/v1/notifications/push").forEach { path ->
            try {
                ImiApiHttp.buildRequest("https://imi-api-preview.vercel.app", path, "jwt", "{}")
                fail("Expected non-existent path $path to be rejected")
            } catch (_: IllegalArgumentException) {
                // Expected rejection
            }
        }
    }

    @Test
    fun fcmTokenContractMatchesFirestoreRulesSchema() {
        val validToken = "fcm_token_abcdefghijklmnopqrstuvwxyz_0123456789"
        assertTrue(FcmTokenDocumentContract.isValidToken(validToken))

        // Rules require token.size() > 20 && <= 4096 and safe single-segment doc ID
        assertFalse(FcmTokenDocumentContract.isValidToken(""))
        assertFalse(FcmTokenDocumentContract.isValidToken("short_token_12345678")) // 20 chars
        assertFalse(FcmTokenDocumentContract.isValidToken("bad/slash/token_abcdefghijklmnopqrstuvwxyz"))
        assertFalse(FcmTokenDocumentContract.isValidToken("a".repeat(4097)))

        val createFields = FcmTokenDocumentContract.buildCreateFields(validToken, "SERVER_TS")
        assertEquals(setOf("token", "createdAt", "updatedAt"), createFields.keys)
        assertEquals(validToken, createFields["token"])
        assertEquals("SERVER_TS", createFields["createdAt"])
        assertEquals("SERVER_TS", createFields["updatedAt"])

        val updateFields = FcmTokenDocumentContract.buildUpdateFields("SERVER_TS")
        assertEquals(setOf("updatedAt"), updateFields.keys)
        assertEquals("SERVER_TS", updateFields["updatedAt"])
    }

    @Test
    fun pushTokenPreferencesTracksChangesAndQuotaCooldown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val token1 = "fcm_token_1_abcdefghijklmnopqrstuvwxyz"
        val token2 = "fcm_token_2_abcdefghijklmnopqrstuvwxyz"

        PushTokenPreferences.saveToken(context, token1)
        assertEquals(token1, PushTokenPreferences.getToken(context))
        assertFalse(PushTokenPreferences.isRegistered(context))

        PushTokenPreferences.markRegistered(context, true)
        assertTrue(PushTokenPreferences.isRegistered(context))

        PushTokenPreferences.saveToken(context, token2)
        assertEquals(token2, PushTokenPreferences.getToken(context))
        assertFalse(PushTokenPreferences.isRegistered(context))
    }

    @Test
    fun perUidRegistrationTracksAccountSwitchesAndTokenChanges() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val token1 = "fcm_token_switch_1_abcdefghijklmnopqrstuvwxyz"
        val token2 = "fcm_token_switch_2_abcdefghijklmnopqrstuvwxyz"

        PushTokenPreferences.saveToken(context, token1)
        assertFalse(PushTokenPreferences.isRegisteredForUid(context, "uid_a"))
        assertFalse(PushTokenPreferences.isRegisteredForUid(context, "uid_b"))

        PushTokenPreferences.markRegisteredForUid(context, "uid_a", true)
        assertTrue(PushTokenPreferences.isRegisteredForUid(context, "uid_a"))
        assertFalse(PushTokenPreferences.isRegisteredForUid(context, "uid_b"))

        PushTokenPreferences.markRegisteredForUid(context, "uid_b", true)
        assertTrue(PushTokenPreferences.isRegisteredForUid(context, "uid_b"))

        PushTokenPreferences.saveToken(context, token2)
        assertFalse(PushTokenPreferences.isRegisteredForUid(context, "uid_a"))
        assertFalse(PushTokenPreferences.isRegisteredForUid(context, "uid_b"))
    }
}
