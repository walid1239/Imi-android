package com.walid.chat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.data.model.AcademyLessonContent
import com.walid.chat.data.model.AcademyLevelCollectionSummary
import com.walid.chat.data.repository.AcademyMathCatalog
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary

internal fun LazyListScope.academyMathCatalogSectionItems(
    collections: List<AcademyLevelCollectionSummary>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    strings: ImiStrings,
    onOpenCollection: (String) -> Unit,
    onOpenLesson: (collectionId: String, lessonId: String) -> Unit
) {
    item(key = "math_catalog_hero") {
        MathCatalogHeroCard(
            collections = collections,
            strings = strings
        )
    }

    item(key = "math_catalog_search") {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            singleLine = true,
            label = { Text(strings.academyLessonsSearchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = strings.search, tint = Blue) },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = strings.clearBtn, tint = TextMuted)
                    }
                }
            },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("math_catalog_search_input")
        )
    }

    if (collections.isEmpty()) {
        item(key = "math_catalog_empty") {
            AcademyEmptyCard(
                title = strings.academyNotPublishedYet,
                subtitle = strings.academyNoLessonsDesc,
                testTag = "academy_empty_math_catalog"
            )
        }
        return
    }

    val matchingLessons = if (searchQuery.isNotBlank()) {
        AcademyMathCatalog.searchAcrossCatalog(collections, searchQuery)
    } else {
        emptyList()
    }

    if (searchQuery.isNotBlank()) {
        if (matchingLessons.isEmpty()) {
            item(key = "math_search_no_results") {
                AcademyEmptyCard(
                    title = strings.academyLessonsCatalogTitle,
                    subtitle = strings.academyNoLessonsDesc,
                    testTag = "math_search_empty_results"
                )
            }
        } else {
            items(
                items = matchingLessons,
                key = { (collection, lesson) -> "${collection.collectionId}:${lesson.id}" }
            ) { (collection, lesson) ->
                MathLessonRowCard(
                    lesson = lesson,
                    badgePrefix = collection.levelName,
                    onClick = { onOpenLesson(collection.collectionId, lesson.id) },
                    testTag = "math_search_result_${lesson.id}"
                )
            }
        }
    } else {
        items(collections, key = { it.collectionId }) { summary ->
            MathCollectionCard(
                summary = summary,
                strings = strings,
                onClick = { onOpenCollection(summary.collectionId) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MathCatalogHeroCard(
    collections: List<AcademyLevelCollectionSummary>,
    strings: ImiStrings
) {
    val totalLessons = remember(collections) { collections.sumOf { it.totalLessons } }
    val totalUnits = remember(collections) { collections.sumOf { it.units.size } }
    val distinctSubjects = remember(collections) { collections.flatMap { it.subjects }.distinct().size }
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Blue.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("math_catalog_hero_card")
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        listOf(Blue.copy(alpha = 0.12f), Teal.copy(alpha = 0.06f))
                    )
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Blue.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Functions, contentDescription = null, tint = Blue)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strings.academyLessonsCatalogTitle,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = strings.academyLessonsCatalogSubtitle,
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AcademyStatBadge(
                    text = "$totalLessons ${strings.academyLessonsCountSuffix}",
                    color = Blue
                )
                AcademyStatBadge(
                    text = "$distinctSubjects ${strings.academySubjectsCountSuffix}",
                    color = SuccessColor
                )
                AcademyStatBadge(
                    text = "$totalUnits ${strings.academyUnitsCountSuffix}",
                    color = Teal
                )
            }
        }
    }
}

@Composable
private fun AcademyStatBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f))
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MathCollectionCard(
    summary: AcademyLevelCollectionSummary,
    strings: ImiStrings,
    onClick: () -> Unit
) {
    val accent = when (summary.levelOrder) {
        1 -> Teal
        2 -> Purple
        3 -> Blue
        4 -> SuccessColor
        5 -> Teal
        else -> Purple
    }
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, DividerColor),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 88.dp)
            .clickable(onClick = onClick)
            .testTag("math_collection_card_${summary.collectionId}")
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
                            listOf(accent.copy(alpha = 0.24f), accent.copy(alpha = 0.08f))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.School, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                    if (summary.levelOrder > 0) {
                        Text(
                            text = "${summary.levelOrder}",
                            color = accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = summary.levelName,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    text = "${summary.subjects.size.coerceAtLeast(1)} ${strings.academySubjectsCountSuffix} • ${summary.units.size} ${strings.academyUnitsCountSuffix} • ${summary.totalLessons} ${strings.academyLessonsCountSuffix}",
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
                if (summary.subjects.isNotEmpty()) {
                    Text(
                        text = summary.subjects.joinToString(" • "),
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = strings.nextBtn,
                tint = TextMuted
            )
        }
    }
}

