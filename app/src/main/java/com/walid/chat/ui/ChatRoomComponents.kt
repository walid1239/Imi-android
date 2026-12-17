package com.walid.chat.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.walid.chat.core.media.ReelsVideoCache
import coil.compose.AsyncImage
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.SharedLocationPayload
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.FriendItem
import com.walid.chat.data.model.MessageDeliveryStatus
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import java.util.Locale

@Composable
internal fun ChatDateDivider(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = ImiSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerColor),
            shadowElevation = 1.dp
        ) {
            Text(
                text = label,
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
internal fun ChatMessageBubble(
    msg: ChatMessage,
    isMine: Boolean,
    isConsecutive: Boolean,
    isRead: Boolean,
    isDelivered: Boolean,
    downloadedUrl: String?,
    locationPayload: SharedLocationPayload?,
    isPlayingAudio: Boolean,
    onLongClick: () -> Unit,
    onToggleAudio: (String) -> Unit,
    onPlayVideo: (title: String, url: String) -> Unit,
    onOpenLocation: (String) -> Unit,
    onRetryFailed: () -> Unit
) {
    val strings = LocalAppStrings.current
    val bubbleColor = if (isMine) Blue else ImiSurface
    val bubbleTextColor = if (isMine) Color.White else TextPrimary
    val bubbleMutedColor = if (isMine) Color.White.copy(alpha = 0.82f) else TextMuted
    val bubbleShape = if (isMine) {
        if (isConsecutive) {
            RoundedCornerShape(16.dp)
        } else {
            RoundedCornerShape(topStart = 18.dp, topEnd = 4.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
        }
    } else {
        if (isConsecutive) {
            RoundedCornerShape(16.dp)
        } else {
            RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isConsecutive) 1.dp else 5.dp),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = bubbleColor,
            shape = bubbleShape,
            border = if (isMine) null else BorderStroke(1.dp, DividerColor),
            tonalElevation = if (isMine) 0.dp else 1.dp,
            modifier = Modifier
                .widthIn(max = 290.dp)
                .pointerInput(onLongClick) {
                    detectTapGestures(onLongPress = { onLongClick() })
                }
                .testTag("chat_bubble_${msg.clientMessageId ?: msg.id}")
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (!msg.replyToText.isNullOrBlank()) {
                    Surface(
                        color = if (isMine) Color.White.copy(alpha = 0.16f) else SurfaceRaised,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(28.dp)
                                    .background(if (isMine) Color.White else Blue)
                            )
                            Spacer(Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = msg.replyToSender ?: strings.chatRoomReplyLabel,
                                    color = if (isMine) Color.White else Blue,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = msg.replyToText,
                                    color = bubbleTextColor.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                when (msg.type) {
                    "image" -> {
                        if (downloadedUrl != null) {
                            AsyncImage(
                                model = downloadedUrl,
                                contentDescription = strings.attachMedia,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            UnavailableAttachmentBadge(
                                label = strings.attachMedia,
                                subtitle = strings.attachmentUnavailableLabel,
                                isMine = isMine,
                                tagId = msg.clientMessageId ?: msg.id
                            )
                        }
                    }
                    "audio" -> {
                        if (downloadedUrl != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onToggleAudio(downloadedUrl) }) {
                                    Icon(
                                        imageVector = if (isPlayingAudio) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                        contentDescription = strings.voiceMessageLabel,
                                        tint = bubbleTextColor
                                    )
                                }
                                Text(strings.voiceMessageLabel, color = bubbleTextColor, fontSize = 13.sp)
                            }
                        } else {
                            UnavailableAttachmentBadge(
                                label = strings.voiceMessageLabel,
                                subtitle = strings.attachmentUnavailableLabel,
                                isMine = isMine,
                                tagId = msg.clientMessageId ?: msg.id
                            )
                        }
                    }
                    "video" -> {
                        if (downloadedUrl != null) {
                            TextButton(
                                onClick = { onPlayVideo(msg.fileName ?: strings.videoAttachmentLabel, downloadedUrl) },
                                modifier = Modifier.testTag("chat_play_video_${msg.clientMessageId ?: msg.id}")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = strings.playPreviewBtn, tint = bubbleTextColor)
                                Spacer(Modifier.size(4.dp))
                                Text(msg.fileName ?: strings.videoAttachmentLabel, color = bubbleTextColor, fontSize = 13.sp)
                            }
                        } else {
                            UnavailableAttachmentBadge(
                                label = msg.fileName?.takeIf { it.isNotBlank() } ?: strings.videoAttachmentLabel,
                                subtitle = strings.attachmentUnavailableLabel,
                                isMine = isMine,
                                tagId = msg.clientMessageId ?: msg.id
                            )
                        }
                    }
                }

                val cleanCaption = msg.text.trim()
                val rawMediaPath = msg.mediaPath?.trim().orEmpty()
                val looksLikeInternalStoragePath = msg.type in setOf("image", "video", "audio") &&
                    ((rawMediaPath.isNotEmpty() && cleanCaption == rawMediaPath) ||
                        cleanCaption.startsWith("chats/") ||
                        cleanCaption.startsWith("reels/") ||
                        cleanCaption.startsWith("gs://"))
                if (locationPayload != null) {
                    LocationBubbleCard(
                        location = locationPayload,
                        isMine = isMine,
                        onOpenMaps = { onOpenLocation(locationPayload.mapsUrl) }
                    )
                } else if (cleanCaption.isNotEmpty() && !looksLikeInternalStoragePath) {
                    Text(msg.text, color = bubbleTextColor, fontSize = 14.sp)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (msg.editedAt != null) {
                        Text(
                            text = strings.chatRoomEditedBadge,
                            color = bubbleMutedColor,
                            fontSize = 9.sp,
                            fontStyle = FontStyle.Italic
                        )
                    }
                    if (msg.timestamp.isNotBlank()) {
                        Text(msg.timestamp, color = bubbleMutedColor, fontSize = 10.sp)
                    }
                    if (isMine) {
                        when (msg.status) {
                            MessageDeliveryStatus.FAILED -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier
                                        .clickable(onClick = onRetryFailed)
                                        .testTag("chat_retry_button_${msg.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ErrorOutline,
                                        contentDescription = strings.retryBtn,
                                        tint = ErrorColor,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = strings.retryBtn,
                                        color = ErrorColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            MessageDeliveryStatus.SENDING -> {
                                Icon(
                                    imageVector = Icons.Filled.Schedule,
                                    contentDescription = strings.loadingLabel,
                                    tint = Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = if (isDelivered || isRead) Icons.Filled.DoneAll else Icons.Filled.Done,
                                    contentDescription = null,
                                    tint = when {
                                        isRead -> Color(0xFFA7F3D0)
                                        isDelivered -> Color.White
                                        else -> Color.White.copy(alpha = 0.65f)
                                    },
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChatMessageActionsDialog(
    msg: ChatMessage,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDeleteForMe: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        title = { Text(strings.edit, fontWeight = FontWeight.Bold, color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onEdit != null && msg.type == "text" && msg.text.isNotBlank()) {
                    TextButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_action_edit")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, tint = Purple)
                            Text(strings.chatRoomEditMsgAction, color = TextPrimary)
                        }
                    }
                }

                TextButton(onClick = onReply, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, tint = Teal)
                        Text(strings.chatRoomReplyLabel, color = TextPrimary)
                    }
                }

                if (msg.text.isNotBlank()) {
                    TextButton(onClick = onCopy, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = Blue)
                            Text(strings.profileCopyUidBtn, color = TextPrimary)
                        }
                    }
                }

                TextButton(onClick = onDeleteForMe, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = ErrorColor)
                        Text(strings.chatRoomDeleteForMe, color = ErrorColor)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close, color = TextMuted)
            }
        }
    )
}

