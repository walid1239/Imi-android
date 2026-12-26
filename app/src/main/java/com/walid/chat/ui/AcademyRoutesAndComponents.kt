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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.LiveSessionStatus
import com.walid.chat.data.model.ReactionSummary
import com.walid.chat.data.model.ReactionType
import com.walid.chat.data.model.TeacherVideoOrigin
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

sealed interface AcademyRoute {
    data object Levels : AcademyRoute
    data class LevelChildren(val nodePath: List<CurriculumNode>) : AcademyRoute
    data class SubjectLessons(val nodePath: List<CurriculumNode>) : AcademyRoute
    data class LessonPreparing(val nodePath: List<CurriculumNode>, val lessonTitle: String) : AcademyRoute
    data class MathCollectionUnits(val collectionId: String, val initialSubject: String? = null) : AcademyRoute
    data class MathLessonDetail(val collectionId: String, val lessonId: String) : AcademyRoute
    data class CreateTeacherPage(val redirectToLiveAfter: Boolean = true) : AcademyRoute
    data object TeacherLiveStudio : AcademyRoute
    data class LiveWatch(val sessionId: String) : AcademyRoute
    data class TeacherProfile(val teacherUid: String) : AcademyRoute
}

enum class AcademyHomeSection(val labelAr: String, val testTag: String) {
    LEVELS("المستويات", "academy_tab_levels"),
    LESSONS("الدروس", "academy_tab_lessons"),
    LIVE("المباشر", "academy_tab_live"),
    TEACHERS("الأساتذة", "academy_tab_teachers")
}

internal fun CurriculumNode.localizedTitle(language: AppLanguage): String =
    if (!language.isRtl && nameFr.isNotBlank()) nameFr else nameAr

internal fun AcademyHomeSection.localizedLabel(strings: ImiStrings): String = when (this) {
    AcademyHomeSection.LEVELS -> strings.academyHierarchyTab
    AcademyHomeSection.LESSONS -> strings.academyLessonsTab
    AcademyHomeSection.LIVE -> strings.academyLiveTab
    AcademyHomeSection.TEACHERS -> strings.academyTeachersTab
}

internal fun LiveSessionStatus.localizedLabel(strings: ImiStrings): String = when (this) {
    LiveSessionStatus.SCHEDULED -> strings.academyLiveStatusScheduled
    LiveSessionStatus.LIVE -> strings.academyLiveStatusLive
    LiveSessionStatus.ENDED -> strings.academyLiveStatusEnded
}

internal fun TeacherVideoOrigin.localizedLabel(strings: ImiStrings): String = when (this) {
    TeacherVideoOrigin.LIVE -> strings.academyVideoOriginLive
    TeacherVideoOrigin.UPLOAD -> strings.academyVideoOriginUpload
}

internal fun ReactionType.localizedLabel(strings: ImiStrings): String = when (this) {
    ReactionType.LIKE -> strings.academyReactionLike
    ReactionType.HEART -> strings.academyReactionHeart
    ReactionType.USEFUL -> strings.academyReactionUseful
    ReactionType.QUESTION -> strings.academyReactionQuestion
}

@Composable
internal fun AcademySectionTabs(
    selectedSection: AcademyHomeSection,
    onSelectSection: (AcademyHomeSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("academy_section_tabs"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AcademyHomeSection.entries.forEach { section ->
            val selected = section == selectedSection
            Surface(
                color = if (selected) Blue.copy(alpha = 0.18f) else SurfaceRaised,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) Blue else DividerColor),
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
                        text = section.localizedLabel(strings),
                        color = if (selected) Blue else TextPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 12.sp,
                        maxLines = 1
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
                val strings = LocalAppStrings.current
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("academy_route_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = strings.back,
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
    val strings = LocalAppStrings.current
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
            Icon(Icons.Filled.CloudOff, contentDescription = strings.offlineNow, tint = ErrorColor)
            Column(Modifier.weight(1f)) {
                Text(strings.offlineNow, color = ErrorColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    strings.offlineBanner,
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
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null
) {
    val strings = LocalAppStrings.current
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
            Icon(Icons.Filled.ErrorOutline, contentDescription = strings.offlineNow, tint = ErrorColor)
            Text(
                text = message,
                color = ErrorColor,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            if (onRetry != null) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag("academy_retry_button")
                ) {
                    Text(strings.retryBtn, color = Blue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
internal fun AcademyEmptyCard(
    title: String? = null,
    subtitle: String,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val resolvedTitle = title ?: strings.academyNotPublishedYet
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
            Text(resolvedTitle, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(subtitle, color = TextMuted, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReactionsBar(
    targetId: String,
    @Suppress("UNUSED_PARAMETER") targetType: String,
    reactionsRepository: ReactionsRepository,
    currentUid: String?,
    @Suppress("UNUSED_PARAMETER") onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val summaryState by remember(reactionsRepository, targetId, currentUid) {
        reactionsRepository.observeReactions(targetId, currentUid)
    }.collectAsStateWithLifecycle(initialValue = Result.success(ReactionSummary(targetId = targetId)))

    val summary = summaryState.getOrDefault(ReactionSummary(targetId = targetId))
    val activeEntries = ReactionType.entries.filter { (summary.counts[it] ?: 0) > 0 }
    if (activeEntries.isEmpty()) return

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("reactions_bar_$targetId"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        activeEntries.forEach { reaction ->
            val count = summary.counts[reaction] ?: 0
            val label = reaction.localizedLabel(strings)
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
                color = SurfaceRaised,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.testTag("reaction_badge_${targetId}_${reaction.wireValue}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "$label ($count)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
