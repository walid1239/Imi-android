package com.walid.chat.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatOutboxManagerTest {
    @Test
    fun clearingDeletedAccountPreservesOtherAccountsQueuedMessages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = ChatOutboxManager.getInstance(context)
        manager.clearAll()
        manager.enqueue("chat-1", "uid-a", "رسالة أ")
        manager.enqueue("chat-1", "uid-b", "رسالة ب")

        manager.clearForUid("uid-a")

        assertEquals(listOf("uid-b"), manager.getPendingMessages().map { it.senderUid })
        manager.clearAll()
    }
}
