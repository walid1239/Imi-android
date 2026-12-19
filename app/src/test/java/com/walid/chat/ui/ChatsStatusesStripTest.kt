package com.walid.chat.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.walid.chat.data.model.StatusItem
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatsStatusesStripTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun horizontalStripShowsMyStatusAndFriendGroupsAndHandlesClicks() {
        var myStatusClicked = false
        var addBadgeClicked = false
        var clickedFriendUid: String? = null

        val now = System.currentTimeMillis()
        val own = listOf(
            StatusItem(
                id = "own_1",
                ownerUid = "u_me",
                displayName = "أنت",
                text = "حالتي النشطة الآن",
                expiresAtMillis = now + 10_000_000L
            )
        )
        val friendGroups = listOf(
            FriendStatusGroup(
                ownerUid = "u_friend_1",
                displayName = "أحمد",
                statuses = listOf(
                    StatusItem(
                        id = "st_1",
                        ownerUid = "u_friend_1",
                        displayName = "أحمد",
                        text = "السلام عليكم!",
                        expiresAtMillis = now + 10_000_000L
                    ),
                    StatusItem(
                        id = "st_2",
                        ownerUid = "u_friend_1",
                        displayName = "أحمد",
                        text = "أتعلم البرمجة اليوم",
                        expiresAtMillis = now + 12_000_000L
                    )
                )
            )
        )

        composeRule.setContent {
            IMITheme {
                ChatsStatusesStripContent(
                    ownStatuses = own,
                    friendGroups = friendGroups,
                    onMyStatusClick = { myStatusClicked = true },
                    onAddStatusClick = { addBadgeClicked = true },
                    onFriendGroupClick = { clickedFriendUid = it.ownerUid }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chats_horizontal_statuses_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("chats_my_status_item").assertIsDisplayed()
        composeRule.onNodeWithText("حالتي").assertIsDisplayed()
        composeRule.onNodeWithTag("chats_friend_status_u_friend_1").assertIsDisplayed()
        composeRule.onNodeWithText("أحمد").assertIsDisplayed()

        composeRule.onNodeWithTag("chats_add_status_badge").performClick()
        assertTrue(addBadgeClicked)

        composeRule.onNodeWithTag("chats_my_status_item").performClick()
        assertTrue(myStatusClicked)

        composeRule.onNodeWithTag("chats_friend_status_u_friend_1").performClick()
        assertEquals("u_friend_1", clickedFriendUid)
    }

    @Test
    fun statusStoryViewerNavigatesMultipleStatuses() {
        val now = System.currentTimeMillis()
        val statuses = listOf(
            StatusItem(
                id = "s1",
                ownerUid = "f1",
                displayName = "سارة",
                text = "الحالة الأولى",
                expiresAtMillis = now + 5_000_000L
            ),
            StatusItem(
                id = "s2",
                ownerUid = "f1",
                displayName = "سارة",
                text = "الحالة الثانية",
                expiresAtMillis = now + 8_000_000L
            )
        )

        composeRule.setContent {
            IMITheme {
                StatusStoryViewerDialog(
                    statuses = statuses,
                    isOwn = false,
                    onAddAnother = {},
                    onDeleteStatus = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("status_viewer_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("الحالة الأولى").assertIsDisplayed()

        composeRule.onNodeWithText("التالي").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("الحالة الثانية").assertIsDisplayed()
    }
}
