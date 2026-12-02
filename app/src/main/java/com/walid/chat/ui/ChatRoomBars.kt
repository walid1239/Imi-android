package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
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
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.ConversationSignals
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.ui.theme.Blue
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
    onBack: () -> Unit,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onAddMember: () -> Unit,
    onBlockUser: (String) -> Unit
) {
    Surface(color = ImiSurface, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("chat_room_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = TextPrimary)
            }
            Surface(
                color = if (chat.type == "group") Purple.copy(alpha = 0.22f) else Teal.copy(alpha = 0.22f),
                shape = CircleShape,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = chat.title.take(1).uppercase(),
                        color = if (chat.type == "group") Purple else Teal,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chat.title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val lastSeenMillis = signals.otherLastSeenMillis
                val subtitle = when {
                    signals.otherTyping -> "يكتب الآن..."
                    signals.otherOnline -> "متصل الآن"
                    chat.type == "group" -> "${chat.participants.size} أعضاء"
                    lastSeenMillis != null && lastSeenMillis > 0L ->
                        "آخر ظهور ${lastSeenFormatter.format(Date(lastSeenMillis))}"
                    else -> "غير متصل"
                }
                Text(
                    text = subtitle,
                    color = if (signals.otherTyping || signals.otherOnline) SuccessColor else TextMuted,
                    fontSize = 11.sp
                )
            }
            if (ImiApiClient.CALLS_BACKEND_SUPPORTED && chat.type != "group" && !chat.otherUid.isNullOrBlank()) {
                IconButton(
                    onClick = onAudioCall,
                    modifier = Modifier.testTag("chat_audio_call_button")
                ) {
                    Icon(Icons.Filled.Call, contentDescription = "مكالمة صوتية", tint = Teal)
                }
                IconButton(
                    onClick = onVideoCall,
                    modifier = Modifier.testTag("chat_video_call_button")
                ) {
                    Icon(Icons.Filled.Videocam, contentDescription = "مكالمة فيديو", tint = Blue)
                }
            }
            if (chat.type == "group" && currentUid in chat.admins) {
                IconButton(
                    onClick = onAddMember,
                    modifier = Modifier.testTag("chat_add_group_member_button")
                ) {
                    Icon(Icons.Filled.PersonAdd, contentDescription = "إضافة عضو للمجموعة", tint = Blue)
                }
            }
            chat.otherUid?.let { targetUid ->
                IconButton(onClick = { onBlockUser(targetUid) }) {
                    Icon(Icons.Filled.Block, contentDescription = "حظر المستخدم", tint = ErrorColor)
                }
            }
        }
    }
}

@Composable
internal fun ChatRoomStatusBanners(
    isOffline: Boolean,
    errorMsg: String?
) {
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
                    text = "جارٍ الاتصال... تعرض المحادثة البيانات المخزنة محلياً في الذاكرة المؤقتة.",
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
    recording: Boolean,
    replyingTo: ChatMessage?,
    onCancelReply: () -> Unit,
    onAttachMedia: () -> Unit,
    onShareLocation: () -> Unit,
    onToggleVoiceRecord: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit
) {
    Surface(color = ImiSurface, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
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
                                text = if (target.senderUid == currentUid) "الرد على رسالتك" else "الرد على $chatTitle",
                                color = Teal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = target.text.ifBlank { "مرفق وسائط" },
                                color = TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onCancelReply,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "إلغاء الرد", tint = TextMuted)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(
                    enabled = !sending,
                    onClick = onAttachMedia,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_attach_media_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AttachFile,
                        contentDescription = "إرفاق صورة أو فيديو",
                        tint = TextMuted
                    )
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
                            contentDescription = "إرسال الموقع",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                IconButton(
                    enabled = !sending,
                    onClick = onToggleVoiceRecord,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_record_voice_button")
                ) {
                    Icon(
                        imageVector = if (recording) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = if (recording) "إيقاف وإرسال الصوت" else "تسجيل رسالة صوتية",
                        tint = if (recording) ErrorColor else Purple
                    )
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
                    placeholder = { Text("رسالة...", fontSize = 13.sp) },
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input")
                )
                IconButton(
                    enabled = !sending && draft.trim().isNotEmpty(),
                    onClick = onSend,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_send_button")
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "إرسال", tint = Teal)
                }
            }
        }
    }
}
