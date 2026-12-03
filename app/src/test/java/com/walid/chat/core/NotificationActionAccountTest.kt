package com.walid.chat.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationActionAccountTest {
    @Test
    fun staleNotificationActionsAreRejectedAfterAccountSwitch() {
        assertTrue(isNotificationActionForActiveAccount("uid-a", "uid-a"))
        assertFalse(isNotificationActionForActiveAccount("uid-a", "uid-b"))
        assertFalse(isNotificationActionForActiveAccount("uid-a", null))
        assertFalse(isNotificationActionForActiveAccount(null, "uid-a"))
        assertFalse(isNotificationActionForActiveAccount("", "uid-a"))
    }
}