@Composable
internal fun AcademyMathUnitsView(
    collection: AcademyLevelCollectionSummary?,
    initialSubjectFilter: String? = null,
    onCrumbHome: () -> Unit,
    onBack: () -> Unit,
    onOpenLesson: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    var searchQuery by remember(collection?.collectionId) { mutableStateOf("") }
    var selectedSubject by remember(collection?.collectionId, initialSubjectFilter) {
        mutableStateOf(
            initialSubjectFilter?.takeIf { s -> collection?.subjects?.contains(s) == true }
        )
    }

    val crumbs = buildList {
        add(strings.academyTitle)
        add(strings.academyLessonsTab)
        if (collection != null) add(collection.levelName)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("math_units_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = crumbs,
                onCrumbClick = { idx ->
                    if (idx == 0) onCrumbHome()
                    else if (idx == 1) onBack()
                },
                onBackClick = onBack
            )
        }

        if (collection == null) {
            item {
                AcademyEmptyCard(
                    title = strings.academyNotPublishedYet,
                    subtitle = strings.academyNoLessonsDesc,
                    testTag = "math_units_missing"
                )
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = collection.levelName,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                    Text(
                        text = "${collection.subjects.size.coerceAtLeast(1)} ${strings.academySubjectsCountSuffix} • ${collection.units.size} ${strings.academyUnitsCountSuffix} • ${collection.totalLessons} ${strings.academyLessonsCountSuffix}",
                        color = Blue,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    if (collection.note.isNotBlank()) {
                        Surface(
                            color = SurfaceRaised,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = collection.note,
                                color = TextMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            if (collection.subjects.size > 1) {
                item(key = "subject_filter_chips") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("academy_subject_filter_row")
                    ) {
                        item(key = "all_subjects") {
                            val isSelected = selectedSubject == null
                            SubjectFilterChip(
                                label = "${strings.academyAllSubjectsChip} (${collection.totalLessons})",
                                selected = isSelected,
                                onClick = { selectedSubject = null },
                                testTag = "academy_subject_chip_all"
                            )
                        }
                        items(collection.subjects, key = { it }) { subject ->
                            val count = collection.orderedLessons.count { it.subject == subject }
                            SubjectFilterChip(
                                label = "$subject ($count)",
                                selected = selectedSubject == subject,
                                onClick = {
                                    selectedSubject = if (selectedSubject == subject) null else subject
                                },
                                testTag = "academy_subject_chip_$subject"
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    label = { Text(strings.academyLessonsSearchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = strings.search, tint = Blue) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = strings.clearBtn, tint = TextMuted)
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("math_units_search_input")
                )
            }

            val filteredUnits = AcademyMathCatalog.filterUnits(collection, searchQuery, selectedSubject)
            if (filteredUnits.isEmpty()) {
                item {
                    AcademyEmptyCard(
                        title = strings.academyLessonsCatalogTitle,
                        subtitle = strings.academyNoLessonsDesc,
                        testTag = "math_units_empty_filter"
                    )
                }
            } else {
                filteredUnits.forEach { unit ->
                    item(key = "unit_header_${unit.subject}_${unit.unitOrder}_${unit.unitName}") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Blue.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${unit.unitOrder}",
                                    color = Blue,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                            Text(
                                text = unit.unitName,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                modifier = Modifier.weight(1f)
                            )
                            if (selectedSubject == null && unit.subject.isNotBlank() && collection.subjects.size > 1) {
                                AcademyStatBadge(text = unit.subject, color = Teal)
                            }
                        }
                    }

                    items(unit.lessons, key = { it.id }) { lesson ->
                        MathLessonRowCard(
                            lesson = lesson,
                            badgePrefix = null,
                            onClick = { onOpenLesson(lesson.id) },
                            testTag = "math_lesson_card_${lesson.id}"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        color = if (selected) Blue.copy(alpha = 0.16f) else SurfaceRaised,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (selected) Blue else DividerColor),
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) Blue else TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MathLessonRowCard(
    lesson: AcademyLessonContent,
    badgePrefix: String?,
    onClick: () -> Unit,
    testTag: String
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Teal.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = Teal)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lesson.title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                val subtitle = buildString {
                    if (!badgePrefix.isNullOrBlank()) {
                        append(badgePrefix)
                        append(" • ")
                    }
                    if (lesson.subject.isNotBlank()) {
                        append(lesson.subject)
                        append(" • ")
                    }
                    append(lesson.unit)
                }
                Text(
                    text = subtitle,
                    color = TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (lesson.fr != null && lesson.fr.title.isNotBlank()) {
                AcademyStatBadge(text = "AR / FR", color = Blue)
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = strings.nextBtn,
                tint = TextMuted
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AcademyMathLessonDetailView(
    collection: AcademyLevelCollectionSummary?,
    lesson: AcademyLessonContent?,
    onCrumbHome: () -> Unit,
    onCrumbCollection: () -> Unit,
    onBack: () -> Unit,
    onOpenLesson: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val hasFrench = lesson?.fr != null && lesson.fr.title.isNotBlank()
    var showFrench by remember(lesson?.id, language) {
        mutableStateOf(hasFrench && language == AppLanguage.FRENCH)
    }
    var revealedIndices by remember(lesson?.id) { mutableStateOf<Set<Int>>(emptySet()) }
    val listState = rememberLazyListState()
    LaunchedEffect(lesson?.id) {
        listState.scrollToItem(0)
    }

    val frContent = if (showFrench) lesson?.fr else null
    val displayTitle = frContent?.title?.takeIf { it.isNotBlank() } ?: lesson?.title.orEmpty()
    val displayExplanation = frContent?.explanation?.takeIf { it.isNotBlank() } ?: lesson?.explanation.orEmpty()
    val displayExamples = frContent?.examples?.takeIf { it.isNotEmpty() } ?: lesson?.examples.orEmpty()
    val displayExercises = frContent?.exercises?.takeIf { it.isNotEmpty() } ?: lesson?.exercises.orEmpty()
    val displayAiNotice = (frContent?.aiNotice?.takeIf { it.isNotBlank() } ?: lesson?.aiNotice.orEmpty()).trim()
    val displayReviewNotice = lesson?.reviewNotice.orEmpty().trim()

    val crumbs = buildList {
        add(strings.academyTitle)
        if (collection != null) add(collection.levelName)
        if (lesson != null) add(displayTitle)
    }

    val orderedLessons = collection?.orderedLessons.orEmpty()
    val currentIndex = if (lesson != null) orderedLessons.indexOfFirst { it.id == lesson.id } else -1
    val prevLesson = if (currentIndex > 0) orderedLessons[currentIndex - 1] else null
    val nextLesson = if (currentIndex in 0 until orderedLessons.lastIndex) orderedLessons[currentIndex + 1] else null

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("math_lesson_detail_screen"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AcademyBreadcrumbBar(
                crumbs = crumbs,
                onCrumbClick = { idx ->
                    when (idx) {
                        0 -> onCrumbHome()
                        1 -> onCrumbCollection()
                    }
                },
                onBackClick = onBack
            )
        }

        if (lesson == null) {
            item {
                AcademyEmptyCard(
                    title = strings.academyNotPublishedYet,
                    subtitle = strings.academyNoLessonsDesc,
                    testTag = "math_lesson_missing"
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
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AcademyStatBadge(text = "${lesson.level} • ${lesson.subject}", color = Blue)
                            AcademyStatBadge(text = "${lesson.unitOrder}.${lesson.order} ${lesson.unit}", color = Teal)
                            if (!lesson.reviewed) {
                                AcademyStatBadge(text = strings.academyDraftReviewBadge, color = Purple)
                            }
                        }
                        Text(
                            text = displayTitle,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                        if (hasFrench) {
                            OutlinedButton(
                                onClick = { showFrench = !showFrench },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("lesson_lang_toggle_btn")
                            ) {
                                Icon(Icons.Filled.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (showFrench) "العربية" else "Français (BIOF)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (displayAiNotice.isNotBlank() || displayReviewNotice.isNotBlank()) {
                item {
                    val noticeText = listOf(displayAiNotice, displayReviewNotice)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" • ")
                    Surface(
                        color = Purple.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Purple.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lesson_ai_notice_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = Purple, modifier = Modifier.size(18.dp))
                            Text(
                                text = noticeText,
                                color = TextMuted,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (lesson.objectives.isNotEmpty()) {
                item {
                    LessonSectionCard(
                        title = strings.academyLessonObjectivesTitle,
                        accentColor = SuccessColor,
                        icon = Icons.Filled.CheckCircle
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            lesson.objectives.forEach { obj ->
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("•", color = SuccessColor, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(obj, color = TextPrimary, fontSize = 14.sp, lineHeight = 22.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (displayExplanation.isNotBlank()) {
                item {
                    LessonSectionCard(
                        title = strings.academyLessonExplanationTitle,
                        accentColor = Blue,
                        icon = Icons.AutoMirrored.Filled.MenuBook
                    ) {
                        Text(
                            text = displayExplanation,
                            color = TextPrimary,
                            fontSize = 15.sp,
                            lineHeight = 25.sp
                        )
                    }
                }
            }

            if (displayExamples.isNotEmpty()) {
                item {
                    LessonSectionCard(
                        title = strings.academyLessonExamplesTitle,
                        accentColor = Teal,
                        icon = Icons.Filled.Lightbulb
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            displayExamples.forEachIndexed { idx, example ->
                                Surface(
                                    color = Teal.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Teal.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${idx + 1}. $example",
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        lineHeight = 22.sp,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (displayExercises.isNotEmpty()) {
                item {
                    val allRevealed = revealedIndices.size == displayExercises.size
                    LessonSectionCard(
                        title = strings.academyLessonExercisesTitle,
                        accentColor = Blue,
                        icon = Icons.Filled.Quiz,
                        headerAction = {
                            TextButton(
                                onClick = {
                                    revealedIndices = if (allRevealed) {
                                        emptySet()
                                    } else {
                                        displayExercises.indices.toSet()
                                    }
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("math_lesson_toggle_all_answers_btn")
                            ) {
                                Text(
                                    text = if (allRevealed) strings.academyHideAllAnswersBtn else strings.academyShowAllAnswersBtn,
                                    color = Blue,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            displayExercises.forEachIndexed { idx, exercise ->
                                val isRevealed = idx in revealedIndices
                                Surface(
                                    color = SurfaceRaised,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, DividerColor),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "${idx + 1}. ${exercise.question}",
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            lineHeight = 22.sp
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                revealedIndices = if (isRevealed) {
                                                    revealedIndices - idx
                                                } else {
                                                    revealedIndices + idx
                                                }
                                            },
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("math_exercise_toggle_$idx")
                                        ) {
                                            Icon(
                                                imageVector = if (isRevealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = if (isRevealed) strings.academyHideAnswerBtn else strings.academyShowAnswerBtn,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        AnimatedVisibility(visible = isRevealed) {
                                            Surface(
                                                color = SuccessColor.copy(alpha = 0.1f),
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SuccessColor.copy(alpha = 0.35f)),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("math_exercise_answer_$idx")
                                            ) {
                                                Text(
                                                    text = exercise.answer,
                                                    color = TextPrimary,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 14.sp,
                                                    lineHeight = 22.sp,
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (lesson.summary.isNotBlank()) {
                item {
                    LessonSectionCard(
                        title = strings.academyLessonSummaryTitle,
                        accentColor = Purple,
                        icon = Icons.Filled.Functions
                    ) {
                        Text(
                            text = lesson.summary,
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            lineHeight = 23.sp
                        )
                    }
                }
            }

            if (prevLesson != null || nextLesson != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (prevLesson != null) {
                            OutlinedButton(
                                onClick = { onOpenLesson(prevLesson.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("math_lesson_prev_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.academyPreviousLessonBtn, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (nextLesson != null) {
                            Button(
                                onClick = { onOpenLesson(nextLesson.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("math_lesson_next_btn")
                            ) {
                                Text(
                                    text = strings.academyNextLessonBtn,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LessonSectionCard(
    title: String,
    accentColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        color = ImiSurface,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                Text(
                    text = title,
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                headerAction?.invoke()
            }
            content()
        }
    }
}
