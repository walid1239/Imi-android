package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.MediaUploadUiState
import com.walid.chat.core.PickedMediaMetadata
import com.walid.chat.core.ReelComment
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.data.model.ReelItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary

@Composable
internal fun CreateOrEditCreatorPageDialog(
    isEditing: Boolean,
    handleInput: String,
    onHandleChange: (String) -> Unit,
    bioInput: String,
    onBioChange: (String) -> Unit,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        modifier = Modifier.testTag("reels_create_page_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = Teal.copy(alpha = 0.14f),
                    shape = CircleShape,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Person, contentDescription = null, tint = Teal, modifier = Modifier.size(20.dp))
                    }
                }
                Text(
                    text = if (isEditing) strings.reelsEditPageTitle else strings.reelsCreatePageTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = handleInput,
                    onValueChange = { onHandleChange(it.take(40)) },
                    label = { Text(strings.reelsHandleLabel) },
                    placeholder = { Text(strings.reelsHandleHint) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reels_creator_handle_input")
                )
                OutlinedTextField(
                    value = bioInput,
                    onValueChange = { onBioChange(it.take(160)) },
                    label = { Text(strings.reelsCreatorBioLabel) },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reels_creator_bio_input")
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = ErrorColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("reels_creator_error_text")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSubmit,
                colors = ButtonDefaults.buttonColors(containerColor = Teal),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("reels_create_page_submit")
            ) {
                Text(
                    text = if (isEditing) strings.reelsEditPageSubmit else strings.reelsCreatePageSubmit,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("reels_create_page_cancel")
            ) {
                Text(strings.cancel, color = TextMuted)
            }
        }
    )
}

