package com.walid.chat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.MessageDeliveryStatus
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatAttachmentRenderingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun unavailableAttachmentsNeverShowEndlessLoadingOrRawStoragePaths() {
        val videoMsg = ChatMessage(
            id = "m_vid",
            senderUid = "u1",
            type = "video",
            text = "chats/c1/clip.mp4",
            mediaPath = "chats/c1/clip.mp4",
            fileName = "lecture.mp4",
            timestamp = "12:10",
            status = MessageDeliveryStatus.SENT
        )
        val imageMsg = ChatMessage(
            id = "m_img",
            senderUid = "u2",
            type = "image",
            text = "",
            mediaPath = "chats/c1/pic.jpg",
            timestamp = "12:11",
            status = MessageDeliveryStatus.SENT
        )
        val audioMsg = ChatMessage(
            id = "m_aud",
            senderUid = "u2",
            type = "audio",
            text = "chats/c1/voice.m4a",
            mediaPath = "chats/c1/voice.m4a",
            timestamp = "12:12",
            status = MessageDeliveryStatus.SENT
        )

        val strings = ImiTranslations.get(AppLanguage.ARABIC)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        ChatMessageBubble(
                            msg = videoMsg,
                            isMine = true,
                            isConsecutive = false,
                            isRead = false,
                            isDelivered = true,
                            downloadedUrl = null,
                            locationPayload = null,
                            isPlayingAudio = false,
                            onLongClick = {},
                            onToggleAudio = {},
                            onPlayVideo = { _, _ -> },
                            onOpenLocation = {},
                            onRetryFailed = {}
                        )
                        ChatMessageBubble(
                            msg = imageMsg,
                            isMine = false,
                            isConsecutive = false,
                            isRead = false,
                            isDelivered = true,
                            downloadedUrl = null,
                            locationPayload = null,
                            isPlayingAudio = false,
                            onLongClick = {},
                            onToggleAudio = {},
                            onPlayVideo = { _, _ -> },
                            onOpenLocation = {},
                            onRetryFailed = {}
                        )
                        ChatMessageBubble(
                            msg = audioMsg,
                            isMine = false,
                            isConsecutive = false,
                            isRead = false,
                            isDelivered = true,
                            downloadedUrl = null,
                            locationPayload = null,
                            isPlayingAudio = false,
                            onLongClick = {},
                            onToggleAudio = {},
                            onPlayVideo = { _, _ -> },
                            onOpenLocation = {},
                            onRetryFailed = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_unavailable_attachment_m_vid", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("chat_unavailable_attachment_m_img", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("chat_unavailable_attachment_m_aud", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(strings.loadingLabel, substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("chats/c1/", substring = true).assertDoesNotExist()
    }

    @Test
    fun resolvedHttpsVideoAttachmentRendersPlayableAction() {
        val videoMsg = ChatMessage(
            id = "m_vid_ok",
            senderUid = "u1",
            type = "video",
            text = "",
            mediaPath = "https://cdn.example.test/lesson.mp4",
            fileName = "lesson.mp4",
            timestamp = "12:15",
            status = MessageDeliveryStatus.SENT
        )
        var playedUrl = ""
        val strings = ImiTranslations.get(AppLanguage.ARABIC)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    ChatMessageBubble(
                        msg = videoMsg,
                        isMine = true,
                        isConsecutive = false,
                        isRead = false,
                        isDelivered = true,
                        downloadedUrl = "https://cdn.example.test/lesson.mp4",
                        locationPayload = null,
                        isPlayingAudio = false,
                        onLongClick = {},
                        onToggleAudio = {},
                        onPlayVideo = { _, url -> playedUrl = url },
                        onOpenLocation = {},
                        onRetryFailed = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_unavailable_attachment_m_vid_ok", useUnmergedTree = true).assertDoesNotExist()
        val node = composeRule.onNodeWithTag("chat_play_video_m_vid_ok")
        node.assertIsDisplayed()
        node.assertHasClickAction()
        node.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("https://cdn.example.test/lesson.mp4", playedUrl)
    }
}
