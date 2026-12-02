package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.ReactionSummary
import com.walid.chat.data.model.ReactionType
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

sealed interface AcademyRoute {
    data object Levels : AcademyRoute
    data class LevelChildren(val nodePath: List<CurriculumNode>) : AcademyRoute
    data class SubjectLessons(val nodePath: List<CurriculumNode>) : AcademyRoute
    data class LessonPreparing(val nodePath: List<CurriculumNode>, val lessonTitle: String) : AcademyRoute
    data class CreateTeacherPage(val redirectToLiveAfter: Boolean = true) : AcademyRoute
    data object TeacherLiveStudio : AcademyRoute
    data class LiveWatch(val sessionId: String) : AcademyRoute
    data class TeacherProfile(val teacherUid: String) : AcademyRoute
}

enum class AcademyHomeSection(val labelAr: String, val testTag: String) {
    LEVELS("المستويات", "academy_tab_levels"),
    LIVE("المباشر", "academy_tab_live"),
    TEACHERS("الأساتذة", "academy_tab_teachers")
}

@Composable
internal fun AcademySectionTabs(
    selectedSection: AcademyHomeSection,
    onSelectSection: (AcademyHomeSection) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("academy_section_tabs"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AcademyHomeSection.entries.forEach { section ->
            val selected = section == selectedSection
            Surface(
                color = if (selected) Blue.copy(alpha = 0.16f) else SurfaceRaised,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (selected) Blue else DividerColor),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { onSelectSection(section) }
                    .testTag(section.testTag)
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = section.labelAr,
                        color = if (selected) Blue else TextPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun AcademyBreadcrumbBar(
    crumbs: List<String>,
    onCrumbClick: (Int) -> Unit,
    onBackClick: (() -> Unit)? = null
) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("academy_breadcrumb_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (onBackClick != null) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("academy_route_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "رجوع",
                        tint = Blue
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                crumbs.forEachIndexed { index, label ->
                    val isLast = index == crumbs.lastIndex
                    Text(
                        text = label,
                        color = if (isLast) TextPrimary else Blue,
                        fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(enabled = !isLast) { onCrumbClick(index) }
                            .padding(horizontal = 6.dp, vertical = 14.dp)
                            .testTag("academy_crumb_$index")
                    )
                    if (!isLast) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AcademyOfflineCard(modifier: Modifier = Modifier) {
    Surface(
        color = ErrorColor.copy(alpha = 0.1f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("academy_offline_banner")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Filled.CloudOff, contentDescription = "غير متصل", tint = ErrorColor)
            Column(Modifier.weight(1f)) {
                Text("أنت غير متصل بالإنترنت", color = ErrorColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    "بعض البيانات المباشرة والتفاعلات تتطلب اتصالاً نشطاً.",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
internal fun AcademyErrorCard(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("academy_server_error_banner")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Filled.ErrorOutline, contentDescription = "خطأ", tint = ErrorColor)
            Text(
                text = message,
                color = ErrorColor,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun AcademyEmptyCard(
    title: String = "لم تُنشر بعد",
    subtitle: String,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.FolderOff,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(34.dp)
            )
            Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(subtitle, color = TextMuted, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReactionsBar(
    targetId: String,
    targetType: String,
    reactionsRepository: ReactionsRepository,
    currentUid: String?,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val summaryState by remember(reactionsRepository, targetId, currentUid) {
        reactionsRepository.observeReactions(targetId, currentUid)
    }.collectAsStateWithLifecycle(initialValue = Result.success(ReactionSummary(targetId = targetId)))

    val summary = summaryState.getOrDefault(ReactionSummary(targetId = targetId))
    var busyType by remember { mutableStateOf<ReactionType?>(null) }
    val scope = rememberCoroutineScope()

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("reactions_bar_$targetId"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ReactionType.entries.forEach { reaction ->
            val selected = summary.userReaction == reaction
            val count = summary.counts[reaction] ?: 0
            val accentColor = when (reaction) {
                ReactionType.LIKE -> Blue
                ReactionType.HEART -> ErrorColor
                ReactionType.USEFUL -> SuccessColor
                ReactionType.QUESTION -> Purple
            }
            val icon: ImageVector = when (reaction) {
                ReactionType.LIKE -> Icons.Filled.ThumbUp
                ReactionType.HEART -> Icons.Filled.Favorite
                ReactionType.USEFUL -> Icons.Filled.Lightbulb
                ReactionType.QUESTION -> Icons.AutoMirrored.Filled.HelpOutline
            }

            Surface(
                color = if (selected) accentColor.copy(alpha = 0.14f) else SurfaceRaised,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, if (selected) accentColor else DividerColor),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(enabled = busyType == null) {
                        busyType = reaction
                        scope.launch {
                            reactionsRepository.toggleReaction(
                                targetId = targetId,
                                targetType = targetType,
                                currentUserReaction = summary.userReaction,
                                selectedReaction = reaction
                            ).onFailure { err ->
                                onError(ServerErrorMapper.toArabicMessage(err, "تعذر تسجيل التفاعل؛ الخادم غير متاح."))
                            }
                            busyType = null
                        }
                    }
                    .testTag("reaction_btn_${targetId}_${reaction.wireValue}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = reaction.labelAr,
                        tint = if (selected) accentColor else TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (count > 0) "${reaction.labelAr} ($count)" else reaction.labelAr,
                        color = if (selected) accentColor else TextPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
