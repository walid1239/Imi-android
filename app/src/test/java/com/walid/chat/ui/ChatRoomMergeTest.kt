package com.walid.chat.ui

import com.google.firebase.Timestamp
import com.walid.chat.data.model.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.Date

class ChatRoomMergeTest {

    @Test
    fun serverMessageEditsOverrideStaleCachedAndOlderMessagesWithoutDuplication() {
        val t1 = Timestamp(Date(1_700_000_001_000L))
        val t2 = Timestamp(Date(1_700_000_002_000L))
        val tEdit = Timestamp(Date(1_700_000_010_000L))

        val older = listOf(
            ChatMessage(
                id = "m1",
                senderUid = "u1",
                type = "text",
                text = "النص القديم",
                createdAt = t1,
                clientMessageId = "c1"
            )
        )
        val pagedRoom = listOf(
            ChatMessage(
                id = "m1",
                senderUid = "u1",
                type = "text",
                text = "النص القديم",
                createdAt = t1,
                clientMessageId = "c1"
            ),
            ChatMessage(
                id = "m2",
                senderUid = "u2",
                type = "text",
                text = "مرحبا",
                createdAt = t2,
                clientMessageId = "c2"
            )
        )
        val liveServer = listOf(
            ChatMessage(
                id = "m1",
                senderUid = "u1",
                type = "text",
                text = "النص المعدل",
                createdAt = t1,
                clientMessageId = "c1",
                editedAt = tEdit
            ),
            ChatMessage(
                id = "m2",
                senderUid = "u2",
                type = "text",
                text = "مرحبا بكم",
                createdAt = t2,
                clientMessageId = "c2",
                editedAt = tEdit
            )
        )

        val merged = mergeChatMessagesForDisplay(
            olderMessages = older,
            pagedSnapshot = pagedRoom,
            serverMessages = liveServer
        )

        assertEquals(2, merged.size)
        assertEquals("النص المعدل", merged[0].text)
        assertNotNull(merged[0].editedAt)
        assertEquals("مرحبا بكم", merged[1].text)
        assertNotNull(merged[1].editedAt)
    }
}
