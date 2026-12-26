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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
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
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch
import kotlin.math.max

@Composable
internal fun StatusScreen(repository: SocialAcademyRepository) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val ownState by remember(repository) { repository.observeOwnStatuses() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val friendsState by remember(repository) { repository.observeFriendStatuses() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    var draft by remember { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackError by remember { mutableStateOf(false) }
    var selectedStatus by remember { mutableStateOf<StatusItem?>(null) }
    val scope = rememberCoroutineScope()

    val ownStatuses = ownState.getOrDefault(emptyList())
    val friendStatuses = friendsState.getOrDefault(emptyList())

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Blue, Purple))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Timer,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${strings.statusTitle} (${strings.statusHoursSuffix})",
                        color = TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(strings.statusSubtitle, color = TextMuted, fontSize = 12.sp)
                }
            }
        }

        item {
            Surface(
                color = ImiSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.publishStatusBtn, color = TextPrimary, fontWeight = FontWeight.Bold)
                    Surface(
                        color = Blue.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("status_spark_media_note")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = Blue, modifier = Modifier.size(16.dp))
                            Text(
                                text = strings.statusTextOnlySparkNote,
                                color = TextMuted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(500) },
                        label = { Text(strings.newStatusPrompt) },
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("status_draft_input")
                    )
                    Button(
                        enabled = !publishing && draft.trim().isNotEmpty(),
                        onClick = {
                            publishing = true
                            feedback = null
                            scope.launch {
                                repository.publishTextStatus(draft)
                                    .onSuccess {
                                        draft = ""
                                        feedbackError = false
                                        feedback = strings.statusAddedSuccess
                                    }
                                    .onFailure { err ->
                                        feedbackError = true
                                        feedback = ServerErrorMapper.toLocalizedMessage(
                                            err,
                                            language,
                                            strings.offlineBanner
                                        )
                                    }
                                publishing = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("status_publish_button")
                    ) {
                        if (publishing) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.AddCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(strings.publishStatusBtn, color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    feedback?.let {
                        Text(it, color = if (feedbackError) ErrorColor else SuccessColor, fontSize = 12.sp)
                    }
                }
            }
        }

        val streamError = ownState.exceptionOrNull() ?: friendsState.exceptionOrNull()
        streamError?.let { err ->
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("status_server_error_banner")
                ) {
                    Text(
                        text = ServerErrorMapper.toLocalizedMessage(err, language, strings.offlineBanner),
                        color = ErrorColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        item {
            Text(
                text = "${strings.myActiveStatuses} (${ownStatuses.size})",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }

        if (ownStatuses.isEmpty()) {
            item {
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.noOwnStatuses, color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                }
            }
        } else {
            items(ownStatuses, key = { it.id }) { status ->
                StatusCard(
                    status = status,
                    isOwn = true,
                    strings = strings,
                    language = language,
                    onClick = { selectedStatus = status },
                    onDelete = {
                        scope.launch {
                            repository.deleteOwnStatus(status.id)
                                .onSuccess {
                                    feedbackError = false
                                    feedback = strings.statusDeletedSuccess
                                }
                                .onFailure {
                                    feedbackError = true
                                    feedback = ServerErrorMapper.toLocalizedMessage(it, language, strings.offlineBanner)
                                }
                        }
                    }
                )
            }
        }

        item {
            Text(
                text = "${strings.friendsStatuses} (${friendStatuses.size})",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }

        if (friendStatuses.isEmpty()) {
            item {
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        strings.noFriendsStatuses,
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(friendStatuses, key = { "${it.ownerUid}_${it.id}" }) { status ->
                StatusCard(
                    status = status,
                    isOwn = false,
                    strings = strings,
                    language = language,
                    onClick = { selectedStatus = status },
                    onDelete = null
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    selectedStatus?.let { status ->
        AlertDialog(
            onDismissRequest = { selectedStatus = null },
            title = { Text(status.displayName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(status.text, color = TextPrimary, fontSize = 15.sp, lineHeight = 22.sp)
                    Text(remainingHoursLabel(status.expiresAtMillis, strings, language), color = TextMuted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedStatus = null }) { Text(strings.close) }
            }
        )
    }
}

@Composable
private fun StatusCard(
    status: StatusItem,
    isOwn: Boolean,
    strings: ImiStrings,
    language: AppLanguage,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val resolvedName = if (isOwn) {
        status.displayName.ifBlank { strings.statusMyLabel }
    } else {
        status.displayName.ifBlank { strings.chatsMyFriends }
    }
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("status_card_${status.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Filled.Timer, contentDescription = strings.statusTitle, tint = if (isOwn) Blue else Purple)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(resolvedName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(status.text, color = TextPrimary, fontSize = 13.sp, maxLines = 2)
                Text(remainingHoursLabel(status.expiresAtMillis, strings, language), color = TextMuted, fontSize = 11.sp)
            }
            if (isOwn && onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_status_${status.id}")) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = strings.delete, tint = ErrorColor)
                }
            }
        }
    }
}

private fun remainingHoursLabel(
    expiresAtMillis: Long,
    strings: ImiStrings,
    language: AppLanguage
): String {
    val diff = max(0L, expiresAtMillis - System.currentTimeMillis())
    val hours = diff / (60L * 60L * 1000L)
    val minutes = (diff % (60L * 60L * 1000L)) / (60L * 1000L)
    return when {
        diff == 0L -> strings.offlineNow
        language == AppLanguage.ARABIC -> "متبقٍ $hours س و$minutes د (${strings.statusHoursSuffix})"
        language == AppLanguage.FRENCH -> "$hours h $minutes min (${strings.statusHoursSuffix})"
        language == AppLanguage.SPANISH -> "${hours}h ${minutes}m (${strings.statusHoursSuffix})"
        language == AppLanguage.GERMAN -> "${hours} Std. ${minutes} Min. (${strings.statusHoursSuffix})"
        language == AppLanguage.TURKISH -> "${hours} sa ${minutes} dk (${strings.statusHoursSuffix})"
        else -> "${hours}h ${minutes}m (${strings.statusHoursSuffix})"
    }
}
