package com.walid.chat.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.LiveSessionItem
import com.walid.chat.data.model.LiveSessionStatus
import com.walid.chat.data.model.TeacherProfileItem
import com.walid.chat.data.model.TeacherVideoItem
import com.walid.chat.data.model.TeacherVideoOrigin
import com.walid.chat.data.repository.AcademyRules
import com.walid.chat.data.repository.AcademyUrlHelper
import com.walid.chat.data.repository.LiveSessionsRepository
import com.walid.chat.data.repository.ReactionsRepository
import com.walid.chat.data.repository.TeacherVideosRepository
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
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateTeacherPageView(
    existingProfile: TeacherProfileItem?,
    publishedSubjects: List<CurriculumNode>,
    publishedLevels: List<CurriculumNode>,
    liveSessionsRepository: LiveSessionsRepository,
    isOnline: Boolean,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onSuccess: (TeacherProfileItem, String) -> Unit
) {
    var displayName by remember(existingProfile) { mutableStateOf(existingProfile?.displayName.orEmpty()) }
    var photoUrl by remember(existingProfile) { mutableStateOf(existingProfile?.photoUrl.orEmpty()) }
    var coverUrl by remember(existingProfile) { mutableStateOf(existingProfile?.coverUrl.orEmpty()) }
    var bio by remember(existingProfile) { mutableStateOf(existingProfile?.bio.orEmpty()) }
    var customSubjectsText by remember(existingProfile) {
        mutableStateOf(
            if (publishedSubjects.isEmpty()) existingProfile?.subjects?.joinToString("، ").orEmpty() else ""
        )
    }
    var selectedSubjectIds by remember(existingProfile, publishedSubjects) {
        mutableStateOf(existingProfile?.subjects?.toSet().orEmpty())
    }
    var selectedLevelIds by remember(publishedLevels) {
        mutableStateOf(publishedLevels.firstOrNull()?.let { setOf(it.id) }.orEmpty())
    }
    var submitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val resolvedSubjects = remember(selectedSubjectIds, customSubjectsText) {
        val custom = customSubjectsText
            .split(",", "،", "\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        (selectedSubjectIds + custom).distinct()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("create_teacher_page_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = listOf("الأكاديمية", "أنشئ صفحتك أولاً"),
                onCrumbClick = { index -> if (index == 0) onCrumbHome() },
                onBackClick = onBack
            )
        }
        if (!isOnline) {
            item { AcademyOfflineCard() }
        }
        errorMessage?.let { err ->
            item { AcademyErrorCard(message = err) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "أنشئ صفحتك أولاً",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
                Text(
                    text = "لا يمكن بدء البث المباشر قبل إنشاء صفحة الأستاذ (الاسم، الصورة، النبذة، والمواد الدراسية).",
                    color = TextMuted,
                    fontSize = 13.sp
                )
            }
        }
        item {
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(80) },
                label = { Text("الاسم الكامل للأستاذ") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("teacher_page_name_input")
            )
        }
        item {
            OutlinedTextField(
                value = photoUrl,
                onValueChange = { photoUrl = it.take(500) },
                label = { Text("رابط الصورة الشخصية (https:// - اختياري)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("teacher_page_photo_input")
            )
        }
        item {
            OutlinedTextField(
                value = coverUrl,
                onValueChange = { coverUrl = it.take(500) },
                label = { Text("رابط صورة الغلاف (https:// - اختياري)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("teacher_page_cover_input")
            )
        }
        item {
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(1200) },
                label = { Text("النبذة التعريفية (30 حرفاً على الأقل)") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth().testTag("teacher_page_bio_input")
            )
        }
        if (publishedSubjects.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("اختر المواد من المنهاج المنشور:", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        publishedSubjects.forEach { subject ->
                            val selected = subject.id in selectedSubjectIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedSubjectIds = if (selected) selectedSubjectIds - subject.id else selectedSubjectIds + subject.id
                                },
                                label = { Text(subject.nameAr, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = customSubjectsText,
                onValueChange = { customSubjectsText = it.take(200) },
                label = { Text("المواد التي تدرسها (مثال: الرياضيات، الفيزياء)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("teacher_page_subjects_input")
            )
        }
        if (publishedLevels.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("اختر المستويات الدراسية:", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        publishedLevels.forEach { level ->
                            val selected = level.id in selectedLevelIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedLevelIds = if (selected) selectedLevelIds - level.id else selectedLevelIds + level.id
                                },
                                label = { Text(level.nameAr, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        }
        item {
            Button(
                enabled = !submitting &&
                    displayName.trim().length >= 3 &&
                    bio.trim().length >= 30 &&
                    resolvedSubjects.isNotEmpty() &&
                    (publishedLevels.isEmpty() || selectedLevelIds.isNotEmpty()),
                onClick = {
                    submitting = true
                    errorMessage = null
                    scope.launch {
                        liveSessionsRepository.saveTeacherPage(
                            displayName = displayName,
                            photoUrl = photoUrl,
                            coverUrl = coverUrl,
                            bio = bio,
                            subjectIds = resolvedSubjects,
                            levelIds = selectedLevelIds.toList()
                        ).onSuccess { profile ->
                            onSuccess(profile, "تم إنشاء صفحة الأستاذ بنجاح.")
                        }.onFailure { err ->
                            errorMessage = ServerErrorMapper.toArabicMessage(err, "تعذر إنشاء صفحة الأستاذ؛ الخادم غير متاح.")
                        }
                        submitting = false
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("teacher_page_submit_button")
            ) {
                Text(
                    text = if (submitting) "جارٍ الحفظ..." else "إنشاء الصفحة والمتابعة",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeacherLiveStudioView(
    currentUid: String,
    publishedLevels: List<CurriculumNode>,
    publishedSubjects: List<CurriculumNode>,
    sessions: List<LiveSessionItem>,
    teacherVideos: List<TeacherVideoItem>,
    liveSessionsRepository: LiveSessionsRepository,
    teacherVideosRepository: TeacherVideosRepository,
    isOnline: Boolean,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onWatchLive: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var selectedLevelId by remember(publishedLevels) { mutableStateOf(publishedLevels.firstOrNull()?.id.orEmpty()) }
    var selectedSubjectId by remember(publishedSubjects) { mutableStateOf(publishedSubjects.firstOrNull()?.id.orEmpty()) }
    var subjectText by remember(publishedSubjects) {
        mutableStateOf(publishedSubjects.firstOrNull()?.nameAr.orEmpty())
    }
    var streamUrl by remember { mutableStateOf("") }
    var scheduleForLater by remember { mutableStateOf(false) }

    var videoTitle by remember { mutableStateOf("") }
    var videoDesc by remember { mutableStateOf("") }
    var videoUrl by remember { mutableStateOf("") }

    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var videoToConfirmRemove by remember { mutableStateOf<TeacherVideoItem?>(null) }

    val mySessions = sessions.filter { it.teacherUid == currentUid }
    val pendingVideos = AcademyRules.filterPendingDecisionForOwner(teacherVideos, currentUid)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("teacher_live_studio_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = listOf("الأكاديمية", "إدارة البث المباشر"),
                onCrumbClick = { index -> if (index == 0) onCrumbHome() },
                onBackClick = onBack
            )
        }
        if (!isOnline) {
            item { AcademyOfflineCard() }
        }
        errorMessage?.let { err ->
            item { AcademyErrorCard(message = err) }
        }
        feedbackMessage?.let { msg ->
            item {
                Surface(
                    color = SuccessColor.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SuccessColor.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().testTag("studio_feedback_banner")
                ) {
                    Text(msg, color = SuccessColor, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                }
            }
        }

        if (pendingVideos.isNotEmpty()) {
            item {
                Text(
                    text = "بانتظار قرارك (${pendingVideos.size})",
                    color = Purple,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.testTag("pending_decision_section")
                )
            }
            items(pendingVideos, key = { it.id }) { video ->
                PendingDecisionVideoCard(
                    video = video,
                    busy = busy,
                    onSave = {
                        busy = true
                        errorMessage = null
                        scope.launch {
                            teacherVideosRepository.decidePostLiveVideo(video.id, saveToPage = true)
                                .onSuccess { feedbackMessage = "تم حفظ التسجيل في صفحتك وإتاحته للتلاميذ." }
                                .onFailure { errorMessage = ServerErrorMapper.toArabicMessage(it, "تعذر حفظ الفيديو؛ الخادم غير متاح.") }
                            busy = false
                        }
                    },
                    onRequestRemove = { videoToConfirmRemove = video }
                )
            }
        }

        item {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.VideoCall, contentDescription = null, tint = ErrorColor)
                        Text("إنشاء بث مباشر عبر YouTube Live", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Text(
                        "أنشئ بثاً مجانياً على YouTube Live (أو رابطاً غير مدرج) وألصق الرابط هنا. يتم التسجيل تلقائياً لدى YouTube.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it.take(120) },
                        label = { Text("عنوان الحصة المباشرة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("live_title_input")
                    )
                    if (publishedLevels.isNotEmpty()) {
                        Text("المستوى:", color = TextPrimary, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            publishedLevels.forEach { lvl ->
                                FilterChip(
                                    selected = selectedLevelId == lvl.id,
                                    onClick = { selectedLevelId = lvl.id },
                                    label = { Text(lvl.nameAr, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    if (publishedSubjects.isNotEmpty()) {
                        Text("المادة:", color = TextPrimary, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            publishedSubjects.forEach { sub ->
                                FilterChip(
                                    selected = selectedSubjectId == sub.id,
                                    onClick = {
                                        selectedSubjectId = sub.id
                                        subjectText = sub.nameAr
                                    },
                                    label = { Text(sub.nameAr, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = subjectText,
                        onValueChange = { subjectText = it.take(60) },
                        label = { Text("اسم المادة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("live_subject_input")
                    )
                    OutlinedTextField(
                        value = streamUrl,
                        onValueChange = { streamUrl = it.take(500) },
                        label = { Text("رابط البث (https://youtube.com/live/...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("live_url_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("جدولة لموعد لاحق (+ ساعة واحدة)", color = TextPrimary, fontSize = 13.sp)
                        Switch(
                            checked = scheduleForLater,
                            onCheckedChange = { scheduleForLater = it },
                            modifier = Modifier.testTag("live_schedule_toggle")
                        )
                    }
                    Button(
                        enabled = !busy && title.trim().length >= 3 && AcademyUrlHelper.isValidHttpsMediaUrl(streamUrl),
                        onClick = {
                            busy = true
                            errorMessage = null
                            feedbackMessage = null
                            val startsAt = if (scheduleForLater) System.currentTimeMillis() + 3_600_000L else null
                            scope.launch {
                                liveSessionsRepository.createLiveSession(
                                    title = title,
                                    levelId = selectedLevelId,
                                    subjectId = selectedSubjectId,
                                    subjectName = subjectText,
                                    streamUrl = streamUrl,
                                    startsAtMillis = startsAt
                                ).onSuccess { created ->
                                    title = ""
                                    streamUrl = ""
                                    feedbackMessage = "تم إنشاء البث بحالة: ${LiveSessionStatus.fromWire(created.status).labelAr}."
                                }.onFailure { err ->
                                    errorMessage = ServerErrorMapper.toArabicMessage(err, "تعذر إنشاء البث المباشر؛ الخادم غير متاح.")
                                }
                                busy = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("live_create_button")
                    ) {
                        Text(if (busy) "جارٍ التنفيذ..." else "إنشاء البث", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (mySessions.isNotEmpty()) {
            item {
                Text("بثوثي (${mySessions.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            items(mySessions, key = { it.id }) { session ->
                val statusEnum = LiveSessionStatus.fromWire(session.status)
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth().testTag("studio_session_card_${session.id}")
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(session.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            text = "الحالة: ${statusEnum.labelAr} • ${session.subject.ifBlank { "عام" }}",
                            color = if (statusEnum == LiveSessionStatus.LIVE) ErrorColor else Teal,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (statusEnum == LiveSessionStatus.SCHEDULED) {
                                Button(
                                    enabled = !busy,
                                    onClick = {
                                        busy = true
                                        errorMessage = null
                                        scope.launch {
                                            liveSessionsRepository.updateLiveSessionStatus(
                                                session.id,
                                                statusEnum,
                                                LiveSessionStatus.LIVE
                                            ).onSuccess {
                                                feedbackMessage = "تم بدء البث المباشر الآن."
                                            }.onFailure {
                                                errorMessage = ServerErrorMapper.toArabicMessage(it, "تعذر بدء البث؛ الخادم غير متاح.")
                                            }
                                            busy = false
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("live_go_live_button_${session.id}")
                                ) {
                                    Text("بدء البث الآن", color = Color.White, fontSize = 12.sp)
                                }
                            }
                            if (statusEnum == LiveSessionStatus.SCHEDULED || statusEnum == LiveSessionStatus.LIVE) {
                                OutlinedButton(
                                    enabled = !busy,
                                    onClick = {
                                        busy = true
                                        errorMessage = null
                                        scope.launch {
                                            liveSessionsRepository.updateLiveSessionStatus(
                                                session.id,
                                                statusEnum,
                                                LiveSessionStatus.ENDED
                                            ).onSuccess {
                                                feedbackMessage = "انتهى البث وتحول تلقائياً إلى فيديو مسجل بانتظار قرارك."
                                            }.onFailure {
                                                errorMessage = ServerErrorMapper.toArabicMessage(it, "تعذر إنهاء البث؛ الخادم غير متاح.")
                                            }
                                            busy = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("live_end_button_${session.id}")
                                ) {
                                    Icon(Icons.Filled.StopCircle, contentDescription = null, tint = ErrorColor, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(4.dp))
                                    Text("إنهاء البث", color = ErrorColor, fontSize = 12.sp)
                                }
                            }
                            TextButton(
                                onClick = { onWatchLive(session.id) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("معاينة", color = Blue, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        item {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = Teal)
                        Text("نشر فيديو مسجل مباشرة", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    OutlinedTextField(
                        value = videoTitle,
                        onValueChange = { videoTitle = it.take(120) },
                        label = { Text("عنوان الفيديو") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("upload_video_title_input")
                    )
                    OutlinedTextField(
                        value = videoDesc,
                        onValueChange = { videoDesc = it.take(600) },
                        label = { Text("وصف مختصر") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth().testTag("upload_video_desc_input")
                    )
                    OutlinedTextField(
                        value = videoUrl,
                        onValueChange = { videoUrl = it.take(500) },
                        label = { Text("رابط الفيديو (https://)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("upload_video_url_input")
                    )
                    Button(
                        enabled = !busy && videoTitle.trim().length >= 3 && AcademyUrlHelper.isValidHttpsMediaUrl(videoUrl),
                        onClick = {
                            busy = true
                            errorMessage = null
                            scope.launch {
                                teacherVideosRepository.publishRecordedVideo(
                                    title = videoTitle,
                                    description = videoDesc,
                                    sourceUrl = videoUrl,
                                    levelId = selectedLevelId,
                                    subjectId = selectedSubjectId
                                ).onSuccess {
                                    videoTitle = ""
                                    videoDesc = ""
                                    videoUrl = ""
                                    feedbackMessage = "تم نشر الفيديو المسجل في صفحتك."
                                }.onFailure { err ->
                                    errorMessage = ServerErrorMapper.toArabicMessage(err, "تعذر نشر الفيديو؛ الخادم غير متاح.")
                                }
                                busy = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Teal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("upload_video_submit_button")
                    ) {
                        Text("نشر في صفحتي", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    videoToConfirmRemove?.let { target ->
        RemoveVideoConfirmationDialog(
            video = target,
            busy = busy,
            onConfirm = {
                busy = true
                errorMessage = null
                scope.launch {
                    teacherVideosRepository.decidePostLiveVideo(target.id, saveToPage = false)
                        .onSuccess { feedbackMessage = "تمت إزالة تسجيل البث ولن يظهر للتلاميذ." }
                        .onFailure { errorMessage = ServerErrorMapper.toArabicMessage(it, "تعذر إزالة الفيديو؛ الخادم غير متاح.") }
                    videoToConfirmRemove = null
                    busy = false
                }
            },
            onDismiss = { if (!busy) videoToConfirmRemove = null }
        )
    }
}

@Composable
internal fun PendingDecisionVideoCard(
    video: TeacherVideoItem,
    busy: Boolean,
    onSave: () -> Unit,
    onRequestRemove: () -> Unit
) {
    Surface(
        color = Purple.copy(alpha = 0.08f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Purple.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pending_video_card_${video.id}")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("بانتظار قرارك", color = Purple, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("• ${TeacherVideoOrigin.fromWire(video.origin).labelAr}", color = TextMuted, fontSize = 12.sp)
            }
            Text(video.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(
                "هذا الفيديو مخفي عن التلاميذ حتى تقرر حفظه في صفحتك أو إزالته.",
                color = TextMuted,
                fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    enabled = !busy,
                    onClick = onSave,
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessColor),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("video_save_button_${video.id}")
                ) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("حفظ في صفحتي", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = onRequestRemove,
                    border = BorderStroke(1.dp, ErrorColor),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("video_remove_button_${video.id}")
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = ErrorColor, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("إزالة", color = ErrorColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun RemoveVideoConfirmationDialog(
    video: TeacherVideoItem,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تأكيد إزالة الفيديو") },
        text = {
            Text(
                "هل أنت متأكد من إزالة تسجيل «${video.title}»؟ لن يتمكن التلاميذ من مشاهدته بعد الإزالة.",
                color = TextPrimary,
                fontSize = 13.sp
            )
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = onConfirm,
                modifier = Modifier.testTag("video_remove_confirm_button")
            ) {
                Text("تأكيد الإزالة", color = ErrorColor, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("إلغاء")
            }
        },
        modifier = Modifier.testTag("video_remove_confirm_dialog")
    )
}

@Composable
internal fun LiveWatchView(
    session: LiveSessionItem?,
    reactionsRepository: ReactionsRepository,
    currentUid: String?,
    isOnline: Boolean,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onOpenTeacher: (String) -> Unit
) {
    val context = LocalContext.current
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("live_watch_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = listOf("الأكاديمية", "البث المباشر", session?.title ?: "غير متاح"),
                onCrumbClick = { index -> if (index == 0) onCrumbHome() },
                onBackClick = onBack
            )
        }
        if (!isOnline) {
            item { AcademyOfflineCard() }
        }
        errorMessage?.let { err ->
            item { AcademyErrorCard(message = err) }
        }

        if (session == null) {
            item {
                AcademyEmptyCard(
                    title = "البث غير متاح",
                    subtitle = "قد يكون البث قد انتهى أو أزاله الأستاذ.",
                    testTag = "live_watch_missing"
                )
            }
        } else {
            val statusEnum = LiveSessionStatus.fromWire(session.status)
            val isPlayable = AcademyUrlHelper.isPlayableInAppMediaUrl(session.streamUrl)
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = if (statusEnum == LiveSessionStatus.LIVE) Icons.Filled.LiveTv else Icons.Filled.Schedule,
                                contentDescription = null,
                                tint = if (statusEnum == LiveSessionStatus.LIVE) ErrorColor else Blue
                            )
                            Text(
                                text = statusEnum.labelAr,
                                color = if (statusEnum == LiveSessionStatus.LIVE) ErrorColor else Blue,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            if (session.subject.isNotBlank()) {
                                Text("• ${session.subject}", color = Teal, fontSize = 13.sp)
                            }
                        }

                        Text(session.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)

                        if (session.startsAtMillis != null) {
                            val formatted = remember(session.startsAtMillis) {
                                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                    .format(Date(session.startsAtMillis))
                            }
                            Text("الموعد: $formatted", color = TextMuted, fontSize = 12.sp)
                        }

                        if (session.teacherUid.isNotBlank()) {
                            Text(
                                text = "الأستاذ: ${session.teacherName.ifBlank { session.teacherUid }} (عرض الصفحة)",
                                color = Blue,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { onOpenTeacher(session.teacherUid) }
                                    .padding(vertical = 12.dp)
                                    .testTag("live_watch_teacher_link")
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.linearGradient(listOf(Color(0xFF0F172A), Color(0xFF1E293B)))
                                )
                                .clickable {
                                    if (session.streamUrl.isBlank() || !SafeIntentHelper.openExternalHttpsUrl(context, session.streamUrl)) {
                                        errorMessage = "رابط البث غير صالح أو لا يوجد تطبيق لفتحه."
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isPlayable) {
                                val exoPlayer = remember(context, session.streamUrl) {
                                    ExoPlayer.Builder(context).build().apply {
                                        setMediaItem(MediaItem.fromUri(Uri.parse(session.streamUrl)))
                                        prepare()
                                        playWhenReady = true
                                    }
                                }
                                DisposableEffect(exoPlayer) {
                                    onDispose { exoPlayer.release() }
                                }
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            player = exoPlayer
                                            useController = true
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(if (statusEnum == LiveSessionStatus.LIVE) ErrorColor else Blue),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (statusEnum == LiveSessionStatus.LIVE) Icons.Filled.LiveTv else Icons.Filled.Schedule,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    Text(
                                        text = if (session.streamUrl.isBlank()) "غرفة بث مباشر داخل المنصة" else "بث مباشر آمن",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = if (session.streamUrl.isBlank()) "تابع الشرح وتفاعل مع الأستاذ مباشرة" else session.streamUrl,
                                        color = Color.White.copy(alpha = 0.7f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }

                        if (session.streamUrl.isNotBlank()) {
                            Button(
                                onClick = {
                                    if (!SafeIntentHelper.openExternalHttpsUrl(context, session.streamUrl)) {
                                        errorMessage = "تعذر فتح رابط البث على هذا الجهاز."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("live_watch_open_url_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("فتح رابط البث", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item {
                Text("تفاعلات التلاميذ", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                ReactionsBar(
                    targetId = session.id,
                    targetType = "live",
                    reactionsRepository = reactionsRepository,
                    currentUid = currentUid,
                    onError = { errorMessage = it }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeacherProfileView(
    teacherUid: String,
    teacher: TeacherProfileItem?,
    currentUid: String?,
    userRole: String,
    videos: List<TeacherVideoItem>,
    liveSessions: List<LiveSessionItem>,
    subjectNamesById: Map<String, String>,
    teacherVideosRepository: TeacherVideosRepository,
    reactionsRepository: ReactionsRepository,
    isOnline: Boolean,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onOpenStudio: () -> Unit,
    onWatchLive: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isOwner = currentUid == teacherUid && userRole == "teacher"
    var selectedTab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var videoToConfirmRemove by remember { mutableStateOf<TeacherVideoItem?>(null) }

    val savedVideos = remember(videos) { AcademyRules.filterSavedVideosForAudience(videos) }
    val pendingOwnerVideos = remember(videos, isOwner, teacherUid) {
        if (isOwner) AcademyRules.filterPendingDecisionForOwner(videos, teacherUid) else emptyList()
    }
    val teacherUpcomingLives = remember(liveSessions, teacherUid) {
        liveSessions.filter {
            it.teacherUid == teacherUid &&
                it.status in setOf(LiveSessionStatus.SCHEDULED.wireValue, LiveSessionStatus.LIVE.wireValue)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("teacher_profile_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = listOf("الأكاديمية", "الأساتذة", teacher?.displayName ?: "صفحة الأستاذ"),
                onCrumbClick = { index -> if (index == 0) onCrumbHome() },
                onBackClick = onBack
            )
        }
        if (!isOnline) {
            item { AcademyOfflineCard() }
        }
        errorMessage?.let { err ->
            item { AcademyErrorCard(message = err) }
        }
        feedbackMessage?.let { msg ->
            item {
                Surface(
                    color = SuccessColor.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SuccessColor.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, color = SuccessColor, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                }
            }
        }

        if (teacher == null) {
            item {
                AcademyEmptyCard(
                    title = "الصفحة غير منشورة",
                    subtitle = "لم ينشئ الأستاذ صفحته بعد أو أنها غير منشورة حالياً.",
                    testTag = "teacher_profile_not_found"
                )
            }
        } else {
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                        ) {
                            val validCover = teacher.coverUrl?.takeIf { AcademyUrlHelper.isValidHttpsMediaUrl(it) }
                            if (validCover != null) {
                                AsyncImage(
                                    model = validCover,
                                    contentDescription = "غلاف الأستاذ",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Brush.linearGradient(listOf(Blue, Purple)))
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            val validPhoto = teacher.photoUrl?.takeIf { AcademyUrlHelper.isValidHttpsMediaUrl(it) }
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(ImiSurface)
                                    .border(3.dp, ImiSurface, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (validPhoto != null) {
                                    AsyncImage(
                                        model = validPhoto,
                                        contentDescription = teacher.displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Filled.Person, contentDescription = null, tint = Blue, modifier = Modifier.size(36.dp))
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(teacher.displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                            Text(teacher.headline.ifBlank { "أستاذ معتمد" }, color = Teal, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            if (teacher.bio.isNotBlank()) {
                                Text(teacher.bio, color = TextMuted, fontSize = 13.sp)
                            }
                            if (teacher.subjects.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    teacher.subjects.forEach { subj ->
                                        Surface(
                                            color = Blue.copy(alpha = 0.1f),
                                            shape = RoundedCornerShape(20.dp)
                                        ) {
                                            Text(
                                                text = subjectNamesById[subj] ?: subj,
                                                color = Blue,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (isOwner) {
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = onOpenStudio,
                                    colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("teacher_profile_open_studio_button")
                                ) {
                                    Icon(Icons.Filled.VideoCall, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("إدارة البث والفيديوهات", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            if (isOwner && pendingOwnerVideos.isNotEmpty()) {
                item {
                    Text(
                        text = "تسجيلات بانتظار قرارك (${pendingOwnerVideos.size})",
                        color = Purple,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
                items(pendingOwnerVideos, key = { "pending_${it.id}" }) { video ->
                    PendingDecisionVideoCard(
                        video = video,
                        busy = busy,
                        onSave = {
                            busy = true
                            errorMessage = null
                            scope.launch {
                                teacherVideosRepository.decidePostLiveVideo(video.id, saveToPage = true)
                                    .onSuccess { feedbackMessage = "تم حفظ الفيديو في صفحتك." }
                                    .onFailure { errorMessage = ServerErrorMapper.toArabicMessage(it, "تعذر الحفظ؛ الخادم غير متاح.") }
                                busy = false
                            }
                        },
                        onRequestRemove = { videoToConfirmRemove = video }
                    )
                }
            }

            item {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("الفيديوهات المحفوظة (${savedVideos.size})", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("teacher_tab_saved_videos")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("البث القادم (${teacherUpcomingLives.size})", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("teacher_tab_upcoming_live")
                    )
                }
            }

            if (selectedTab == 0) {
                if (savedVideos.isEmpty()) {
                    item {
                        AcademyEmptyCard(
                            title = "لم تُنشر بعد",
                            subtitle = "لا توجد فيديوهات محفوظة في صفحة هذا الأستاذ حالياً.",
                            testTag = "teacher_empty_saved_videos"
                        )
                    }
                } else {
                    items(savedVideos, key = { it.id }) { video ->
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("teacher_saved_video_${video.id}")
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = SuccessColor, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = TeacherVideoOrigin.fromWire(video.origin).labelAr,
                                        color = Teal,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(video.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                if (video.description.isNotBlank()) {
                                    Text(video.description, color = TextMuted, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (!SafeIntentHelper.openExternalHttpsUrl(context, video.sourceUrl)) {
                                            errorMessage = "تعذر فتح رابط الفيديو على هذا الجهاز."
                                        }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("مشاهدة الفيديو", color = Blue, fontSize = 12.sp)
                                }
                                ReactionsBar(
                                    targetId = video.id,
                                    targetType = "video",
                                    reactionsRepository = reactionsRepository,
                                    currentUid = currentUid,
                                    onError = { errorMessage = it }
                                )
                            }
                        }
                    }
                }
            } else {
                if (teacherUpcomingLives.isEmpty()) {
                    item {
                        AcademyEmptyCard(
                            title = "لا يوجد بث قادم",
                            subtitle = "لم يجدول هذا الأستاذ بثاً مباشراً جديداً بعد.",
                            testTag = "teacher_empty_upcoming_live"
                        )
                    }
                } else {
                    items(teacherUpcomingLives, key = { it.id }) { session ->
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("teacher_upcoming_live_${session.id}")
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiveSessionOverviewCard(
                                    session = session,
                                    onClick = { onWatchLive(session.id) }
                                )
                                ReactionsBar(
                                    targetId = session.id,
                                    targetType = "live",
                                    reactionsRepository = reactionsRepository,
                                    currentUid = currentUid,
                                    onError = { errorMessage = it }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    videoToConfirmRemove?.let { target ->
        RemoveVideoConfirmationDialog(
            video = target,
            busy = busy,
            onConfirm = {
                busy = true
                errorMessage = null
                scope.launch {
                    teacherVideosRepository.decidePostLiveVideo(target.id, saveToPage = false)
                        .onSuccess { feedbackMessage = "تمت إزالة الفيديو من صفحتك." }
                        .onFailure { errorMessage = ServerErrorMapper.toArabicMessage(it, "تعذر الإزالة؛ الخادم غير متاح.") }
                    videoToConfirmRemove = null
                    busy = false
                }
            },
            onDismiss = { if (!busy) videoToConfirmRemove = null }
        )
    }
}
