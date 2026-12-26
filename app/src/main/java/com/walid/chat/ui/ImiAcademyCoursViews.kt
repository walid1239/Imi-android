package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.data.model.CoursSectionTab
import com.walid.chat.data.model.ImiAcademyAssignment
import com.walid.chat.data.model.ImiAcademyCatalog
import com.walid.chat.data.model.ImiAcademyExercise
import com.walid.chat.data.model.ImiAcademyLesson
import com.walid.chat.data.model.ImiAcademyPastExam
import com.walid.chat.data.model.ImiAcademyPath
import com.walid.chat.data.model.PastExamCategory
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AcademyCoursTabContent(
    catalog: ImiAcademyCatalog,
    selectedLevelId: String,
    selectedTrackId: String,
    selectedSubjectId: String,
    selectedSection: CoursSectionTab,
    exerciseLessonFilterId: String?,
    onSelectLevel: (String) -> Unit,
    onSelectTrack: (String) -> Unit,
    onSelectSubject: (String) -> Unit,
    onSelectSection: (CoursSectionTab) -> Unit,
    onClearExerciseFilter: () -> Unit,
    onOpenLesson: (ImiAcademyLesson, ImiAcademyPath) -> Unit
) {
    val language = LocalAppLanguage.current
    val ui = remember(language) { academyV2Strings(language) }
    val context = LocalContext.current
    var linkError by remember { mutableStateOf<String?>(null) }

    val tracks = remember(catalog, selectedLevelId) {
        ImiAcademyCatalogRepository.tracksForLevel(catalog, selectedLevelId)
    }
    val selectedTrack = remember(tracks, selectedTrackId) {
        tracks.firstOrNull { it.id == selectedTrackId } ?: tracks.firstOrNull()
    }
    val subjects = remember(catalog, selectedTrack) {
        ImiAcademyCatalogRepository.subjectsForTrack(catalog, selectedTrack)
    }
    val selectedSubject = remember(subjects, selectedSubjectId) {
        subjects.firstOrNull { it.id == selectedSubjectId } ?: subjects.firstOrNull()
    }
    val path = remember(catalog, selectedLevelId, selectedTrack?.id, selectedSubject?.id) {
        ImiAcademyCatalogRepository.findPath(catalog, selectedLevelId, selectedTrack?.id, selectedSubject?.id)
    }
    val lessons = remember(catalog, path) { ImiAcademyCatalogRepository.lessonsForPath(catalog, path) }
    val exercises = remember(catalog, path) { ImiAcademyCatalogRepository.exercisesForPath(catalog, path) }
    val assignments = remember(catalog, path) { ImiAcademyCatalogRepository.assignmentsForPath(catalog, path) }
    val localExams = remember(catalog, path) {
        ImiAcademyCatalogRepository.pastExamsForPath(catalog, path, PastExamCategory.LOCAL)
    }
    val regionalExams = remember(catalog, path) {
        ImiAcademyCatalogRepository.pastExamsForPath(catalog, path, PastExamCategory.REGIONAL)
    }
    val nationalExams = remember(catalog, path) {
        ImiAcademyCatalogRepository.pastExamsForPath(catalog, path, PastExamCategory.NATIONAL)
    }
    val references = remember(catalog, path) { ImiAcademyCatalogRepository.referencesForPath(catalog, path) }

    var subSection by rememberSaveable(path?.id) { mutableStateOf("cours") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("academy_cours_tab_content"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Coverage / offline honesty banner
        item(key = "coverage_notice") {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = Teal, modifier = Modifier.size(18.dp))
                    Text(ui.coverageNotice, color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }

        // Level filter row (6 levels: 1AC, 2AC, 3AC, TC, 1BAC, 2BAC)
        item(key = "level_selector") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(ui.labelLevel, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    catalog.levels.forEach { lvl ->
                        FilterChip(
                            selected = lvl.id == selectedLevelId,
                            onClick = { onSelectLevel(lvl.id) },
                            label = { Text(lvl.id, fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cours_level_chip_${lvl.id}")
                        )
                    }
                }
            }
        }

        // Track filter row (auto-selected when single track exists)
        if (tracks.size > 1) {
            item(key = "track_selector") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(ui.labelTrack, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tracks.forEach { tr ->
                            val label = buildString {
                                append(tr.label.resolve(language.isRtl))
                                if (tr.isResourceGroup) append(" • ${ui.partialResourcesBadge}")
                            }
                            FilterChip(
                                selected = tr.id == selectedTrack?.id,
                                onClick = { onSelectTrack(tr.id) },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("cours_track_chip_${tr.id}")
                            )
                        }
                    }
                }
            }
        } else if (selectedTrack?.isResourceGroup == true) {
            item(key = "single_track_notice") {
                Text(
                    text = "${selectedTrack.label.resolve(language.isRtl)} — ${ui.partialResourcesBadge}",
                    color = Purple,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Subject filter row (only subjects belonging to selected track)
        item(key = "subject_selector") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(ui.labelSubject, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    subjects.forEach { subj ->
                        FilterChip(
                            selected = subj.id == selectedSubject?.id,
                            onClick = { onSelectSubject(subj.id) },
                            label = {
                                Text(
                                    "${subj.id} • ${subj.label.resolve(language.isRtl)}",
                                    fontSize = 12.sp
                                )
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cours_subject_chip_${subj.id}")
                        )
                    }
                }
            }
        }

        val ar = language.isRtl
        val examMode = selectedSection == CoursSectionTab.EXAMENS && selectedLevelId in listOf("3AC", "1BAC", "2BAC")
        val section = if (examMode) "exam" else if (selectedSection == CoursSectionTab.EXERCICES) "exercices" else subSection
        item(key = "cours_sections_bar") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cours_sections_bar"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "cours" to ui.sectionLecons,
                        "resume" to (if (ar) "الملخصات" else "Résumés"),
                        "exercices" to ui.sectionExercices,
                        "devoirs" to (if (ar) "الفروض" else "Devoirs")
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = section == id,
                            onClick = {
                                if (id == "exercices") onClearExerciseFilter()
                                subSection = if (id == "exercices") "cours" else id
                                onSelectSection(
                                    if (id == "exercices") CoursSectionTab.EXERCICES else CoursSectionTab.LECONS
                                )
                            },
                            label = { Text(label, fontSize = 12.sp) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cours_section_" + if (id == "cours") "lecons" else id)
                        )
                    }
                    if (selectedLevelId in listOf("3AC", "1BAC", "2BAC")) {
                        FilterChip(
                            selected = examMode,
                            onClick = { onSelectSection(CoursSectionTab.EXAMENS) },
                            label = { Text(ui.sectionExamens, fontSize = 12.sp) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cours_section_examens")
                        )
                    }
                }
            }
        }

        if (examMode) {
            val categories = when (selectedLevelId) {
                "3AC" -> listOf("local" to ui.examLocal, "regional" to ui.examRegional)
                "1BAC" -> listOf("regional" to ui.examRegional)
                else -> listOf("national" to ui.examNational)
            }
            categories.forEach { (category, label) ->
                val exams = (localExams + regionalExams + nationalExams).filter { it.category == category }
                val practice = when {
                    category == "local" && selectedSubject?.id == "MATH" -> 8
                    category == "regional" && selectedLevelId == "3AC" && selectedSubject?.id == "MATH" -> 9
                    category == "regional" && selectedLevelId == "1BAC" && selectedSubject?.id == "FR" -> 10
                    category == "national" && selectedTrack?.id in listOf("2BAC-PC", "2BAC-SVT", "2BAC-AGR") && selectedSubject?.id == "MATH" -> 11
                    else -> null
                }
                item(key = "pdf-heading-$category") {
                    SectionHeading(label, Icons.Filled.PictureAsPdf, Teal)
                }
                if (practice != null) {
                    item(key = "pdf-practice-$category") {
                        ImiPdfRow(
                            title = if (ar) "نموذج تدريبي قصير" else "Entraînement court",
                            file = "extras/IMI-$practice/sujet.pdf",
                            answer = "extras/IMI-$practice/corrige.pdf",
                            badge = if (ar) "نموذج تدريبي · متاح دون إنترنت" else "Entraînement · Hors ligne"
                        )
                    }
                } else if (exams.isEmpty()) {
                    item(key = "pdf-empty-$category") {
                        Text(ui.emptyCategory, color = TextMuted, fontSize = 12.sp)
                    }
                }
                items(exams, key = { "pdf-exam-" + it.id }) { exam ->
                    ImiPdfRow(
                        title = if (exam.description.isNotBlank()) "${exam.title} · ${exam.description}" else exam.title,
                        file = exam.url,
                        answer = null
                    )
                }
            }
        } else if (section == "devoirs") {
            val hasExtras = path?.id == "1AC-GENERAL-MATH"
            if (assignments.isEmpty() && !hasExtras) {
                item(key = "cours_empty_devoirs") {
                    AcademyEmptyCard(
                        title = if (ar) "الفروض" else "Devoirs",
                        subtitle = ui.emptyCategory,
                        testTag = "cours_empty_devoirs"
                    )
                }
            }
            items(assignments, key = { "pdf-assignment-" + it.id }) { a ->
                ImiPdfRow(
                    title = a.title + (a.semester?.let { " · S$it" } ?: ""),
                    file = "devoirs/${a.id}/sujet.pdf",
                    answer = "devoirs/${a.id}/corrige.pdf"
                )
            }
            if (hasExtras) {
                items(8, key = { "pdf-extra-$it" }) { i ->
                    val sem = if (i < 3 || i == 6) 1 else 2
                    val name = if (i < 6) {
                        (if (ar) "فرض إضافي" else "Devoir supplémentaire") + " " + (i % 3 + 1)
                    } else {
                        if (ar) "تدريب نهاية الدورة" else "Examen blanc"
                    }
                    ImiPdfRow(
                        title = "$name · S$sem",
                        file = "extras/IMI-$i/sujet.pdf",
                        answer = "extras/IMI-$i/corrige.pdf"
                    )
                }
            }
        } else {
            val filtered = section == "exercices" && exerciseLessonFilterId != null
            val displayedLessons = lessons.filter { !filtered || it.id == exerciseLessonFilterId }
            if (filtered) {
                item(key = "exercise_filter_chip") {
                    val filteredTitle = catalog.lessonsById[exerciseLessonFilterId]?.title ?: exerciseLessonFilterId.orEmpty()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = filteredTitle,
                            color = Blue,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onClearExerciseFilter,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cours_clear_exercise_filter")
                        ) {
                            Text(ui.allLessonsFilter, color = Teal, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (displayedLessons.isEmpty()) {
                item(key = "cours_empty_$section") {
                    AcademyEmptyCard(
                        title = when (section) {
                            "resume" -> if (ar) "الملخصات" else "Résumés"
                            "exercices" -> ui.sectionExercices
                            else -> ui.sectionLecons
                        },
                        subtitle = ui.emptyCategory,
                        testTag = "cours_empty_$section"
                    )
                }
            }
            items(displayedLessons, key = { "pdf-$section-" + it.id }) { l ->
                val dir = "lessons/${l.id}/"
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ImiPdfRow(
                        title = l.title,
                        file = dir + section + ".pdf",
                        answer = if (section == "exercices") dir + "corrige.pdf" else null,
                        original = if (section == "cours" && path != null) ({ onOpenLesson(l, path) }) else null,
                        cardTestTag = if (section == "cours") "cours_lesson_card_${l.id}" else null
                    )
                    if (section == "exercices" && path?.id == "1AC-GENERAL-MATH") {
                        ImiPdfRow(
                            title = if (ar) "سلسلة إضافية · ${l.title}" else "Série supplémentaire · ${l.title}",
                            file = dir + "supplement.pdf",
                            answer = dir + "solution.pdf"
                        )
                    }
                }
            }
        }

        linkError?.let { err -> item(key = "link_error") { AcademyErrorCard(message = err) } }

        // References are surfaced cleanly separately (never counted as lessons)
        if (references.isNotEmpty()) {
            item(key = "references_header") {
                SectionHeading(title = "${ui.referencesTitle} (${references.size})", icon = Icons.Filled.Link, tint = Teal)
            }
            items(references, key = { it.id }) { ref ->
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable {
                            if (!SafeIntentHelper.openExternalHttpsUrl(context, ref.url)) {
                                linkError = ui.openLinkError
                            }
                        }
                        .testTag("cours_ref_${ref.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(ref.source, color = Blue, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(ref.languageTag, color = TextMuted, fontSize = 11.sp)
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = ui.openPdfBtn, tint = Blue, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ExerciseCard(
    exercise: ImiAcademyExercise,
    showSolution: Boolean,
    ui: AcademyV2Strings,
    onToggleSolution: () -> Unit
) {
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cours_exercise_card_${exercise.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Quiz, contentDescription = null, tint = Blue, modifier = Modifier.size(16.dp))
                    Text("${ui.sectionExercices} ${exercise.order}", color = Blue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = Purple.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            text = "${ui.difficultyLabel} ${exercise.difficulty}/3",
                            color = Purple,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (exercise.skillType.isNotBlank()) {
                        Surface(color = Teal.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp)) {
                            Text(
                                text = exercise.skillType,
                                color = Teal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
            Text(exercise.question, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
            OutlinedButton(
                onClick = onToggleSolution,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("cours_exercise_toggle_${exercise.id}")
            ) {
                Icon(
                    imageVector = if (showSolution) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(6.dp))
                Text(if (showSolution) ui.hideCorrection else ui.showCorrection, fontSize = 12.sp)
            }
            if (showSolution) {
                Surface(
                    color = SuccessColor.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SuccessColor.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cours_exercise_solution_${exercise.id}")
                ) {
                    Text(
                        text = exercise.solution,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AssignmentCard(
    assignment: ImiAcademyAssignment,
    expandedSolutions: MutableMap<String, Boolean>,
    ui: AcademyV2Strings
) {
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cours_assignment_${assignment.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(assignment.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (assignment.semester == 1 || assignment.semester == 2) {
                        Surface(color = Teal.copy(alpha = 0.14f), shape = RoundedCornerShape(20.dp)) {
                            Text(
                                text = "${ui.semesterPrefix} ${assignment.semester}",
                                color = Teal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(color = Blue.copy(alpha = 0.14f), shape = RoundedCornerShape(20.dp)) {
                        Text(
                            text = "/${assignment.maxPoints}",
                            color = Blue,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            assignment.tasks.forEach { task ->
                val taskKey = "${assignment.id}_t${task.order}"
                val shown = expandedSolutions[taskKey] == true
                val linkedLessons = task.lessonIds.ifEmpty { listOfNotNull(task.lessonId) }
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val ptsStr = if (task.points % 1.0 == 0.0) task.points.toInt().toString() else task.points.toString()
                        Text("${task.order}. ${task.title} ($ptsStr pts)", color = Teal, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        if (linkedLessons.isNotEmpty()) {
                            Text(
                                text = linkedLessons.joinToString(" • "),
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Text(task.question, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp)
                        TextButton(
                            onClick = { expandedSolutions[taskKey] = !shown },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cours_task_toggle_$taskKey")
                        ) {
                            Text(if (shown) ui.hideCorrection else ui.showCorrection, color = Blue, fontSize = 12.sp)
                        }
                        if (shown) {
                            Surface(
                                color = SuccessColor.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(task.solution, color = TextPrimary, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PastExamExternalCard(
    exam: ImiAcademyPastExam,
    ui: AcademyV2Strings,
    onOpen: () -> Unit
) {
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Teal.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("cours_past_exam_${exam.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = Teal.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = "${ui.externalPdfBadge} • ${exam.year}",
                        color = Teal,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Text(exam.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (exam.description.isNotBlank()) {
                Text(exam.description, color = TextMuted, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onOpen,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("cours_open_pdf_${exam.id}")
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(ui.openPdfBtn, fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun AcademyLessonReaderView(
    lesson: ImiAcademyLesson,
    pathLessons: List<ImiAcademyLesson>,
    onBack: () -> Unit,
    onOpenLesson: (ImiAcademyLesson) -> Unit,
    onOpenExercisesForLesson: (String) -> Unit
) {
    val language = LocalAppLanguage.current
    val ui = remember(language) { academyV2Strings(language) }
    val idx = pathLessons.indexOfFirst { it.id == lesson.id }
    val prev = if (idx > 0) pathLessons[idx - 1] else null
    val next = if (idx >= 0 && idx < pathLessons.lastIndex) pathLessons[idx + 1] else null

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("cours_lesson_reader"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("cours_lesson_back_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = ui.backLabel, tint = Blue)
                }
                Text(
                    text = "${lesson.levelId} • ${lesson.subjectId} • #${lesson.order}",
                    color = Teal,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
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
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(lesson.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)

                    if (lesson.objectives.isNotEmpty()) {
                        LessonSectionCard(title = ui.lessonObjectives, accent = Teal, items = lesson.objectives)
                    }
                    if (lesson.prerequisites.isNotEmpty()) {
                        LessonSectionCard(title = ui.lessonPrerequisites, accent = Purple, items = lesson.prerequisites)
                    }
                    if (lesson.introduction.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(ui.lessonIntro, color = Blue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(lesson.introduction, color = TextPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(ui.lessonExplanation, color = Blue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = lesson.explanation.ifBlank { lesson.lesson },
                            color = TextPrimary,
                            fontSize = 15.sp,
                            lineHeight = 23.sp
                        )
                    }

                    if (lesson.definitionsRules.isNotEmpty()) {
                        LessonSectionCard(title = ui.lessonDefinitions, accent = Purple, items = lesson.definitionsRules)
                    }

                    if (lesson.workedExamples.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(ui.lessonWorkedExamples, color = Blue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            lesson.workedExamples.forEach { ex ->
                                Surface(
                                    color = Blue.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Blue.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(ex.title, color = Blue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        if (ex.statement.isNotBlank()) {
                                            Text(ex.statement, color = TextPrimary, fontSize = 13.sp, lineHeight = 20.sp)
                                        }
                                        ex.steps.forEachIndexed { idxStep, st ->
                                            Text("${idxStep + 1}. $st", color = TextPrimary, fontSize = 13.sp, lineHeight = 20.sp)
                                        }
                                        val finalAns = ex.answer.ifBlank { ex.solution }
                                        if (finalAns.isNotBlank()) {
                                            Surface(
                                                color = SuccessColor.copy(alpha = 0.1f),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(finalAns, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(10.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (!lesson.example.isNullOrBlank()) {
                        Surface(
                            color = Blue.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Blue.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(ui.lessonExample, color = Blue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(lesson.example, color = TextPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                            }
                        }
                    }

                    if (!lesson.diagramNote.isNullOrBlank()) {
                        LessonSectionCard(title = ui.lessonDiagramNote, accent = Teal, items = listOf(lesson.diagramNote))
                    }
                    if (lesson.commonMistakes.isNotEmpty()) {
                        LessonSectionCard(title = ui.lessonCommonMistakes, accent = ErrorColor, items = lesson.commonMistakes)
                    }
                    if (lesson.summary.isNotBlank()) {
                        LessonSectionCard(title = ui.lessonSummary, accent = SuccessColor, items = listOf(lesson.summary))
                    }
                }
            }
        }
        item {
            Button(
                onClick = { onOpenExercisesForLesson(lesson.id) },
                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("cours_lesson_exercises_btn")
            ) {
                Icon(Icons.Filled.Quiz, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("${ui.lessonExercisesBtn} (${lesson.exerciseIds.size})", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    enabled = prev != null,
                    onClick = { prev?.let(onOpenLesson) },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("cours_lesson_prev_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(ui.previousLesson, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    enabled = next != null,
                    onClick = { next?.let(onOpenLesson) },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("cours_lesson_next_btn")
                ) {
                    Text(ui.nextLesson, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.size(4.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun LessonSectionCard(
    title: String,
    accent: Color,
    items: List<String>
) {
    if (items.isEmpty()) return
    Surface(
        color = accent.copy(alpha = 0.08f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            items.forEach { entry ->
                if (entry.isNotBlank()) {
                    Text(
                        text = if (items.size > 1) "• $entry" else entry,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                }
            }
        }
    }
}

