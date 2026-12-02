package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DeleteOutline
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch
import kotlin.math.max

@Composable
internal fun StatusScreen(repository: SocialAcademyRepository) {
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
            Text("الحالات (28 ساعة)", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("تنتهي كل حالة تلقائياً بعد 28 ساعة من النشر على الخادم.", color = TextMuted, fontSize = 12.sp)
        }

        item {
            Surface(color = ImiSurface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, DividerColor), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("انشر حالة جديدة", color = TextPrimary, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(500) },
                        label = { Text("اكتب حالتك النصية للأصدقاء...") },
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
                                        feedback = "تم نشر الحالة وتحديد انتهائها بعد 28 ساعة."
                                    }
                                    .onFailure { err ->
                                        feedbackError = true
                                        feedback = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لنشر الحالة.")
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
                            Text("نشر الحالة", color = Color.White, fontWeight = FontWeight.SemiBold)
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
                        text = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لتحميل الحالات."),
                        color = ErrorColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        item {
            Text("حالاتي النشطة (${ownStatuses.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }

        if (ownStatuses.isEmpty()) {
            item {
                Surface(color = ImiSurface, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, DividerColor), modifier = Modifier.fillMaxWidth()) {
                    Text("لا توجد لديك حالات نشطة حالياً.", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                }
            }
        } else {
            items(ownStatuses, key = { it.id }) { status ->
                StatusCard(
                    status = status,
                    isOwn = true,
                    onClick = { selectedStatus = status },
                    onDelete = {
                        scope.launch {
                            repository.deleteOwnStatus(status.id)
                                .onFailure {
                                    feedbackError = true
                                    feedback = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً لحذف الحالة.")
                                }
                        }
                    }
                )
            }
        }

        item {
            Text("حالات الأصدقاء (${friendStatuses.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }

        if (friendStatuses.isEmpty()) {
            item {
                Surface(color = ImiSurface, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, DividerColor), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "ستظهر هنا حالات أصدقائك المؤكدين خلال مدة صلاحيتها (28 ساعة).",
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
                    Text(remainingHoursLabel(status.expiresAtMillis), color = TextMuted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedStatus = null }) { Text("إغلاق") }
            }
        )
    }
}

@Composable
private fun StatusCard(
    status: StatusItem,
    isOwn: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?
) {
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
            Icon(Icons.Filled.Timer, contentDescription = "مدة الحالة", tint = if (isOwn) Blue else Purple)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(status.displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(status.text, color = TextPrimary, fontSize = 13.sp, maxLines = 2)
                Text(remainingHoursLabel(status.expiresAtMillis), color = TextMuted, fontSize = 11.sp)
            }
            if (isOwn && onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_status_${status.id}")) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "حذف الحالة", tint = ErrorColor)
                }
            }
        }
    }
}

private fun remainingHoursLabel(expiresAtMillis: Long): String {
    val diff = max(0L, expiresAtMillis - System.currentTimeMillis())
    val hours = diff / (60L * 60L * 1000L)
    val minutes = (diff % (60L * 60L * 1000L)) / (60L * 1000L)
    return if (diff == 0L) "منتهية" else "متبقٍ $hours س و$minutes د (من أصل 28 ساعة)"
}
