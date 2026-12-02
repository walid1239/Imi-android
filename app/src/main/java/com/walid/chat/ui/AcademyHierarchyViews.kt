package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.LiveSessionItem
import com.walid.chat.data.model.LiveSessionStatus
import com.walid.chat.data.model.TeacherApplicationItem
import com.walid.chat.data.model.TeacherProfileItem
import com.walid.chat.data.model.TeacherVideoItem
import com.walid.chat.data.repository.AcademyHierarchy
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

@Composable
internal fun AcademyLevelsView(
    rootLevels: List<CurriculumNode>,
    liveSessions: List<LiveSessionItem>,
    teachers: List<TeacherProfileItem>,
    userRole: String,
    currentUid: String?,
    ownTeacherPage: TeacherProfileItem?,
    pendingOwnerVideos: List<TeacherVideoItem>,
    isLoadingNodes: Boolean,
    isOnline: Boolean,
    errorMessage: String?,
    actionFeedback: String?,
    selectedSection: AcademyHomeSection,
    onSelectSection: (AcademyHomeSection) -> Unit,
    onOpenLevel: (CurriculumNode) -> Unit,
    onStartLiveClick: () -> Unit,
    onOpenOwnTeacherPage: () -> Unit,
    onOpenTeacherProfile: (String) -> Unit,
    onWatchLive: (String) -> Unit,
    onCreateTeacherPage: () -> Unit,
    onAdminPublishCurriculum: () -> Unit,
    onOpenPreviewMode: (() -> Unit)? = null
) {
    val activeLives = liveSessions.filter { it.status == LiveSessionStatus.LIVE.wireValue }
    val upcomingLives = liveSessions.filter { it.status == LiveSessionStatus.SCHEDULED.wireValue }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("academy_levels_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = listOf("الأكاديمية"),
                onCrumbClick = {}
            )
        }

        if (onOpenPreviewMode != null) {
            item {
                Surface(
                    color = Blue.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Blue.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("academy_preview_prompt_card")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "معاينة الشاشات الخمس (Preview)",
                                color = Blue,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "استعرض التسلسل الهرمي، البث المباشر، وصفحة الأستاذ.",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Button(
                            onClick = onOpenPreviewMode,
                            colors = ButtonDefaults.buttonColors(containerColor = Blue),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("academy_preview_mode_toggle")
                        ) {
                            Text("معاينة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (!isOnline) {
            item { AcademyOfflineCard() }
        }

        if (!errorMessage.isNullOrBlank()) {
            item { AcademyErrorCard(message = errorMessage) }
        }

        if (!actionFeedback.isNullOrBlank()) {
            item {
                Surface(
                    color = SuccessColor.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SuccessColor.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().testTag("academy_action_feedback")
                ) {
                    Text(
                        text = actionFeedback,
                        color = SuccessColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        item {
            AcademySectionTabs(
                selectedSection = selectedSection,
                onSelectSection = onSelectSection
            )
        }

        when (selectedSection) {
            AcademyHomeSection.LEVELS -> {
                item {
                    Text(
                        text = "المستويات الدراسية",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
                when {
                    isLoadingNodes -> {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp)
                                    .testTag("academy_loading_indicator"),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = Blue)
                            }
                        }
                    }

                    rootLevels.isEmpty() -> {
                        item {
                            AcademyEmptyCard(
                                title = "لم تُنشر بعد",
                                subtitle = "لا توجد مستويات منشورة في المنهاج حالياً.",
                                testTag = "academy_empty_levels"
                            )
                        }
                    }

                    else -> {
                        items(rootLevels, key = { it.id }) { level ->
                            LargeLevelCard(
                                node = level,
                                onClick = { onOpenLevel(level) }
                            )
                        }
                    }
                }
            }

            AcademyHomeSection.LIVE -> {
                item {
                    SimpleTeacherLiveCard(
                        ownTeacherPage = ownTeacherPage,
                        pendingDecisionCount = pendingOwnerVideos.size,
                        onStartLiveClick = onStartLiveClick,
                        onOpenOwnTeacherPage = onOpenOwnTeacherPage,
                        onCreateTeacherPage = onCreateTeacherPage
                    )
                }

                item {
                    Text(
                        text = "مباشر الآن",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                }

                if (activeLives.isEmpty()) {
                    item {
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier.fillMaxWidth().testTag("academy_empty_live_now")
                        ) {
                            Text(
                                text = "لا يوجد بث مباشر جارٍ الآن.",
                                color = TextMuted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(activeLives, key = { it.id }) { session ->
                        LiveSessionOverviewCard(
                            session = session,
                            onClick = { onWatchLive(session.id) }
                        )
                    }
                }

                item {
                    Text(
                        text = "قادم",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                }

                if (upcomingLives.isEmpty()) {
                    item {
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier.fillMaxWidth().testTag("academy_empty_upcoming_live")
                        ) {
                            Text(
                                text = "لا توجد حصص مجدولة قادمة حالياً.",
                                color = TextMuted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(upcomingLives, key = { it.id }) { session ->
                        LiveSessionOverviewCard(
                            session = session,
                            onClick = { onWatchLive(session.id) }
                        )
                    }
                }
            }

            AcademyHomeSection.TEACHERS -> {
                item {
                    SimpleTeacherDirectoryActionCard(
                        ownTeacherPage = ownTeacherPage,
                        onOpenOwnTeacherPage = onOpenOwnTeacherPage,
                        onCreateTeacherPage = onCreateTeacherPage
                    )
                }

                item {
                    Text(
                        text = "قائمة الأساتذة والمعلمين",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                }

                if (teachers.isEmpty()) {
                    item {
                        AcademyEmptyCard(
                            title = "لم تُنشر بعد",
                            subtitle = "لا توجد صفحات أساتذة منشورة حالياً.",
                            testTag = "academy_empty_teachers"
                        )
                    }
                } else {
                    items(teachers, key = { it.uid }) { teacher ->
                        TeacherDirectoryCard(
                            teacher = teacher,
                            onClick = { onOpenTeacherProfile(teacher.uid) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleTeacherLiveCard(
    ownTeacherPage: TeacherProfileItem?,
    pendingDecisionCount: Int,
    onStartLiveClick: () -> Unit,
    onOpenOwnTeacherPage: () -> Unit,
    onCreateTeacherPage: () -> Unit
) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.weight(1f)) {
                    Text("استوديو البث المباشر", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("أنشئ صفحتك وابدأ البث المباشر فوراً بكل سهولة", color = TextMuted, fontSize = 12.sp)
                }
                Icon(Icons.Filled.VideoCall, contentDescription = null, tint = ErrorColor)
            }

            if (pendingDecisionCount > 0) {
                Surface(
                    color = Purple.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Purple.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenOwnTeacherPage() }
                        .testTag("academy_pending_decision_alert")
                ) {
                    Text(
                        text = "بانتظار قرارك: لديك $pendingDecisionCount بث منتهٍ جاهز للحفظ أو الإزالة",
                        color = Purple,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (ownTeacherPage != null && ownTeacherPage.published) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartLiveClick,
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("academy_start_live_button")
                    ) {
                        Icon(Icons.Filled.VideoCall, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("ابدأ بثاً", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = onOpenOwnTeacherPage,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("academy_my_teacher_page_button")
                    ) {
                        Text("صفحتي", fontSize = 13.sp)
                    }
                }
            } else {
                Button(
                    onClick = onCreateTeacherPage,
                    colors = ButtonDefaults.buttonColors(containerColor = Blue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("academy_create_teacher_page_button")
                ) {
                    Icon(Icons.Filled.School, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("إنشاء صفحة الأستاذ والبدء", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SimpleTeacherDirectoryActionCard(
    ownTeacherPage: TeacherProfileItem?,
    onOpenOwnTeacherPage: () -> Unit,
    onCreateTeacherPage: () -> Unit
) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Filled.Person, contentDescription = null, tint = Blue, modifier = Modifier.size(32.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (ownTeacherPage != null && ownTeacherPage.published) "صفحتك الشخصية منشورة" else "كن أستاذاً في الأكاديمية",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = if (ownTeacherPage != null && ownTeacherPage.published) "استعرض تعديلاتك ودروسك" else "أنشئ صفحتك خلال ثوانٍ وابدأ النشر",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
            Button(
                onClick = if (ownTeacherPage != null && ownTeacherPage.published) onOpenOwnTeacherPage else onCreateTeacherPage,
                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag(if (ownTeacherPage != null && ownTeacherPage.published) "academy_my_teacher_page_button" else "academy_create_teacher_page_button")
            ) {
                Text(
                    text = if (ownTeacherPage != null && ownTeacherPage.published) "عرض صفحتي" else "أنشئ صفحتي",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun TeacherPortalHeaderCard(
    userRole: String,
    currentUid: String?,
    ownApplication: TeacherApplicationItem?,
    pendingDecisionCount: Int,
    onStartLiveClick: () -> Unit,
    onOpenOwnTeacherPage: () -> Unit,
    onApplyTeacher: () -> Unit,
    onAdminReview: () -> Unit,
    onAdminPublishCurriculum: () -> Unit
) {
    val roleLabel = when (userRole) {
        "admin" -> "مشرف"
        "teacher" -> "أستاذ معتمد"
        else -> "تلميذ"
    }
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.weight(1f)) {
                    Text("أكاديمية IMI", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("الحساب الحالي: $roleLabel", color = TextMuted, fontSize = 12.sp)
                }
                Icon(Icons.Filled.School, contentDescription = null, tint = Blue)
            }

            if (ownApplication != null && userRole == "student") {
                val appLabel = when (ownApplication.status) {
                    "approved" -> "مقبول"
                    "rejected" -> "مرفوض"
                    else -> "قيد المراجعة"
                }
                Text(
                    text = "طلب اعتماد الأستاذ: $appLabel" +
                        if (ownApplication.reviewNote.isNotBlank()) " — ${ownApplication.reviewNote}" else "",
                    color = if (ownApplication.status == "rejected") ErrorColor else Teal,
                    fontSize = 12.sp
                )
            }

            if (userRole == "teacher" && pendingDecisionCount > 0) {
                Surface(
                    color = Purple.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Purple.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenOwnTeacherPage() }
                        .testTag("academy_pending_decision_alert")
                ) {
                    Text(
                        text = "بانتظار قرارك: لديك $pendingDecisionCount بث منتهٍ جاهز للحفظ أو الإزالة",
                        color = Purple,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            when (userRole) {
                "teacher" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onStartLiveClick,
                            colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("academy_start_live_button")
                        ) {
                            Icon(Icons.Filled.VideoCall, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("ابدأ بثاً", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        if (!currentUid.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = onOpenOwnTeacherPage,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("academy_my_teacher_page_button")
                            ) {
                                Text("صفحتي", fontSize = 13.sp)
                            }
                        }
                    }
                }

                "admin" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onAdminReview,
                            colors = ButtonDefaults.buttonColors(containerColor = Blue),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("academy_admin_review_button")
                        ) {
                            Text("مراجعة الأساتذة", color = Color.White, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onAdminPublishCurriculum,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("academy_admin_publish_button")
                        ) {
                            Text("نشر المنهاج", fontSize = 12.sp)
                        }
                    }
                }

                else -> {
                    OutlinedButton(
                        enabled = ownApplication?.status != "pending",
                        onClick = onApplyTeacher,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("academy_teacher_apply_button")
                    ) {
                        Text(
                            text = if (ownApplication?.status == "pending") "طلب اعتماد الأستاذ قيد المراجعة" else "طلب اعتماد أستاذ",
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LargeLevelCard(
    node: CurriculumNode,
    onClick: () -> Unit
) {
    val accent = when (node.order % 3) {
        1 -> Blue
        2 -> Teal
        else -> Purple
    }
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, DividerColor),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 84.dp)
            .clickable(onClick = onClick)
            .testTag("level_card_${node.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(accent.copy(alpha = 0.22f), accent.copy(alpha = 0.08f))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.School, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(node.nameAr, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (node.nameFr.isNotBlank()) {
                    Text(node.nameFr, color = TextMuted, fontSize = 12.sp)
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "فتح المستوى",
                tint = TextMuted
            )
        }
    }
}

@Composable
internal fun LiveSessionOverviewCard(
    session: LiveSessionItem,
    onClick: () -> Unit
) {
    val isLive = session.status == LiveSessionStatus.LIVE.wireValue
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (isLive) ErrorColor.copy(alpha = 0.5f) else DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 68.dp)
            .clickable(onClick = onClick)
            .testTag("live_session_card_${session.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (isLive) Icons.Filled.LiveTv else Icons.Filled.Schedule,
                contentDescription = null,
                tint = if (isLive) ErrorColor else Blue,
                modifier = Modifier.size(26.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(session.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                val badge = if (isLive) "مباشر الآن" else "قادم"
                val teacherSuffix = if (session.teacherName.isNotBlank()) " • ${session.teacherName}" else ""
                Text(
                    text = "$badge • ${session.subject.ifBlank { "الأكاديمية" }}$teacherSuffix",
                    color = if (isLive) ErrorColor else Teal,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "مشاهدة البث",
                tint = TextMuted
            )
        }
    }
}

@Composable
private fun TeacherDirectoryCard(
    teacher: TeacherProfileItem,
    onClick: () -> Unit
) {
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .defaultMinSize(minWidth = 170.dp, minHeight = 110.dp)
            .clickable(onClick = onClick)
            .testTag("teacher_directory_card_${teacher.uid}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Blue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = Blue, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(teacher.displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(teacher.headline.ifBlank { "أستاذ معتمد" }, color = Teal, fontSize = 11.sp)
                }
            }
            if (teacher.bio.isNotBlank()) {
                Text(teacher.bio, color = TextMuted, fontSize = 12.sp, maxLines = 2)
            }
        }
    }
}

@Composable
internal fun AcademyLevelChildrenView(
    nodePath: List<CurriculumNode>,
    allPublishedNodes: List<CurriculumNode>,
    isOnline: Boolean,
    errorMessage: String?,
    onCrumbClick: (Int) -> Unit,
    onBack: () -> Unit,
    onOpenChild: (CurriculumNode) -> Unit
) {
    val current = nodePath.last()
    val children = AcademyHierarchy.childrenFor(allPublishedNodes, current.id)
    val crumbs = listOf("الأكاديمية") + nodePath.map { it.nameAr }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("academy_children_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = crumbs,
                onCrumbClick = onCrumbClick,
                onBackClick = onBack
            )
        }
        if (!isOnline) {
            item { AcademyOfflineCard() }
        }
        if (!errorMessage.isNullOrBlank()) {
            item { AcademyErrorCard(message = errorMessage) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = current.nameAr,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
                Text(
                    text = "التخصصات والمسارات والمواد المتاحة في هذا المستوى",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        if (children.isEmpty()) {
            item {
                AcademyEmptyCard(
                    title = "لم تُنشر بعد",
                    subtitle = "لم تُنشر تخصصات أو مواد داخل ${current.nameAr} بعد.",
                    testTag = "academy_empty_children"
                )
            }
        } else {
            items(children, key = { it.id }) { child ->
                val (typeLabel, badgeColor, icon) = when (child.type) {
                    "subject" -> Triple("مادة دراسية", Purple, Icons.AutoMirrored.Filled.MenuBook)
                    "track" -> Triple("تخصص / مسار", Teal, Icons.Filled.AccountTree)
                    else -> Triple("مستوى", Blue, Icons.Filled.School)
                }
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 72.dp)
                        .clickable { onOpenChild(child) }
                        .testTag("hierarchy_child_card_${child.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(badgeColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(icon, contentDescription = null, tint = badgeColor)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(child.nameAr, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(typeLabel, color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "فتح",
                            tint = TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AcademySubjectLessonsView(
    nodePath: List<CurriculumNode>,
    allPublishedNodes: List<CurriculumNode>,
    isOnline: Boolean,
    errorMessage: String?,
    onCrumbClick: (Int) -> Unit,
    onBack: () -> Unit,
    onOpenLessonTitle: (CurriculumNode) -> Unit
) {
    val subject = nodePath.last()
    val lessons = AcademyHierarchy.lessonTitlesFor(allPublishedNodes, subject.id)
    val crumbs = listOf("الأكاديمية") + nodePath.map { it.nameAr }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("academy_lessons_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = crumbs,
                onCrumbClick = onCrumbClick,
                onBackClick = onBack
            )
        }
        if (!isOnline) {
            item { AcademyOfflineCard() }
        }
        if (!errorMessage.isNullOrBlank()) {
            item { AcademyErrorCard(message = errorMessage) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = subject.nameAr,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
                Text(
                    text = "فهرس عناوين الدروس",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        if (lessons.isEmpty()) {
            item {
                AcademyEmptyCard(
                    title = "لم تُنشر بعد",
                    subtitle = "لم تُنشر عناوين دروس لمادة ${subject.nameAr} بعد.",
                    testTag = "academy_empty_lessons"
                )
            }
        } else {
            items(lessons, key = { it.id }) { lessonNode ->
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 60.dp)
                        .clickable { onOpenLessonTitle(lessonNode) }
                        .testTag("lesson_title_${lessonNode.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Book, contentDescription = null, tint = Blue)
                        Text(
                            text = lessonNode.nameAr,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "عرض حالة الدرس",
                            tint = TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AcademyLessonPreparingView(
    nodePath: List<CurriculumNode>,
    lessonTitle: String,
    onCrumbClick: (Int) -> Unit,
    onBack: () -> Unit
) {
    val crumbs = listOf("الأكاديمية") + nodePath.map { it.nameAr } + lessonTitle

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("lesson_preparing_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AcademyBreadcrumbBar(
            crumbs = crumbs,
            onCrumbClick = onCrumbClick,
            onBackClick = onBack
        )

        Spacer(Modifier.height(12.dp))

        Surface(
            color = SurfaceRaised,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, DividerColor),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Blue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.HourglassTop,
                        contentDescription = null,
                        tint = Blue,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Text(
                    text = lessonTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Text(
                    text = "المحتوى قيد الإعداد",
                    color = Purple,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    text = "هذا الدرس مدرج بالعنوان فقط حالياً ولا يتضمن محتوى تعليمياً منشوراً بعد.",
                    color = TextMuted,
                    fontSize = 13.sp
                )
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.buttonColors(containerColor = Blue),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("lesson_preparing_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("رجوع", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
