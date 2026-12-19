package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.ConversationSignals
import com.walid.chat.data.repository.ImiApiClient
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
import java.text.SimpleDateFormat
import java.util.Date

@Composable
internal fun ChatRoomTopBar(
    chat: Chat,
    currentUid: String,
    signals: ConversationSignals,
    lastSeenFormatter: SimpleDateFormat,
    e2eeReady: Boolean = false,
    e2eeVerified: Boolean = false,
    onOpenSecuritySheet: (() -> Unit)? = null,
    onBack: () -> Unit,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onAddMember: () -> Unit,
    onOpenGroupInfo: (() -> Unit)? = null,
    onBlockUser: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val resolvedTitle = chat.title.ifBlank {
        if (chat.type == "group") strings.chatsGroupBadge else strings.navChats
    }
    Surface(color = ImiSurface, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("chat_room_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back, tint = TextPrimary)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (chat.type == "group" && onOpenGroupInfo != null) {
                                Modifier.clickable(onClick = onOpenGroupInfo)
                            } else Modifier
                        )
                ) {
                    Surface(
                        color = if (chat.type == "group") Purple.copy(alpha = 0.22f) else Blue.copy(alpha = 0.20f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, (if (chat.type == "group") Purple else Blue).copy(alpha = 0.45f)),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = resolvedTitle.take(1).uppercase(),
                                color = if (chat.type == "group") Purple else Blue,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                    }
                    Spacer(Modifier.size(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = resolvedTitle,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val lastSeenMillis = signals.otherLastSeenMillis
                        val subtitle = when {
                            signals.otherTyping -> strings.typingNow
                            signals.otherOnline -> strings.onlineNow
                            chat.type == "group" -> "${chat.participants.size} ${strings.membersCount}"
                            lastSeenMillis != null && lastSeenMillis > 0L ->
                                lastSeenFormatter.format(Date(lastSeenMillis))
                            else -> strings.offlineNow
                        }
                        Text(
                            text = subtitle,
                            color = if (signals.otherTyping || signals.otherOnline) SuccessColor else TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                if (chat.type != "group" && onOpenSecuritySheet != null) {
                    IconButton(
                        onClick = onOpenSecuritySheet,
                        modifier = Modifier.testTag("chat_e2ee_security_button")
                    ) {
                        Icon(
                            imageVector = if (e2eeVerified) Icons.Filled.VerifiedUser else Icons.Filled.Lock,
                            contentDescription = if (e2eeVerified) strings.e2eeBadgeVerified else strings.e2eeBadgeActive,
                            tint = when {
                                e2eeVerified -> SuccessColor
                                e2eeReady -> Teal
                                else -> TextMuted
                            }
                        )
                    }
                }
                if (ImiApiClient.CALLS_BACKEND_SUPPORTED && chat.type != "group" && !chat.otherUid.isNullOrBlank()) {
                    IconButton(
                        onClick = onAudioCall,
                        modifier = Modifier.testTag("chat_audio_call_button")
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = strings.audioCallTitle, tint = Teal)
                    }
                    IconButton(
                        onClick = onVideoCall,
                        modifier = Modifier.testTag("chat_video_call_button")
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = strings.videoCallTitle, tint = Blue)
                    }
                }
                if (chat.type == "group") {
                    if (currentUid in chat.admins) {
                        IconButton(
                            onClick = onAddMember,
                            modifier = Modifier.testTag("chat_add_group_member_button")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = strings.add, tint = Blue)
                        }
                    }
                    if (onOpenGroupInfo != null) {
                        IconButton(
                            onClick = onOpenGroupInfo,
                            modifier = Modifier.testTag("chat_group_info_button")
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = strings.chatRoomGroupInfoTitle, tint = Purple)
                        }
                    }
                }
                chat.otherUid?.let { targetUid ->
                    IconButton(onClick = { onBlockUser(targetUid) }) {
                        Icon(Icons.Filled.Block, contentDescription = strings.chatRoomBlockUser, tint = ErrorColor)
                    }
                }
            }
            androidx.compose.material3.HorizontalDivider(color = DividerColor.copy(alpha = 0.55f))
        }
    }
}

