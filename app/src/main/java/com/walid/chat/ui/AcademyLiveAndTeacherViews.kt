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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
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
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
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
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private fun studioUnavailableNotice(language: AppLanguage): String = when (language) {
    AppLanguage.ARABIC -> "إنشاء البث المباشر ورفع الدروس المسجلة غير متاحين حالياً من التطبيق لعدم توفر مسارات الخادم في /api/v1."
    AppLanguage.FRENCH -> "La création de directs et l'envoi de vidéos ne sont pas disponibles car les routes /api/v1 correspondantes sont absentes du serveur."
    AppLanguage.SPANISH -> "La creación de directos y la subida de vídeos no están disponibles porque faltan esas rutas en /api/v1."
    AppLanguage.GERMAN -> "Live-Streams und Video-Uploads sind derzeit nicht verfügbar, da entsprechende /api/v1-Endpunkte fehlen."
    AppLanguage.TURKISH -> "İlgili /api/v1 sunucu uç noktaları bulunmadığından canlı yayın oluşturma ve video yükleme şu anda kullanılamıyor."
    AppLanguage.ENGLISH -> "Creating live sessions and uploading recorded videos are unavailable because those /api/v1 endpoints are not present on the server."
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateTeacherPageView(
    initialDisplayName: String,
    existingProfile: TeacherProfileItem?,
    publishedSubjects: List<CurriculumNode>,
    publishedLevels: List<CurriculumNode>,
    liveSessionsRepository: LiveSessionsRepository,
    isOnline: Boolean,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onSuccess: (TeacherProfileItem, String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current

    val resolvedDisplayName = remember(existingProfile, initialDisplayName) {
        existingProfile?.displayName?.takeIf { it.isNotBlank() } ?: initialDisplayName.trim()
    }
    var bio by remember(existingProfile) { mutableStateOf(existingProfile?.bio.orEmpty()) }
    var selectedSubjectIds by remember(existingProfile, publishedSubjects) {
        val validIds = publishedSubjects.map { it.id }.toSet()
        mutableStateOf(existingProfile?.subjects?.filter { it in validIds }?.toSet().orEmpty())
    }
    var selectedLevelIds by remember(publishedLevels) {
        mutableStateOf(emptySet<String>())
    }
    var contentAgreed by remember { mutableStateOf(false) }
    var childSafetyAgreed by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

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
                crumbs = listOf(strings.academyTitle, strings.academyMandatoryPageHeadline),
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
                    text = strings.academyMandatoryPageHeadline,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
                Text(
                    text = strings.academySubtitle,
                    color = TextMuted,
                    fontSize = 13.sp
                )
            }
        }
        if (resolvedDisplayName.isNotBlank()) {
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("teacher_page_account_name_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Person, contentDescription = null, tint = Blue)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(strings.academyTeacherNameLabel, color = TextMuted, fontSize = 11.sp)
                            Text(resolvedDisplayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(1200) },
                label = { Text(strings.academyTeacherBioLabel) },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("teacher_page_bio_input")
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    strings.academyTeacherSubjectsLabel,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (publishedSubjects.isEmpty()) {
                    Text(strings.academyNoPublishedChildrenDesc, color = TextMuted, fontSize = 12.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        publishedSubjects.forEach { subject ->
                            val selected = subject.id in selectedSubjectIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedSubjectIds = if (selected) selectedSubjectIds - subject.id else selectedSubjectIds + subject.id
                                },
                                label = { Text(subject.localizedTitle(language), fontSize = 12.sp) },
                                modifier = Modifier.testTag("teacher_page_subject_chip_${subject.id}")
                            )
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    strings.academyTeacherLevelsLabel,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (publishedLevels.isEmpty()) {
                    Text(strings.academyNoPublishedLevelsDesc, color = TextMuted, fontSize = 12.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        publishedLevels.forEach { level ->
                            val selected = level.id in selectedLevelIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedLevelIds = if (selected) selectedLevelIds - level.id else selectedLevelIds + level.id
                                },
                                label = { Text(level.localizedTitle(language), fontSize = 12.sp) },
                                modifier = Modifier.testTag("teacher_page_level_chip_${level.id}")
                            )
                        }
                    }
                }
            }
        }
        item {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { contentAgreed = !contentAgreed }
                    ) {
                        Checkbox(
                            checked = contentAgreed,
                            onCheckedChange = { contentAgreed = it },
                            modifier = Modifier.testTag("teacher_page_content_agreement")
                        )
                        Text(strings.academyContentAgreementLabel, color = TextPrimary, fontSize = 12.sp)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { childSafetyAgreed = !childSafetyAgreed }
                    ) {
                        Checkbox(
                            checked = childSafetyAgreed,
                            onCheckedChange = { childSafetyAgreed = it },
                            modifier = Modifier.testTag("teacher_page_safety_agreement")
                        )
                        Text(strings.academyChildSafetyAgreementLabel, color = TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            val formReady = bio.trim().length in 30..1200 &&
                selectedSubjectIds.isNotEmpty() &&
                selectedLevelIds.isNotEmpty() &&
                contentAgreed &&
                childSafetyAgreed
            Button(
                enabled = !submitting && formReady,
                onClick = {
                    submitting = true
                    errorMessage = null
                    scope.launch {
                        liveSessionsRepository.saveTeacherPage(
                            displayName = resolvedDisplayName,
                            bio = bio,
                            subjectIds = selectedSubjectIds.toList(),
                            levelIds = selectedLevelIds.toList(),
                            contentAgreement = contentAgreed,
                            childSafetyAgreement = childSafetyAgreed
                        ).onSuccess { profile ->
                            onSuccess(profile, strings.profileSavedSuccess)
                        }.onFailure { err ->
                            errorMessage = ServerErrorMapper.toLocalizedMessage(
                                err,
                                language,
                                strings.academyServerErrorFallback
                            )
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
                    text = if (submitting) strings.loadingLabel else strings.academySaveTeacherPageBtn,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
internal fun TeacherLiveStudioView(
    currentUid: String,
    sessions: List<LiveSessionItem>,
    teacherVideos: List<TeacherVideoItem>,
    isOnline: Boolean,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onWatchLive: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val mySessions = remember(sessions, currentUid) {
        sessions.filter { it.teacherUid == currentUid }
    }
    val myVideos = remember(teacherVideos, currentUid) {
        teacherVideos.filter { it.teacherUid == currentUid }
    }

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
                crumbs = listOf(strings.academyTitle, strings.academyLiveStudioTitle),
                onCrumbClick = { index -> if (index == 0) onCrumbHome() },
                onBackClick = onBack
            )
        }
        if (!isOnline) {
            item { AcademyOfflineCard() }
        }
        item {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_backend_unavailable_banner")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = Blue)
                    Text(
                        text = studioUnavailableNotice(language),
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (mySessions.isEmpty() && myVideos.isEmpty()) {
            item {
                AcademyEmptyCard(
                    title = strings.academyNotPublishedYet,
                    subtitle = strings.academyNoLiveSessions,
                    testTag = "studio_empty_state"
                )
            }
        }

        if (mySessions.isNotEmpty()) {
            item {
                Text("${strings.academyLiveTab} (${mySessions.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            items(mySessions, key = { it.id }) { session ->
                LiveSessionOverviewCard(
                    session = session,
                    onClick = { onWatchLive(session.id) }
                )
            }
        }

        if (myVideos.isNotEmpty()) {
            item {
                Text("${strings.academySavedVideosTab} (${myVideos.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            items(myVideos, key = { it.id }) { video ->
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_video_card_${video.id}")
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(video.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        if (video.description.isNotBlank()) {
                            Text(video.description, color = TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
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
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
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
                crumbs = listOf(strings.academyTitle, strings.academyLiveTab, session?.title ?: strings.academyNotPublishedYet),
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
                    title = strings.academyNotPublishedYet,
                    subtitle = strings.academyNoLiveSessions,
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
                                text = statusEnum.localizedLabel(strings),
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
                            val formatted = remember(session.startsAtMillis, language) {
                                DateFormat.getDateTimeInstance(
                                    DateFormat.MEDIUM,
                                    DateFormat.SHORT,
                                    Locale.forLanguageTag(language.code)
                                ).format(Date(session.startsAtMillis))
                            }
                            Text(formatted, color = TextMuted, fontSize = 12.sp)
                        }

                        if (session.teacherUid.isNotBlank()) {
                            Text(
                                text = "${session.teacherName.ifBlank { session.teacherUid }} • ${strings.reelsMyPageBtn}",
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
                                        errorMessage = strings.mediaErrorUnreadable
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
                                        text = statusEnum.localizedLabel(strings),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    if (session.streamUrl.isNotBlank()) {
                                        Text(
                                            text = session.streamUrl,
                                            color = Color.White.copy(alpha = 0.7f),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }

                        if (session.streamUrl.isNotBlank()) {
                            Button(
                                onClick = {
                                    if (!SafeIntentHelper.openExternalHttpsUrl(context, session.streamUrl)) {
                                        errorMessage = strings.mediaErrorUnreadable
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
                                Text(strings.academyLiveWatchOpenUrlBtn, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item {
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
    videos: List<TeacherVideoItem>,
    liveSessions: List<LiveSessionItem>,
    subjectNamesById: Map<String, String>,
    reactionsRepository: ReactionsRepository,
    isOnline: Boolean,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onWatchLive: (String) -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val savedVideos = remember(videos) { AcademyRules.filterSavedVideosForAudience(videos) }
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
                crumbs = listOf(strings.academyTitle, strings.academyTeachersTab, teacher?.displayName ?: strings.reelsMyPageTitle),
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

        if (teacher == null) {
            item {
                AcademyEmptyCard(
                    title = strings.academyNotPublishedYet,
                    subtitle = strings.academyNoTeachersYet,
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
                                    contentDescription = teacher.displayName,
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
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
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
                            Text(
                                teacher.headline.ifBlank { strings.academyTeacherHeadlineDefault },
                                color = Teal,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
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
                        }
                    }
                }
            }

            item {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("${strings.academySavedVideosTab} (${savedVideos.size})", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("teacher_tab_saved_videos")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("${strings.academyUpcomingLiveTab} (${teacherUpcomingLives.size})", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("teacher_tab_upcoming_live")
                    )
                }
            }

            if (selectedTab == 0) {
                if (savedVideos.isEmpty()) {
                    item {
                        AcademyEmptyCard(
                            title = strings.academyNotPublishedYet,
                            subtitle = strings.academyNoLessonsDesc,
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
                                        text = TeacherVideoOrigin.fromWire(video.origin).localizedLabel(strings),
                                        color = Teal,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(video.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                if (video.description.isNotBlank()) {
                                    Text(video.description, color = TextMuted, fontSize = 12.sp)
                                }
                                if (video.sourceUrl.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!SafeIntentHelper.openExternalHttpsUrl(context, video.sourceUrl)) {
                                                errorMessage = strings.mediaErrorUnreadable
                                            }
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(strings.academyLiveWatchOpenUrlBtn, color = Blue, fontSize = 12.sp)
                                    }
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
                            title = strings.academyNotPublishedYet,
                            subtitle = strings.academyNoLiveSessions,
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
}
