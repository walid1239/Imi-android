package com.walid.chat.core

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.walid.chat.ui.LocalMediaPreviewCard
import com.walid.chat.ui.MediaUploadStatusCard
import com.walid.chat.ui.ReelsUploadDialog
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaValidationAndUploadGuardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun validateMetadataEnforcesSizeMimeConnectivityAndReadability() {
        val validImage = PickedMediaMetadata(
            uriString = "content://media/external/images/media/10",
            displayName = "avatar.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 1_500_000L,
            kind = MediaKind.IMAGE
        )
        assertNull(MediaUploadManager.validateMetadata(validImage, MediaKind.IMAGE, isOnline = true))

        val validVideo = PickedMediaMetadata(
            uriString = "content://media/external/video/media/42",
            displayName = "lesson_clip.mp4",
            mimeType = "video/mp4",
            sizeBytes = 25_000_000L,
            durationMillis = 18_000L,
            kind = MediaKind.VIDEO
        )
        assertNull(MediaUploadManager.validateMetadata(validVideo, MediaKind.VIDEO, isOnline = true))

        val oversizedImage = validImage.copy(sizeBytes = MediaUploadManager.MAX_IMAGE_BYTES + 1L)
        assertEquals(
            MediaValidationError.TOO_LARGE,
            MediaUploadManager.validateMetadata(oversizedImage, MediaKind.IMAGE, isOnline = true)
        )

        val oversizedVideo = validVideo.copy(sizeBytes = MediaUploadManager.MAX_VIDEO_BYTES + 1L)
        assertEquals(
            MediaValidationError.TOO_LARGE,
            MediaUploadManager.validateMetadata(oversizedVideo, MediaKind.VIDEO, isOnline = true)
        )

        val badMime = validImage.copy(mimeType = "application/pdf", displayName = "notes.pdf")
        assertEquals(
            MediaValidationError.INVALID_MIME,
            MediaUploadManager.validateMetadata(badMime, MediaKind.IMAGE, isOnline = true)
        )

        assertEquals(
            MediaValidationError.OFFLINE,
            MediaUploadManager.validateMetadata(validVideo, MediaKind.VIDEO, isOnline = false)
        )

        val unreadable = validImage.copy(uriString = "", sizeBytes = 0L)
        assertEquals(
            MediaValidationError.UNREADABLE_URI,
            MediaUploadManager.validateMetadata(unreadable, MediaKind.IMAGE, isOnline = true)
        )
    }

    @Test
    fun attemptSparkSafeUploadBlocksDirectlyWithSparkExplanationWithoutFakeProgress() = runBlocking {
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)
        val videoMeta = PickedMediaMetadata(
            uriString = "content://media/external/video/media/77",
            displayName = "reel_demo.mp4",
            mimeType = "video/mp4",
            sizeBytes = 4_200_000L,
            durationMillis = 12_000L,
            kind = MediaKind.VIDEO
        )
        val emissions = mutableListOf<MediaUploadUiState>()

        MediaUploadManager.attemptSparkSafeUpload(
            metadata = videoMeta,
            isOnline = true,
            strings = strings,
            stepDelayMs = 0L
        ) { state ->
            emissions += state
        }

        assertEquals(1, emissions.size)
        val blocked = emissions.single() as MediaUploadUiState.BlockedBySpark
        assertEquals(strings.sparkMediaBlockerBody, blocked.reason)
        assertTrue(emissions.none { it is MediaUploadUiState.Uploading || it is MediaUploadUiState.Success })
    }

    @Test
    fun attemptSparkSafeUploadEmitsOfflineErrorWhenDisconnected() = runBlocking {
        val strings = ImiTranslations.get(AppLanguage.FRENCH)
        val imageMeta = PickedMediaMetadata(
            uriString = "content://media/external/images/media/9",
            displayName = "profile.png",
            mimeType = "image/png",
            sizeBytes = 500_000L,
            kind = MediaKind.IMAGE
        )
        val emissions = mutableListOf<MediaUploadUiState>()

        MediaUploadManager.attemptSparkSafeUpload(
            metadata = imageMeta,
            isOnline = false,
            strings = strings,
            stepDelayMs = 0L
        ) { state ->
            emissions += state
        }

        assertEquals(1, emissions.size)
        val err = emissions.first() as MediaUploadUiState.Error
        assertEquals(MediaValidationError.OFFLINE, err.error)
        assertEquals(strings.mediaErrorOffline, err.message)
    }

    @Test
    fun previewAndSparkBlockerCardsRenderInCompose() {
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)
        val imageMeta = PickedMediaMetadata(
            uriString = "content://media/external/images/media/123",
            displayName = "avatar_preview.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 2_097_152L,
            kind = MediaKind.IMAGE
        )
        val blockerState = MediaUploadUiState.BlockedBySpark(
            metadata = imageMeta,
            reason = strings.sparkMediaBlockerBody
        )

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ENGLISH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    LocalMediaPreviewCard(
                        metadata = imageMeta,
                        strings = strings,
                        onClear = {}
                    )
                    MediaUploadStatusCard(
                        state = blockerState,
                        strings = strings
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("media_local_preview_card").assertIsDisplayed()
        composeRule.onNodeWithText("avatar_preview.jpg", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("media_upload_spark_blocker_card").assertIsDisplayed()
        composeRule.onNodeWithText(strings.sparkMediaBlockerTitle).assertIsDisplayed()
    }

    @Test
    fun reelsUploadDialogRendersProgressCardWhileUploading() {
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)
        val videoMeta = PickedMediaMetadata(
            uriString = "content://media/external/video/media/99",
            displayName = "study_reel.mp4",
            mimeType = "video/mp4",
            sizeBytes = 3_145_728L,
            durationMillis = 15_000L,
            kind = MediaKind.VIDEO
        )
        val uploadingState = MediaUploadUiState.Uploading(
            metadata = videoMeta,
            progress = 0.65f
        )

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ENGLISH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    ReelsUploadDialog(
                        creatorHandle = "@teacher_imi",
                        captionDraft = "Calculus tip",
                        onCaptionChange = {},
                        uploading = false,
                        mediaState = uploadingState,
                        onEditCreatorPage = {},
                        onPickVideo = {},
                        onClearVideo = {},
                        onUploadSubmit = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reels_upload_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("media_upload_progress_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("65%", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun mediaUploadRetryButtonTriggersOnErrorAndBlockedBySpark() {
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)
        val imageMeta = PickedMediaMetadata(
            uriString = "content://media/external/images/media/55",
            displayName = "retry_avatar.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 500_000L,
            kind = MediaKind.IMAGE
        )
        var retryClicks = 0

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ENGLISH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    MediaUploadStatusCard(
                        state = MediaUploadUiState.Error(
                            metadata = imageMeta,
                            error = MediaValidationError.OFFLINE,
                            message = strings.mediaErrorOffline
                        ),
                        strings = strings,
                        onRetry = { retryClicks += 1 }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_upload_retry_button").performClick()
        assertEquals(1, retryClicks)
    }

    @Test
    fun reelsUploadDialogTriggersRetryOnBlockedBySpark() {
        val strings = ImiTranslations.get(AppLanguage.FRENCH)
        val videoMeta = PickedMediaMetadata(
            uriString = "content://media/external/video/media/101",
            displayName = "course_clip.mp4",
            mimeType = "video/mp4",
            sizeBytes = 1_024_000L,
            durationMillis = 8_000L,
            kind = MediaKind.VIDEO
        )
        var submitRetried = 0

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.FRENCH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    ReelsUploadDialog(
                        creatorHandle = "@prof_imi",
                        captionDraft = "Leçon",
                        onCaptionChange = {},
                        uploading = false,
                        mediaState = MediaUploadUiState.BlockedBySpark(
                            metadata = videoMeta,
                            reason = strings.sparkMediaBlockerBody
                        ),
                        onEditCreatorPage = {},
                        onPickVideo = {},
                        onClearVideo = {},
                        onUploadSubmit = { submitRetried += 1 },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_upload_spark_blocker_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("media_upload_retry_button").performScrollTo().performClick()
        assertEquals(1, submitRetried)
    }
}
