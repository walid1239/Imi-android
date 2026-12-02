package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.StatusItem
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch
import kotlin.math.max

internal data class FriendStatusGroup(
    val ownerUid: String,
    val displayName: String,
    val statuses: List<StatusItem>
)

@Composable
internal fun ChatsStatusesStrip(
    socialRepository: SocialAcademyRepository,
    modifier: Modifier = Modifier
) {
    val ownState by remember(socialRepository) { socialRepository.observeOwnStatuses() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val friendsState by remember(socialRepository) { socialRepository.observeFriendStatuses() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val ownStatuses = ownState.getOrDefault(emptyList())
    val friendStatuses = friendsState.getOrDefault(emptyList())

    val groupedFriends = remember(friendStatuses) {
        friendStatuses
            .groupBy { it.ownerUid }
            .map { (uid, list) ->
                FriendStatusGroup(
                    ownerUid = uid,
                    displayName = list.firstOrNull()?.displayName?.ifBlank { "صديق" } ?: "صديق",
                    statuses = list.sortedByDescending { it.createdAtMillis }
                )
            }
    }

    var showPublishDialog by remember { mutableStateOf(false) }
    var viewingGroup by remember { mutableStateOf<Pair<Boolean, List<StatusItem>>?>(null) }
    var draft by remember { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var publishFeedback by remember { mutableStateOf<String?>(null) }
    var publishFeedbackError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    ChatsStatusesStripContent(
        ownStatuses = ownStatuses,
        friendGroups = groupedFriends,
        onMyStatusClick = {
            if (ownStatuses.isEmpty()) {
                publishFeedback = null
                publishFeedbackError = false
                showPublishDialog = true
            } else {
                viewingGroup = true to ownStatuses
            }
        },
        onAddStatusClick = {
            publishFeedback = null
            publishFeedbackError = false
            showPublishDialog = true
        },
        onFriendGroupClick = { group ->
            viewingGroup = false to group.statuses
        },
        modifier = modifier
    )

    if (showPublishDialog) {
        PublishStatusDialog(
            draft = draft,
            onDraftChange = { draft = it.take(500) },
            publishing = publishing,
            feedback = publishFeedback,
            feedbackError = publishFeedbackError,
            onPublish = {
                publishing = true
                publishFeedback = null
                scope.launch {
                    socialRepository.publishTextStatus(draft)
                        .onSuccess {
                            draft = ""
                            publishFeedbackError = false
                            publishFeedback = "تم نشر الحالة وتحديد انتهائها بعد 28 ساعة."
                            showPublishDialog = false
                        }
                        .onFailure { err ->
                            publishFeedbackError = true
                            publishFeedback = ServerErrorMapper.toArabicMessage(
                                err,
                                "الخادم غير متاح حالياً لنشر الحالة."
                            )
                        }
                    publishing = false
                }
            },
            onDismiss = { if (!publishing) showPublishDialog = false }
        )
    }

    viewingGroup?.let { (isOwn, initialList) ->
        val liveList = if (isOwn) ownStatuses else initialList
        if (liveList.isEmpty()) {
            viewingGroup = null
        } else {
            StatusStoryViewerDialog(
                statuses = liveList,
                isOwn = isOwn,
                onAddAnother = {
                    viewingGroup = null
                    publishFeedback = null
                    publishFeedbackError = false
                    showPublishDialog = true
                },
                onDeleteStatus = { status ->
                    scope.launch {
                        socialRepository.deleteOwnStatus(status.id)
                            .onFailure { err ->
                                publishFeedbackError = true
                                publishFeedback = ServerErrorMapper.toArabicMessage(
                                    err,
                                    "الخادم غير متاح حالياً لحذف الحالة."
                                )
                            }
                    }
                },
                onDismiss = { viewingGroup = null }
            )
        }
    }
}

@Composable
internal fun ChatsStatusesStripContent(
    ownStatuses: List<StatusItem>,
    friendGroups: List<FriendStatusGroup>,
    onMyStatusClick: () -> Unit,
    onAddStatusClick: () -> Unit,
    onFriendGroupClick: (FriendStatusGroup) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chats_horizontal_statuses_bar")
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (ownStatuses.isNotEmpty()) {
                item(key = "add_status") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(68.dp)
                            .clickable(onClick = onAddStatusClick)
                            .testTag("chats_add_status_badge")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .border(
                                    width = 1.5.dp,
                                    color = Teal.copy(alpha = 0.6f),
                                    shape = CircleShape
                                )
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(Teal.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "إضافة حالة جديدة",
                                tint = Teal,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "إضافة",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            item(key = "my_status") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(68.dp)
                        .clickable(onClick = onMyStatusClick)
                        .testTag("chats_my_status_item")
                ) {
                    Box(
                        modifier = Modifier.size(60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val hasOwn = ownStatuses.isNotEmpty()
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .then(
                                    if (hasOwn) {
                                        Modifier.border(
                                            width = 2.5.dp,
                                            brush = Brush.linearGradient(listOf(Teal, Blue)),
                                            shape = CircleShape
                                        )
                                    } else {
                                        Modifier.border(
                                            width = 1.5.dp,
                                            color = DividerColor,
                                            shape = CircleShape
                                        )
                                    }
                                )
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(Teal.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (hasOwn) ownStatuses.size.toString() else "أنت",
                                color = Teal,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = if (hasOwn) 16.sp else 13.sp
                            )
                        }

                        if (!hasOwn) {
                            Surface(
                                color = Teal,
                                shape = CircleShape,
                                border = BorderStroke(2.dp, ImiSurface),
                                modifier = Modifier
                                    .size(22.dp)
                                    .align(Alignment.BottomEnd)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "حالتي",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = if (ownStatuses.isNotEmpty()) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            if (friendGroups.isEmpty()) {
                item(key = "friends_empty_hint") {
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .heightIn(min = 52.dp)
                            .clickable(onClick = onAddStatusClick)
                            .testTag("chats_statuses_empty_hint")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Timer,
                                contentDescription = null,
                                tint = Blue,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "حالات الأصدقاء (28 ساعة)",
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "شارك لحظاتك النصية مع أصدقائك",
                                    color = TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }
            } else {
                items(friendGroups, key = { it.ownerUid }) { group ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(68.dp)
                            .clickable { onFriendGroupClick(group) }
                            .testTag("chats_friend_status_${group.ownerUid}")
                    ) {
                        Box(
                            modifier = Modifier.size(60.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .border(
                                        width = 2.5.dp,
                                        brush = Brush.linearGradient(listOf(Teal, Blue, Purple)),
                                        shape = CircleShape
                                    )
                                    .padding(4.dp)
                                    .clip(CircleShape)
                                    .background(Purple.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = group.displayName.take(1).uppercase().ifBlank { "I" },
                                    color = Purple,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 18.sp
                                )
                            }
                            if (group.statuses.size > 1) {
                                Surface(
                                    color = Blue,
                                    shape = CircleShape,
                                    border = BorderStroke(1.5.dp, ImiSurface),
                                    modifier = Modifier
                                        .size(20.dp)
                                        .align(Alignment.TopEnd)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = group.statuses.size.toString(),
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = group.displayName,
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PublishStatusDialog(
    draft: String,
    onDraftChange: (String) -> Unit,
    publishing: Boolean,
    feedback: String?,
    feedbackError: Boolean,
    onPublish: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        modifier = Modifier.testTag("publish_status_dialog"),
        title = {
            Text("نشر حالة جديدة (28 ساعة)", color = TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "تظهر حالتك للأصدقاء المؤكدين وتنتهي تلقائياً بعد 28 ساعة.",
                    color = TextMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    label = { Text("اكتب حالتك النصية...") },
                    maxLines = 4,
                    enabled = !publishing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("status_draft_input")
                )
                if (!feedback.isNullOrBlank()) {
                    Text(
                        text = feedback,
                        color = if (feedbackError) ErrorColor else SuccessColor,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !publishing && draft.trim().isNotEmpty(),
                onClick = onPublish,
                colors = ButtonDefaults.buttonColors(containerColor = Teal),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("status_publish_button")
            ) {
                if (publishing) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.AddCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("نشر الحالة", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !publishing,
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("إلغاء", color = TextMuted)
            }
        }
    )
}

@Composable
internal fun StatusStoryViewerDialog(
    statuses: List<StatusItem>,
    isOwn: Boolean,
    onAddAnother: () -> Unit,
    onDeleteStatus: (StatusItem) -> Unit,
    onDismiss: () -> Unit
) {
    var index by remember(statuses.size) { mutableIntStateOf(0) }
    val safeIndex = index.coerceIn(0, (statuses.size - 1).coerceAtLeast(0))
    val current = statuses.getOrNull(safeIndex) ?: return

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        modifier = Modifier.testTag("status_viewer_dialog"),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (statuses.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        statuses.forEachIndexed { idx, _ ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (idx <= safeIndex) Teal else DividerColor)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (isOwn) "حالتي (${safeIndex + 1}/${statuses.size})" else current.displayName,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = statusRemainingLabel(current.expiresAtMillis),
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                    if (isOwn) {
                        IconButton(
                            onClick = { onDeleteStatus(current) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delete_status_${current.id}")
                        ) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "حذف الحالة",
                                tint = ErrorColor
                            )
                        }
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = current.text,
                        color = TextPrimary,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }

                if (statuses.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(
                            enabled = safeIndex > 0,
                            onClick = { index = (safeIndex - 1).coerceAtLeast(0) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "السابق", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("السابق")
                        }
                        OutlinedButton(
                            enabled = safeIndex < statuses.lastIndex,
                            onClick = { index = (safeIndex + 1).coerceAtMost(statuses.lastIndex) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("التالي")
                            Spacer(Modifier.size(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "التالي", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (isOwn) {
                    Button(
                        onClick = onAddAnother,
                        colors = ButtonDefaults.buttonColors(containerColor = Teal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("viewer_add_status_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.size(6.dp))
                        Text("إضافة حالة جديدة", color = Color.White, fontWeight = FontWeight.Bold)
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

private fun statusRemainingLabel(expiresAtMillis: Long): String {
    val diff = max(0L, expiresAtMillis - System.currentTimeMillis())
    val hours = diff / (60L * 60L * 1000L)
    val minutes = (diff % (60L * 60L * 1000L)) / (60L * 1000L)
    return if (diff == 0L) "منتهية" else "متبقٍ $hours س و$minutes د (من أصل 28 ساعة)"
}
