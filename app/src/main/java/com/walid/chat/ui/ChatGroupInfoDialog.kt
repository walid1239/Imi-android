package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.FriendItem
import com.walid.chat.data.model.PublicProfile
import com.walid.chat.data.repository.FirebaseChatRepository
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@Composable
internal fun ChatGroupInfoDialog(
    chat: Chat,
    currentUid: String,
    friends: List<FriendItem>,
    chatRepository: FirebaseChatRepository,
    socialRepository: SocialAcademyRepository,
    onRequestAddMember: () -> Unit,
    onLeftGroup: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()

    val isCurrentUserAdmin = currentUid in chat.admins
    val friendByUid = remember(friends) { friends.associateBy({ it.uid }, { it.profile }) }
    var extraProfiles by remember(chat.participants) { mutableStateOf<Map<String, PublicProfile>>(emptyMap()) }
    var busyUid by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var confirmRemoveTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(chat.participants, friends) {
        val missingUids = chat.participants.filter { it != currentUid && it !in friendByUid && it !in extraProfiles }
        if (missingUids.isNotEmpty()) {
            val loaded = mutableMapOf<String, PublicProfile>()
            missingUids.forEach { memberUid ->
                socialRepository.fetchPublicProfile(memberUid)?.let { profile ->
                    loaded[memberUid] = profile
                }
            }
            if (loaded.isNotEmpty()) {
                extraProfiles = extraProfiles + loaded
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (busyUid == null && !leaving) onDismiss() },
        containerColor = ImiSurface,
        modifier = Modifier.testTag("chat_group_info_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = Purple.copy(alpha = 0.18f),
                    shape = CircleShape,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Group, contentDescription = null, tint = Purple)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = chat.title.ifBlank { strings.chatRoomGroupInfoTitle },
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${chat.participants.size} ${strings.membersCount}",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                errorMessage?.let { msg ->
                    Text(msg, color = ErrorColor, fontSize = 12.sp)
                }
                if (isCurrentUserAdmin) {
                    OutlinedButton(
                        enabled = busyUid == null && !leaving,
                        onClick = onRequestAddMember,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("group_info_add_member_button")
                    ) {
                        Icon(Icons.Filled.PersonAdd, contentDescription = null, tint = Blue)
                        Spacer(Modifier.size(8.dp))
                        Text(strings.add, color = Blue, fontWeight = FontWeight.SemiBold)
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(chat.participants, key = { it }) { memberUid ->
                        val profile = friendByUid[memberUid] ?: extraProfiles[memberUid]
                        val displayName = when {
                            memberUid == currentUid -> strings.notifMeName
                            profile != null && profile.displayName.isNotBlank() -> profile.displayName
                            else -> memberUid.take(10)
                        }
                        val isAdmin = memberUid in chat.admins
                        Surface(
                            color = SurfaceRaised,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("group_member_row_$memberUid")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildString {
                                        if (!profile?.username.isNullOrBlank()) {
                                            append("@")
                                            append(profile?.username)
                                        }
                                        if (isAdmin) {
                                            if (isNotEmpty()) append(" • ")
                                            append(strings.chatGroupAdminBadge)
                                        }
                                    }
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            color = if (isAdmin) Teal else TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                if (isCurrentUserAdmin && memberUid != currentUid) {
                                    TextButton(
                                        enabled = busyUid == null && !leaving,
                                        onClick = { confirmRemoveTarget = memberUid to displayName },
                                        modifier = Modifier.testTag("group_remove_member_$memberUid")
                                    ) {
                                        if (busyUid == memberUid) {
                                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(
                                                Icons.Filled.PersonRemove,
                                                contentDescription = strings.chatGroupRemoveMemberBtn,
                                                tint = ErrorColor,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.size(4.dp))
                                            Text(strings.chatGroupRemoveMemberBtn, color = ErrorColor, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    enabled = busyUid == null && !leaving,
                    onClick = { confirmLeave = true },
                    border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("group_leave_button")
                ) {
                    if (leaving) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = ErrorColor, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, tint = ErrorColor)
                        Spacer(Modifier.size(8.dp))
                        Text(strings.chatGroupLeaveBtn, color = ErrorColor, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = busyUid == null && !leaving,
                onClick = onDismiss
            ) {
                Text(strings.close)
            }
        }
    )

    confirmRemoveTarget?.let { (targetUid, targetName) ->
        AlertDialog(
            onDismissRequest = { confirmRemoveTarget = null },
            containerColor = ImiSurface,
            title = { Text(strings.chatGroupConfirmRemoveTitle, color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("$targetName — ${strings.chatGroupConfirmRemoveDesc}", color = TextMuted, fontSize = 13.sp) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                    onClick = {
                        confirmRemoveTarget = null
                        busyUid = targetUid
                        errorMessage = null
                        scope.launch {
                            chatRepository.removeGroupParticipant(chat.id, targetUid)
                                .onFailure { err ->
                                    errorMessage = ServerErrorMapper.toLocalizedMessage(
                                        err,
                                        language,
                                        strings.offlineBanner
                                    )
                                }
                            busyUid = null
                        }
                    }
                ) {
                    Text(strings.chatGroupRemoveMemberBtn, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveTarget = null }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            containerColor = ImiSurface,
            title = { Text(strings.chatGroupLeaveBtn, color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text(strings.chatGroupConfirmLeaveDesc, color = TextMuted, fontSize = 13.sp) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                    onClick = {
                        confirmLeave = false
                        leaving = true
                        errorMessage = null
                        scope.launch {
                            chatRepository.removeGroupParticipant(chat.id, null)
                                .onSuccess { onLeftGroup() }
                                .onFailure { err ->
                                    errorMessage = ServerErrorMapper.toLocalizedMessage(
                                        err,
                                        language,
                                        strings.offlineBanner
                                    )
                                }
                            leaving = false
                        }
                    }
                ) {
                    Text(strings.confirm, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}