@Composable
internal fun MyCreatorPageDialog(
    handle: String,
    bio: String,
    myReelsCount: Int,
    totalViews: Int,
    totalLikes: Int,
    onDismiss: () -> Unit,
    onEditPage: () -> Unit,
    onPublishReel: (() -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val cleanHandle = handle.ifBlank { "@imi_creator" }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        modifier = Modifier.testTag("reels_my_page_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = Teal,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = cleanHandle.removePrefix("@").take(1).uppercase().ifBlank { "I" },
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = cleanHandle,
                        color = TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = bio.ifBlank { strings.reelsMyPageTitle },
                        color = TextMuted,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CreatorStatCard(
                        label = strings.reelsMyReelsCountLabel,
                        value = myReelsCount.toString(),
                        modifier = Modifier.weight(1f)
                    )
                    CreatorStatCard(
                        label = strings.reelsTotalViewsLabel,
                        value = ReelsEngagementPreferences.formatCompactCount(totalViews),
                        modifier = Modifier.weight(1f)
                    )
                    CreatorStatCard(
                        label = strings.reelsTotalLikesLabel,
                        value = ReelsEngagementPreferences.formatCompactCount(totalLikes),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (onPublishReel != null) {
                    Button(
                        onClick = onPublishReel,
                        colors = ButtonDefaults.buttonColors(containerColor = Teal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("reels_my_page_publish_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.size(6.dp))
                        Text(strings.reelsPublishReelFromPageBtn, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Surface(
                        color = Blue.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reels_my_page_spark_note")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = Blue, modifier = Modifier.size(16.dp))
                            Text(
                                text = strings.reelsSparkUploadNote,
                                color = TextMuted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onEditPage,
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reels_my_page_edit_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = Blue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(strings.reelsEditMyPageBtn, color = TextPrimary)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(strings.close, color = TextMuted)
            }
        }
    )
}

@Composable
private fun CreatorStatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(value, color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Text(label, color = TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun ReelsUploadDialog(
    creatorHandle: String,
    captionDraft: String,
    onCaptionChange: (String) -> Unit,
    uploading: Boolean,
    mediaState: MediaUploadUiState = MediaUploadUiState.Idle,
    onEditCreatorPage: () -> Unit,
    onPickVideo: () -> Unit,
    onClearVideo: () -> Unit = {},
    onUploadSubmit: (() -> Unit)? = null,
    onCancelUpload: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val pickedMetadata: PickedMediaMetadata? = when (mediaState) {
        is MediaUploadUiState.PreviewReady -> mediaState.metadata
        is MediaUploadUiState.Uploading -> mediaState.metadata
        is MediaUploadUiState.BlockedBySpark -> mediaState.metadata
        is MediaUploadUiState.Error -> mediaState.metadata
        is MediaUploadUiState.Success -> mediaState.metadata
        else -> null
    }
    val isUploadingNow = uploading || mediaState is MediaUploadUiState.Uploading || mediaState is MediaUploadUiState.Validating

    AlertDialog(
        onDismissRequest = { if (!isUploadingNow) onDismiss() },
        containerColor = ImiSurface,
        modifier = Modifier.testTag("reels_upload_dialog"),
        title = { Text(strings.reelsUploadTitle, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${strings.reelsPublishingAsPrefix} ${creatorHandle.ifBlank { "@imi_creator" }}",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            enabled = !isUploadingNow,
                            onClick = onEditCreatorPage,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(strings.edit, color = Teal, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                OutlinedTextField(
                    value = captionDraft,
                    onValueChange = { onCaptionChange(it.take(300)) },
                    label = { Text(strings.reelsCaptionLabel) },
                    placeholder = { Text(strings.reelsCaptionHint) },
                    singleLine = true,
                    enabled = !isUploadingNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reels_caption_input")
                )

                MediaUploadStatusCard(
                    state = mediaState,
                    strings = strings,
                    onRetry = if (!isUploadingNow) {
                        {
                            if (pickedMetadata != null && onUploadSubmit != null) {
                                onUploadSubmit()
                            } else {
                                onPickVideo()
                            }
                        }
                    } else null,
                    onCancel = if (isUploadingNow) onCancelUpload else null
                )

                if (pickedMetadata != null) {
                    LocalMediaPreviewCard(
                        metadata = pickedMetadata,
                        strings = strings,
                        onClear = { if (!isUploadingNow) onClearVideo() }
                    )
                }

                if (mediaState is MediaUploadUiState.Idle || mediaState is MediaUploadUiState.Validating) {
                    Surface(
                        color = Blue.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reels_spark_upload_note")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = Blue, modifier = Modifier.size(16.dp))
                            Text(
                                text = strings.reelsSparkUploadNote,
                                color = TextMuted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                OutlinedButton(
                    enabled = !isUploadingNow,
                    onClick = onPickVideo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reels_upload_button")
                ) {
                    if (mediaState is MediaUploadUiState.Validating) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Blue, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.VideoCall, contentDescription = null, tint = Purple)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = if (pickedMetadata == null) strings.pickVideoFromGalleryBtn else strings.changeMediaBtn,
                            color = TextPrimary
                        )
                    }
                }

                if (pickedMetadata != null && onUploadSubmit != null) {
                    Button(
                        enabled = !isUploadingNow,
                        onClick = onUploadSubmit,
                        colors = ButtonDefaults.buttonColors(containerColor = Teal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("reels_confirm_upload_button")
                    ) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.size(8.dp))
                        Text(strings.uploadAndPublishBtn, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isUploadingNow,
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(strings.close)
            }
        }
    )
}

@Composable
internal fun ReelsCommentsDialog(
    reel: ReelItem,
    comments: List<ReelComment>,
    totalViews: Int,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    onSendComment: () -> Unit,
    onDismiss: () -> Unit,
    totalCommentsOverride: Int? = null,
    sendingComment: Boolean = false,
    errorMsg: String? = null
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val timeFormatter = remember(language) {
        SimpleDateFormat("HH:mm", Locale.forLanguageTag(language.code))
    }
    val totalComments = totalCommentsOverride ?: (reel.commentsCount + comments.size)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        modifier = Modifier.testTag("reels_comments_dialog"),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${strings.reelsCommentsHeaderPrefix} ($totalComments)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = "${ReelsEngagementPreferences.formatCompactCount(totalViews)} ${strings.reelsViewsSuffix} • ${reel.likesCount} ${strings.reelsLikesSuffix}",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = strings.close, tint = TextMuted)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                errorMsg?.let { msg ->
                    Text(msg, color = ErrorColor, fontSize = 12.sp)
                }
                if (comments.isEmpty()) {
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.reelsCommentsEmpty,
                            color = TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(comments, key = { it.id }) { comment ->
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, DividerColor),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .background(Teal.copy(alpha = 0.2f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = comment.authorHandle.removePrefix("@").take(1).uppercase().ifBlank { "I" },
                                            color = Teal,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = comment.authorHandle,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                            Text(
                                                text = timeFormatter.format(Date(comment.timestampMillis)),
                                                color = TextMuted,
                                                fontSize = 10.sp
                                            )
                                        }
                                        Text(
                                            text = comment.text,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = DividerColor)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = commentDraft,
                        onValueChange = { onCommentDraftChange(it.take(400)) },
                        placeholder = { Text(strings.reelsCommentInputHint, fontSize = 13.sp) },
                        singleLine = true,
                        enabled = !sendingComment,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reels_comment_input")
                    )
                    Surface(
                        color = if (!sendingComment && commentDraft.trim().isNotEmpty()) Teal else SurfaceRaised,
                        shape = CircleShape,
                        modifier = Modifier.size(48.dp)
                    ) {
                        IconButton(
                            enabled = !sendingComment && commentDraft.trim().isNotEmpty(),
                            onClick = onSendComment,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("reels_send_comment_button")
                        ) {
                            if (sendingComment) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = Teal, strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = strings.sendBtn,
                                    tint = if (commentDraft.trim().isNotEmpty()) Color.White else TextMuted
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(strings.close, color = TextMuted)
            }
        }
    )
}

@Composable
internal fun ReportReelDialog(
    submitting: Boolean,
    errorMsg: String?,
    onSubmitReason: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        containerColor = ImiSurface,
        modifier = Modifier.testTag("reels_report_dialog"),
        title = {
            Text(strings.reelsReportBtn, color = TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(400) },
                    label = { Text(strings.reelsReportBtn) },
                    maxLines = 3,
                    enabled = !submitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reels_report_reason_input")
                )
                errorMsg?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(
                enabled = !submitting && reason.trim().length >= 3,
                colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                onClick = { onSubmitReason(reason.trim()) },
                modifier = Modifier.testTag("reels_report_submit_button")
            ) {
                if (submitting) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                else Text(strings.sendBtn, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}

@Composable
internal fun ConfirmDeleteReelDialog(
    deleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        containerColor = ImiSurface,
        modifier = Modifier.testTag("reels_delete_confirm_dialog"),
        title = { Text(strings.reelsDeleteConfirmTitle, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = { Text(strings.reelsDeleteConfirmBody, color = TextMuted, fontSize = 13.sp) },
        confirmButton = {
            Button(
                enabled = !deleting,
                colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                onClick = onConfirm,
                modifier = Modifier.testTag("reels_delete_confirm_button")
            ) {
                if (deleting) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                else Text(strings.delete, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(enabled = !deleting, onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}