@Composable
internal fun ChatRoomStatusBanners(
    isOffline: Boolean,
    errorMsg: String?
) {
    val strings = LocalAppStrings.current
    if (isOffline) {
        Surface(
            color = SurfaceRaised,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_room_offline_banner")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = TextMuted)
                Text(
                    text = strings.offlineBanner,
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }
    }

    errorMsg?.let {
        Surface(
            color = SurfaceRaised,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_room_server_error_banner")
        ) {
            Text(it, color = ErrorColor, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
        }
    }
}

@Composable
internal fun ChatMessageComposer(
    chatTitle: String,
    currentUid: String,
    draft: String,
    sending: Boolean,
    replyingTo: ChatMessage?,
    editingMessage: ChatMessage? = null,
    isRecordingVoice: Boolean = false,
    recordingSeconds: Int = 0,
    hasRecordedVoice: Boolean = false,
    isPlayingVoicePreview: Boolean = false,
    onToggleVoiceRecord: () -> Unit = {},
    onToggleVoicePreview: () -> Unit = {},
    onDiscardVoice: () -> Unit = {},
    onSendVoice: () -> Unit = {},
    onCancelReply: () -> Unit,
    onCancelEdit: () -> Unit = {},
    onAttachMedia: () -> Unit,
    onShareLocation: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onSaveEdit: () -> Unit = {},
    mediaAttachmentsEnabled: Boolean = false,
    voiceNotesEnabled: Boolean = false
) {
    val strings = LocalAppStrings.current
    Surface(color = ImiSurface, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            editingMessage?.let { target ->
                Surface(
                    color = Purple.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Purple.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .testTag("chat_editing_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(36.dp)
                                .background(Purple, RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.chatRoomEditMsgAction,
                                color = Purple,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = target.text,
                                color = TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onCancelEdit,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = strings.cancel, tint = TextMuted)
                        }
                    }
                }
            }

            replyingTo?.let { target ->
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(36.dp)
                                .background(Teal, RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (target.senderUid == currentUid) "${strings.chatRoomReplyLabel} (${strings.notifMeName})" else "${strings.chatRoomReplyLabel}: $chatTitle",
                                color = Teal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            val safeReplyPreview = when {
                                com.walid.chat.core.crypto.ImiE2eeEngine.isEncryptedMessage(target.text) ->
                                    strings.e2eeEncryptedPlaceholder
                                com.walid.chat.core.crypto.ImiE2eeEngine.isKeyAnnouncement(target.text) ->
                                    strings.e2eeBadgeActive
                                else -> target.text.ifBlank { strings.attachMedia }
                            }
                            Text(
                                text = safeReplyPreview,
                                color = TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onCancelReply,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = strings.chatRoomCancelReply, tint = TextMuted)
                        }
                    }
                }
            }

            if (voiceNotesEnabled && (isRecordingVoice || hasRecordedVoice)) {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (isRecordingVoice) ErrorColor else Teal.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_voice_bar")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isRecordingVoice) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(ErrorColor, CircleShape)
                            )
                            Text(
                                text = "${strings.voiceRecordingNow} (${recordingSeconds}s)",
                                color = ErrorColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = onToggleVoiceRecord,
                                colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("chat_voice_stop_button")
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.voiceStopBtn, color = Color.White, fontSize = 12.sp)
                            }
                        } else {
                            IconButton(
                                onClick = onToggleVoicePreview,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("chat_voice_preview_play_button")
                            ) {
                                Icon(
                                    imageVector = if (isPlayingVoicePreview) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlayingVoicePreview) strings.voicePauseBtn else strings.voicePlayBtn,
                                    tint = Teal
                                )
                            }
                            Text(
                                text = "${strings.voiceReadyLabel} (${recordingSeconds}s)",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDiscardVoice,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("chat_voice_discard_button")
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = strings.delete, tint = ErrorColor)
                            }
                            Button(
                                onClick = onSendVoice,
                                colors = ButtonDefaults.buttonColors(containerColor = Teal),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("chat_voice_send_button")
                            ) {
                                Text(strings.voiceSendBtn, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                if (mediaAttachmentsEnabled) {
                    IconButton(
                        enabled = !sending,
                        onClick = onAttachMedia,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_attach_media_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AttachFile,
                            contentDescription = strings.attachMedia,
                            tint = Teal
                        )
                    }
                }

                if (voiceNotesEnabled) {
                    IconButton(
                        enabled = !sending,
                        onClick = onToggleVoiceRecord,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_record_voice_button")
                    ) {
                        Icon(
                            imageVector = if (isRecordingVoice) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = strings.recordVoice,
                            tint = if (isRecordingVoice) ErrorColor else Teal
                        )
                    }
                }

                Surface(
                    onClick = onShareLocation,
                    enabled = !sending,
                    color = if (sending) Blue.copy(alpha = 0.55f) else Blue,
                    shape = CircleShape,
                    border = BorderStroke(2.dp, Blue.copy(alpha = 0.25f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("chat_share_location_button")
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = strings.sendLocation,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = { Text(strings.typeMessage, fontSize = 13.sp) },
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input")
                )
                Surface(
                    color = if (!sending && draft.trim().isNotEmpty()) (if (editingMessage != null) Purple else Blue) else SurfaceRaised,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        enabled = !sending && draft.trim().isNotEmpty(),
                        onClick = if (editingMessage != null) onSaveEdit else onSend,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("chat_send_button")
                    ) {
                        if (sending) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        } else if (editingMessage != null) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = strings.chatRoomSaveEditBtn,
                                tint = if (draft.trim().isNotEmpty()) Color.White else TextMuted
                            )
                        } else {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = strings.sendBtn,
                                tint = if (draft.trim().isNotEmpty()) Color.White else TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}
