package com.walid.chat.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.AuthCredentialsPreferences
import com.walid.chat.core.ReelComment
import com.walid.chat.core.ReelsCreatorPreferences
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.data.model.ReelItem
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReelsEngagementAndCreatorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("imi_reels_creator_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("imi_reels_engagement_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        AuthCredentialsPreferences.clear(context)
    }

    @Test
    fun creatorPagePreferencesPersistPerUser() {
        assertFalse(ReelsCreatorPreferences.hasCreatorPage(context, "uid_1"))

        ReelsCreatorPreferences.saveCreatorPage(
            context = context,
            uid = "uid_1",
            handle = "@walid_tech",
            bio = "مقاطع تقنية وتعليمية قصيرة"
        )

        assertTrue(ReelsCreatorPreferences.hasCreatorPage(context, "uid_1"))
        assertEquals("@walid_tech", ReelsCreatorPreferences.getCreatorHandle(context, "uid_1"))
        assertEquals("مقاطع تقنية وتعليمية قصيرة", ReelsCreatorPreferences.getCreatorBio(context, "uid_1"))
        assertFalse(ReelsCreatorPreferences.hasCreatorPage(context, "uid_2"))
    }

    @Test
    fun engagementPreferencesPersistViewsLikesAndComments() {
        val reelId = "reel_101"
        assertEquals(0, ReelsEngagementPreferences.getExtraViews(context, reelId))
        assertEquals(1, ReelsEngagementPreferences.recordView(context, reelId))
        assertEquals(2, ReelsEngagementPreferences.recordView(context, reelId))
        assertEquals(2, ReelsEngagementPreferences.getExtraViews(context, reelId))

        val liked = ReelsEngagementPreferences.toggleLike(context, "uid_1", reelId)
        assertTrue(reelId in liked)
        assertTrue(reelId in ReelsEngagementPreferences.getLikedReelIds(context, "uid_1"))

        val unliked = ReelsEngagementPreferences.toggleLike(context, "uid_1", reelId)
        assertFalse(reelId in unliked)

        val updatedComments = ReelsEngagementPreferences.addComment(
            context = context,
            reelId = reelId,
            authorHandle = "walid_creator",
            authorUid = "uid_1",
            text = "مقطع رائع ومفيد جداً!"
        )
        assertEquals(1, updatedComments.size)
        assertEquals("@walid_creator", updatedComments.first().authorHandle)
        assertEquals("مقطع رائع ومفيد جداً!", updatedComments.first().text)
        assertEquals(1, ReelsEngagementPreferences.getComments(context, reelId).size)
    }

    @Test
    fun authCredentialsPreferencesSaveAndReadEmail() {
        AuthCredentialsPreferences.save(context, "walid@imi.app", true)
        assertEquals("walid@imi.app", AuthCredentialsPreferences.getEmail(context))
        assertTrue(AuthCredentialsPreferences.isRemembered(context))
    }

    @Test
    fun createCreatorPageFlowValidatesHandleAndProceedsToUpload() {
        composeRule.setContent {
            IMITheme {
                var showCreatePage by remember { mutableStateOf(true) }
                var showUpload by remember { mutableStateOf(false) }
                var handle by remember { mutableStateOf("") }
                var bio by remember { mutableStateOf("") }
                var error by remember { mutableStateOf<String?>(null) }

                if (showCreatePage) {
                    CreateOrEditCreatorPageDialog(
                        isEditing = false,
                        handleInput = handle,
                        onHandleChange = {
                            handle = it
                            error = null
                        },
                        bioInput = bio,
                        onBioChange = { bio = it },
                        errorMessage = error,
                        onDismiss = { showCreatePage = false },
                        onSubmit = {
                            val normalized = ReelsEngagementPreferences.normalizeHandle(handle)
                            if (normalized.removePrefix("@").length < 3) {
                                error = "يرجى كتابة اسم صفحة لا يقل عن 3 أحرف."
                            } else {
                                ReelsCreatorPreferences.saveCreatorPage(context, "uid_1", normalized, bio)
                                showCreatePage = false
                                showUpload = true
                            }
                        }
                    )
                }

                if (showUpload) {
                    ReelsUploadDialog(
                        creatorHandle = ReelsCreatorPreferences.getCreatorHandle(context, "uid_1"),
                        captionDraft = "",
                        onCaptionChange = {},
                        uploading = false,
                        onEditCreatorPage = {},
                        onPickVideo = {},
                        onDismiss = { showUpload = false }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_create_page_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("reels_creator_handle_input").performTextInput("ab")
        composeRule.onNodeWithTag("reels_create_page_submit").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_creator_error_text").assertIsDisplayed()

        composeRule.onNodeWithTag("reels_creator_handle_input").performTextClearance()
        composeRule.onNodeWithTag("reels_creator_handle_input").performTextInput("walid_academy")
        composeRule.onNodeWithTag("reels_creator_bio_input").performTextInput("قناة تعليمية")
        composeRule.onNodeWithTag("reels_create_page_submit").performClick()
        composeRule.waitForIdle()

        assertTrue(ReelsCreatorPreferences.hasCreatorPage(context, "uid_1"))
        assertEquals("@walid_academy", ReelsCreatorPreferences.getCreatorHandle(context, "uid_1"))
        composeRule.onNodeWithTag("reels_upload_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("النشر باسم: @walid_academy").assertIsDisplayed()
    }

    @Test
    fun interactiveCommentsDialogAddsAndDisplaysNewCommentWithViewsCount() {
        val sampleReel = ReelItem(
            id = "reel_42",
            ownerUid = "owner_9",
            caption = "شرح سريع لأساسيات الفيزياء",
            mediaPath = "reels/owner_9/reel_42.mp4",
            likesCount = 12,
            commentsCount = 1,
            viewsCount = 50
        )

        composeRule.setContent {
            IMITheme {
                var comments by remember { mutableStateOf<List<ReelComment>>(emptyList()) }
                var draft by remember { mutableStateOf("") }

                ReelsCommentsDialog(
                    reel = sampleReel,
                    comments = comments,
                    totalViews = 54,
                    commentDraft = draft,
                    onCommentDraftChange = { draft = it },
                    onSendComment = {
                        comments = ReelsEngagementPreferences.addComment(
                            context = context,
                            reelId = sampleReel.id,
                            authorHandle = "@walid_tech",
                            authorUid = "uid_1",
                            text = draft
                        )
                        draft = ""
                    },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_comments_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("التعليقات (1)").assertIsDisplayed()
        composeRule.onNodeWithText("54 مشاهدة • 12 إعجاب").assertIsDisplayed()

        composeRule.onNodeWithTag("reels_comment_input").performTextInput("شكراً على الشرح المبسط!")
        composeRule.onNodeWithTag("reels_send_comment_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("التعليقات (2)").assertIsDisplayed()
        composeRule.onNodeWithText("@walid_tech").assertIsDisplayed()
        composeRule.onNodeWithText("شكراً على الشرح المبسط!").assertIsDisplayed()
        assertEquals(1, ReelsEngagementPreferences.getComments(context, "reel_42").size)
    }

    @Test
    fun myCreatorPageDialogDisplaysStatsAndActionButtons() {
        var editClicked = false
        var publishClicked = false

        composeRule.setContent {
            IMITheme {
                MyCreatorPageDialog(
                    handle = "@walid_reels",
                    bio = "صانع محتوى IMI",
                    myReelsCount = 3,
                    totalViews = 128,
                    totalLikes = 45,
                    onDismiss = {},
                    onEditPage = { editClicked = true },
                    onPublishReel = { publishClicked = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_my_page_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("@walid_reels").assertIsDisplayed()
        composeRule.onNodeWithText("128").assertIsDisplayed()
        composeRule.onNodeWithText("45").assertIsDisplayed()

        composeRule.onNodeWithTag("reels_my_page_publish_button").performClick()
        composeRule.onNodeWithTag("reels_my_page_edit_button").performClick()
        assertTrue(publishClicked)
        assertTrue(editClicked)
    }

    @Test
    fun reelVideoLoadingOverlayDisplaysSpinnerForStorageResolutionAndBuffering() {
        var resolving by mutableStateOf(true)
        composeRule.setContent {
            IMITheme {
                ReelVideoLoadingOverlay(isResolvingUrl = resolving)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_video_loading_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("reels_video_loading_spinner").assertIsDisplayed()
        composeRule.onNodeWithText("جاري جلب الفيديو من السحابة...").assertIsDisplayed()

        resolving = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("جاري تحميل الفيديو...").assertIsDisplayed()
    }

    @Test
    fun reelVideoErrorOverlayTriggersRetryCallback() {
        var retried = false
        composeRule.setContent {
            IMITheme {
                ReelVideoErrorOverlay(onRetry = { retried = true })
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_video_error_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("reels_video_retry_button").performClick()
        assertTrue(retried)
    }

    @Test
    fun myCreatorPageDialogDisplaysUserVideosAndTriggersActions() {
        var selectedReelId: String? = null
        var deletedReelId: String? = null
        val userReels = listOf(
            ReelItem(
                id = "reel_own_1",
                ownerUid = "uid_1",
                caption = "شرح الدوال العددية",
                mediaPath = "https://res.cloudinary.com/demo/video/upload/sample.mp4",
                status = "pending",
                viewsCount = 24,
                likesCount = 6
            )
        )

        composeRule.setContent {
            IMITheme {
                MyCreatorPageDialog(
                    handle = "@walid_reels",
                    bio = "صانع محتوى IMI",
                    myReelsCount = 1,
                    totalViews = 24,
                    totalLikes = 6,
                    onDismiss = {},
                    onEditPage = {},
                    onPublishReel = {},
                    myReels = userReels,
                    onSelectReel = { selectedReelId = it.id },
                    onDeleteReel = { deletedReelId = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_my_page_videos_list").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("شرح الدوال العددية").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reels_my_page_play_reel_own_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("reels_my_page_delete_reel_own_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("reel_own_1", selectedReelId)
        assertEquals("reel_own_1", deletedReelId)
    }
}