@Composable
internal fun ChatAddMemberDialog(
    candidates: List<FriendItem>,
    onAddMember: (FriendItem) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.chatsGroupBadge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (candidates.isEmpty()) {
                    Text(strings.chatsNoFriendsYet, color = TextMuted, fontSize = 13.sp)
                } else {
                    candidates.forEach { friend ->
                        TextButton(onClick = { onAddMember(friend) }) {
                            Text("${strings.add}: ${friend.profile.displayName}", color = Blue)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(strings.close) } }
    )
}

@Composable
internal fun LocationBubbleCard(
    location: SharedLocationPayload,
    isMine: Boolean,
    onOpenMaps: () -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = if (isMine) Color.White.copy(alpha = 0.16f) else SurfaceRaised,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenMaps)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = Blue,
                shape = CircleShape,
                shadowElevation = 2.dp,
                modifier = Modifier.size(42.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = location.label,
                    color = if (isMine) Color.White else TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text = String.format(Locale.US, "%.4f, %.4f", location.latitude, location.longitude),
                    color = if (isMine) Color.White.copy(alpha = 0.8f) else TextMuted,
                    fontSize = 11.sp
                )
                Text(
                    text = strings.openInMaps,
                    color = if (isMine) Color(0xFFA7F3D0) else Blue,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
internal fun ChatCallOptionsDialog(
    contactTitle: String,
    mode: String,
    onStartWebRtcCall: (() -> Unit)? = null,
    onDialPhone: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var phoneInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        title = {
            Text(
                text = if (mode == "video") "${strings.videoCallTitle} • $contactTitle" else "${strings.audioCallTitle} • $contactTitle",
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onStartWebRtcCall != null) {
                    Button(
                        onClick = onStartWebRtcCall,
                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("chat_start_webrtc_call_button")
                    ) {
                        Icon(
                            imageVector = if (mode == "video") Icons.Filled.Videocam else Icons.Filled.Call,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = if (mode == "video") strings.callsVideoCallMode else strings.callsVoiceCallMode,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    HorizontalDivider(color = DividerColor.copy(alpha = 0.6f))
                } else {
                    Text(
                        text = strings.webrtcNoticeDesc,
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
                Text(
                    text = strings.directPhoneCall,
                    color = TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it.filter { ch -> ch.isDigit() || ch == '+' }.take(18) },
                    label = { Text(strings.phoneOnboardingLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = phoneInput.trim().length >= 6,
                onClick = { onDialPhone(phoneInput.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = Teal)
            ) {
                Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(strings.directPhoneCall, color = Color.White)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.close) } }
    )
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ChatVideoPlayerDialog(
    title: String,
    videoUrl: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val player = remember(videoUrl) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(ReelsVideoCache.getDataSourceFactory(context))
            )
            .build()
            .apply {
                if (InputSanitizer.isAllowedExternalHttpsUrl(videoUrl)) {
                    setMediaItem(MediaItem.fromUri(Uri.parse(videoUrl)))
                    prepare()
                    playWhenReady = true
                }
            }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1) },
        text = {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            520
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(strings.close) } }
    )
}

@Composable
private fun UnavailableAttachmentBadge(
    label: String,
    subtitle: String,
    isMine: Boolean,
    tagId: String
) {
    Surface(
        color = if (isMine) Color.White.copy(alpha = 0.16f) else SurfaceRaised,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_unavailable_attachment_$tagId")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = subtitle,
                tint = if (isMine) Color.White.copy(alpha = 0.9f) else TextMuted,
                modifier = Modifier.size(18.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    color = if (isMine) Color.White else TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = if (isMine) Color.White.copy(alpha = 0.85f) else TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
internal fun ChatE2eeSecurityDialog(
    myKeyCode: String,
    peerKeyCode: String?,
    sharedSafetyNumber: String?,
    isVerified: Boolean,
    onExchangeKeys: () -> Unit,
    onToggleVerified: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        modifier = Modifier.testTag("chat_e2ee_security_dialog"),
        title = {
            Text(
                text = strings.e2eeSheetTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.e2eeSheetSubtitle,
                    color = TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(strings.e2eeMyKeyLabel, color = TextMuted, fontSize = 11.sp)
                        Text(myKeyCode, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                if (!peerKeyCode.isNullOrBlank()) {
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(strings.e2eePeerKeyLabel, color = TextMuted, fontSize = 11.sp)
                            Text(peerKeyCode, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
                if (!sharedSafetyNumber.isNullOrBlank()) {
                    Surface(
                        color = Teal.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Teal.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(strings.e2eePairFingerprintLabel, color = Teal, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Text(sharedSafetyNumber, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                    }
                    Button(
                        onClick = { onToggleVerified(!isVerified) },
                        colors = ButtonDefaults.buttonColors(containerColor = if (isVerified) Teal else Blue),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_e2ee_verify_button")
                    ) {
                        Text(
                            text = if (isVerified) strings.e2eeVerifiedDoneLabel else strings.e2eeMarkVerifiedBtn,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Button(
                    onClick = onExchangeKeys,
                    colors = ButtonDefaults.buttonColors(containerColor = SurfaceRaised),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_e2ee_sync_key_button")
                ) {
                    Text(strings.e2eeExchangeKeysBtn, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close)
            }
        }
    )
}

