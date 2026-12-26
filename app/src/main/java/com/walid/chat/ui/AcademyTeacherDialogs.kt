package com.walid.chat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.CurriculumPublishPreview
import com.walid.chat.data.model.TeacherApplicationItem
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeacherApplicationDialog(
    repository: SocialAcademyRepository,
    levels: List<CurriculumNode>,
    subjects: List<CurriculumNode>,
    onSuccess: (String) -> Unit,
    onDismiss: () -> Unit,
    onSubmitDirect: (suspend (fullName: String, levelId: String, subjectId: String) -> Result<Unit>)? = null
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    var fullName by remember { mutableStateOf("") }
    var selectedLevelIds by remember { mutableStateOf(emptySet<String>()) }
    var selectedSubjectIds by remember { mutableStateOf(emptySet<String>()) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text(strings.academyCreateTeacherTitle) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it.take(80) },
                    label = { Text(strings.academyTeacherNameLabel) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("teacher_apply_name_input")
                )
                Text(strings.academyTeacherLevelsLabel, color = TextPrimary, fontSize = 12.sp)
                if (levels.isEmpty()) {
                    Text(strings.academyNoPublishedLevelsDesc, color = TextMuted, fontSize = 12.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        levels.forEach { level ->
                            val selected = level.id in selectedLevelIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedLevelIds = if (onSubmitDirect != null) {
                                        setOf(level.id)
                                    } else if (selected) {
                                        selectedLevelIds - level.id
                                    } else {
                                        selectedLevelIds + level.id
                                    }
                                },
                                label = { Text(level.localizedTitle(language), fontSize = 11.sp) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                Text(strings.academyTeacherSubjectsLabel, color = TextPrimary, fontSize = 12.sp)
                if (subjects.isEmpty()) {
                    Text(strings.academyNoPublishedChildrenDesc, color = TextMuted, fontSize = 12.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        subjects.forEach { subject ->
                            val selected = subject.id in selectedSubjectIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedSubjectIds = if (onSubmitDirect != null) {
                                        setOf(subject.id)
                                    } else if (selected) {
                                        selectedSubjectIds - subject.id
                                    } else {
                                        selectedSubjectIds + subject.id
                                    }
                                },
                                label = { Text(subject.localizedTitle(language), fontSize = 11.sp) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                error?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitting && fullName.trim().length >= 2 &&
                    selectedLevelIds.isNotEmpty() && selectedSubjectIds.isNotEmpty(),
                onClick = {
                    submitting = true
                    error = null
                    scope.launch {
                        try {
                            val submitResult = if (onSubmitDirect != null) {
                                onSubmitDirect(
                                    fullName.trim(),
                                    selectedLevelIds.first(),
                                    selectedSubjectIds.first()
                                )
                            } else {
                                repository.submitTeacherApplication(
                                    fullName = fullName,
                                    proofUrl = "",
                                    subjectIds = selectedSubjectIds.toList(),
                                    levelIds = selectedLevelIds.toList()
                                )
                            }
                            submitResult.onSuccess {
                                onSuccess(strings.pendingLabel)
                            }.onFailure { err ->
                                error = ServerErrorMapper.toLocalizedMessage(
                                    err,
                                    language,
                                    strings.academyServerErrorFallback
                                )
                            }
                        } finally {
                            submitting = false
                        }
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("teacher_apply_submit_button")
            ) {
                Text(
                    when {
                        submitting -> strings.loadingLabel
                        onSubmitDirect != null -> when (language.code) {
                            "ar" -> "بداية"
                            "fr" -> "Commencer"
                            else -> "Start"
                        }
                        else -> strings.sendBtn
                    }
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeacherProfileDialog(
    repository: SocialAcademyRepository,
    levels: List<CurriculumNode>,
    subjects: List<CurriculumNode>,
    onSuccess: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    var bio by remember { mutableStateOf("") }
    var selectedLevelIds by remember { mutableStateOf(emptySet<String>()) }
    var selectedSubjectIds by remember { mutableStateOf(emptySet<String>()) }
    var contentAgreed by remember { mutableStateOf(false) }
    var childSafetyAgreed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(strings.academyCreateTeacherTitle) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it.take(1200) },
                    label = { Text(strings.academyTeacherBioLabel) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("teacher_profile_bio_input")
                )
                Text(strings.academyTeacherLevelsLabel, color = TextPrimary, fontSize = 12.sp)
                if (levels.isEmpty()) {
                    Text(strings.academyNoPublishedLevelsDesc, color = TextMuted, fontSize = 12.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        levels.forEach { level ->
                            val selected = level.id in selectedLevelIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedLevelIds = if (selected) selectedLevelIds - level.id else selectedLevelIds + level.id
                                },
                                label = { Text(level.localizedTitle(language), fontSize = 11.sp) }
                            )
                        }
                    }
                }
                Text(strings.academyTeacherSubjectsLabel, color = TextPrimary, fontSize = 12.sp)
                if (subjects.isEmpty()) {
                    Text(strings.academyNoPublishedChildrenDesc, color = TextMuted, fontSize = 12.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        subjects.forEach { subject ->
                            val selected = subject.id in selectedSubjectIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedSubjectIds = if (selected) selectedSubjectIds - subject.id else selectedSubjectIds + subject.id
                                },
                                label = { Text(subject.localizedTitle(language), fontSize = 11.sp) }
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { contentAgreed = !contentAgreed }
                ) {
                    Checkbox(checked = contentAgreed, onCheckedChange = { contentAgreed = it })
                    Text(strings.academyContentAgreementLabel, fontSize = 12.sp, color = TextPrimary)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { childSafetyAgreed = !childSafetyAgreed }
                ) {
                    Checkbox(checked = childSafetyAgreed, onCheckedChange = { childSafetyAgreed = it })
                    Text(strings.academyChildSafetyAgreementLabel, fontSize = 12.sp, color = TextPrimary)
                }
                error?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && bio.trim().length >= 30 && contentAgreed && childSafetyAgreed &&
                    selectedLevelIds.isNotEmpty() && selectedSubjectIds.isNotEmpty(),
                onClick = {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            repository.saveTeacherProfile(
                                bio = bio,
                                subjectIds = selectedSubjectIds.toList(),
                                levelIds = selectedLevelIds.toList(),
                                contentAgreement = contentAgreed,
                                childSafetyAgreement = childSafetyAgreed
                            ).onSuccess {
                                onSuccess(strings.profileSavedSuccess)
                            }.onFailure { err ->
                                error = ServerErrorMapper.toLocalizedMessage(
                                    err,
                                    language,
                                    strings.academyServerErrorFallback
                                )
                            }
                        } finally {
                            saving = false
                        }
                    }
                },
                modifier = Modifier.testTag("teacher_profile_submit_button")
            ) { Text(if (saving) strings.loadingLabel else strings.academySaveTeacherPageBtn) }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@Composable
internal fun AdminTeacherReviewDialog(
    repository: SocialAcademyRepository,
    applications: List<TeacherApplicationItem>,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf("") }
    var busyUid by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (busyUid == null) onDismiss() },
        title = { Text("${strings.academyTeachersTab} (${applications.size})") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(500) },
                    label = { Text(strings.bioLabel) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
                if (applications.isEmpty()) {
                    Text(strings.academyNoTeachersYet, color = TextMuted, fontSize = 13.sp)
                } else {
                    applications.forEach { app ->
                        Surface(
                            color = SurfaceRaised,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(app.fullName.ifBlank { app.uid }, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("UID: ${app.uid}", color = TextMuted, fontSize = 11.sp)
                                if (InputSanitizer.isAllowedExternalHttpsUrl(app.proofUrl)) {
                                    TextButton(onClick = {
                                        if (!SafeIntentHelper.openExternalHttpsUrl(context, app.proofUrl)) {
                                            error = strings.mediaErrorUnreadable
                                        }
                                    }) {
                                        Text(strings.academyLiveWatchOpenUrlBtn, color = Blue, fontSize = 12.sp)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        enabled = busyUid == null,
                                        onClick = {
                                            busyUid = app.uid
                                            error = null
                                            scope.launch {
                                                try {
                                                    repository.reviewTeacherApplication(app.uid, approved = true, note = note)
                                                        .onSuccess { onFeedback("${strings.approvedLabel}: ${app.fullName}") }
                                                        .onFailure {
                                                            error = ServerErrorMapper.toLocalizedMessage(
                                                                it,
                                                                language,
                                                                strings.academyServerErrorFallback
                                                            )
                                                        }
                                                } finally {
                                                    busyUid = null
                                                }
                                            }
                                        }
                                    ) { Text(strings.chatsAcceptBtn, color = SuccessColor) }
                                    TextButton(
                                        enabled = busyUid == null,
                                        onClick = {
                                            busyUid = app.uid
                                            error = null
                                            scope.launch {
                                                try {
                                                    repository.reviewTeacherApplication(app.uid, approved = false, note = note)
                                                        .onSuccess { onFeedback("${strings.chatsRejectBtn}: ${app.fullName}") }
                                                        .onFailure {
                                                            error = ServerErrorMapper.toLocalizedMessage(
                                                                it,
                                                                language,
                                                                strings.academyServerErrorFallback
                                                            )
                                                        }
                                                } finally {
                                                    busyUid = null
                                                }
                                            }
                                        }
                                    ) { Text(strings.chatsRejectBtn, color = ErrorColor) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = busyUid == null, onClick = onDismiss) { Text(strings.close) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdminCurriculumPublishDialog(
    repository: SocialAcademyRepository,
    levels: List<CurriculumNode>,
    onPublished: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    var selectedScopeId by remember(levels) { mutableStateOf(levels.firstOrNull()?.id.orEmpty()) }
    var confirmation by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<CurriculumPublishPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(strings.academyLevelsHeader) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (levels.isEmpty()) {
                    Text(strings.academyNoPublishedLevelsDesc, color = TextMuted, fontSize = 13.sp)
                } else {
                    Text(strings.academyTeacherLevelsLabel, color = TextPrimary, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        levels.forEach { level ->
                            val suffix = if (level.status == "hidden") " (${strings.pendingLabel})" else ""
                            FilterChip(
                                selected = selectedScopeId == level.id,
                                onClick = {
                                    selectedScopeId = level.id
                                    preview = null
                                },
                                label = { Text("${level.localizedTitle(language)}$suffix", fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedButton(
                        enabled = !busy && selectedScopeId.isNotBlank(),
                        onClick = {
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    repository.publishCurriculum(selectedScopeId, dryRun = true)
                                        .onSuccess { preview = it }
                                        .onFailure {
                                            error = ServerErrorMapper.toLocalizedMessage(
                                                it,
                                                language,
                                                strings.academyServerErrorFallback
                                            )
                                        }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("${strings.previewActionsBtn} (${strings.academyDryRunLabel})") }

                    preview?.let { p ->
                        Text(
                            text = "${p.scopeId}: ${p.count}" +
                                if (p.byType.isNotEmpty()) " (${p.byType.entries.joinToString { "${it.key}:${it.value}" }})" else "",
                            color = Teal,
                            fontSize = 12.sp
                        )
                    }
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it.take(16) },
                        label = { Text("PUBLISH") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && selectedScopeId.isNotBlank() && confirmation.trim() == "PUBLISH",
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            repository.publishCurriculum(selectedScopeId, dryRun = false, confirmation = confirmation)
                                .onSuccess { res -> onPublished("${res.scopeId}: ${res.count}") }
                                .onFailure {
                                    error = ServerErrorMapper.toLocalizedMessage(
                                        it,
                                        language,
                                        strings.academyServerErrorFallback
                                    )
                                }
                        } finally {
                            busy = false
                        }
                    }
                }
            ) { Text(strings.confirm) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}
