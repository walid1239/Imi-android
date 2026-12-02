package com.walid.chat.ui

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.ReelComment
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.data.model.ReelItem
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
                    text = if (isEditing) "تعديل صفحتك في Reels" else "أنشئ صفحتك في Reels",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isEditing) {
                        "حدّث اسم الصفحة والوصف الذي يظهر للجمهور على مقاطعك."
                    } else {
                        "للنشر في Reels، أنشئ أولاً صفحتك الخاصة باسم مميز لتظهر به مقاطعك ومشاهداتك وتفاعلاتك."
                    },
                    color = TextMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                OutlinedTextField(
                    value = handleInput,
                    onValueChange = { onHandleChange(it.take(40)) },
                    label = { Text("اسم الصفحة / المعرّف (مثال: @walid_reels)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reels_creator_handle_input")
                )
                OutlinedTextField(
                    value = bioInput,
                    onValueChange = { onBioChange(it.take(160)) },
                    label = { Text("نبذة عن صفحتك (اختياري)") },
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
                    text = if (isEditing) "حفظ الصفحة" else "إنشاء الصفحة والنشر",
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
                Text("إلغاء", color = TextMuted)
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
    onPublishReel: () -> Unit
) {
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
                        text = bio.ifBlank { "صفحة صانع محتوى في IMI Reels" },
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
                        label = "مقاطعي",
                        value = myReelsCount.toString(),
                        modifier = Modifier.weight(1f)
                    )
                    CreatorStatCard(
                        label = "المشاهدات",
                        value = ReelsEngagementPreferences.formatCompactCount(totalViews),
                        modifier = Modifier.weight(1f)
                    )
                    CreatorStatCard(
                        label = "الإعجابات",
                        value = ReelsEngagementPreferences.formatCompactCount(totalLikes),
                        modifier = Modifier.weight(1f)
                    )
                }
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
                    Text("نشر مقطع جديد", color = Color.White, fontWeight = FontWeight.Bold)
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
                    Text("تعديل بيانات الصفحة", color = TextPrimary)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("إغلاق", color = TextMuted)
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
    onEditCreatorPage: () -> Unit,
    onPickVideo: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!uploading) onDismiss() },
        containerColor = ImiSurface,
        modifier = Modifier.testTag("reels_upload_dialog"),
        title = { Text("نشر مقطع Reel جديد", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            text = "النشر باسم: ${creatorHandle.ifBlank { "@imi_creator" }}",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            enabled = !uploading,
                            onClick = onEditCreatorPage,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("تعديل", color = Teal, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                OutlinedTextField(
                    value = captionDraft,
                    onValueChange = { onCaptionChange(it.take(300)) },
                    label = { Text("وصف المقطع (اختياري)") },
                    singleLine = true,
                    enabled = !uploading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reels_caption_input")
                )
                OutlinedButton(
                    enabled = !uploading,
                    onClick = onPickVideo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reels_upload_button")
                ) {
                    if (uploading) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Blue, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.VideoCall, contentDescription = null, tint = Purple)
                        Spacer(Modifier.size(8.dp))
                        Text("اختيار فيديو ورفعه للمراجعة", color = TextPrimary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !uploading,
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("إغلاق")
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
    onDismiss: () -> Unit
) {
    val totalComments = reel.commentsCount + comments.size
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
                        text = "التعليقات ($totalComments)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = "${ReelsEngagementPreferences.formatCompactCount(totalViews)} مشاهدة • ${reel.likesCount} إعجاب",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "إغلاق التعليقات", tint = TextMuted)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (comments.isEmpty()) {
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (reel.commentsCount > 0) {
                                "يوجد ${reel.commentsCount} تعليق مسجّل على الخادم. أضف تعليقك الآن!"
                            } else {
                                "لا توجد تعليقات بعد. كن أول من يعلق على هذا المقطع!"
                            },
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
                                                text = DateFormat.format("HH:mm", comment.timestampMillis).toString(),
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
                        placeholder = { Text("اكتب تعليقاً...", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reels_comment_input")
                    )
                    Surface(
                        color = if (commentDraft.trim().isNotEmpty()) Teal else SurfaceRaised,
                        shape = CircleShape,
                        modifier = Modifier.size(48.dp)
                    ) {
                        IconButton(
                            enabled = commentDraft.trim().isNotEmpty(),
                            onClick = onSendComment,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("reels_send_comment_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "إرسال التعليق",
                                tint = if (commentDraft.trim().isNotEmpty()) Color.White else TextMuted
                            )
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
                Text("إغلاق", color = TextMuted)
            }
        }
    )
}
