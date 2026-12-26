package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.ImiLiveSessionRecord
import com.walid.chat.data.model.ImiReplayVideoRecord
import com.walid.chat.data.model.ImiTeacherPageRecord
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
import com.walid.chat.data.repository.ImiAcademyLiveRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch

/**
 * Shared Teacher Page displaying the teacher's active live session and the exact same
 * published `live_replay` records shown in the Vidéo tab. Only the owner may manage/delete.
 */
@Composable
internal fun AcademyTeacherPageView(
    teacherUid: String,
    teacherPage: ImiTeacherPageRecord?,
    liveSessions: List<ImiLiveSessionRecord>,
    allPublishedReplays: List<ImiReplayVideoRecord>,
    pendingConsentSessions: List<ImiLiveSessionRecord>,
    currentUid: String?,
    liveRepo: ImiAcademyLiveRepository,
    onBack: () -> Unit,
    onWatchSession: (ImiLiveSessionRecord) -> Unit,
    onPlayReplay: (ImiReplayVideoRecord) -> Unit,
    subjectIds: List<String> = listOf("MATH", "FR", "EN", "PC", "SVT")
) {
    val language = LocalAppLanguage.current
    val ui = remember(language) { academyV2Strings(language) }
    val scope = rememberCoroutineScope()
    val isOwner = !currentUid.isNullOrBlank() && currentUid == teacherUid

    var actionError by remember { mutableStateOf<String?>(null) }
    var activeConsent by remember { mutableStateOf<ImiLiveSessionRecord?>(null) }
    var showEditDialog by remember { mutableStateOf(false) }
    var editBusy by remember { mutableStateOf(false) }
    var editError by remember { mutableStateOf<String?>(null) }
    var activeReplayId by remember { mutableStateOf<String?>(null) }

    val activeLive = remember(liveSessions, teacherUid) {
        liveSessions.firstOrNull { it.teacherUid == teacherUid && it.status == "live" }
    }
    val teacherReplays = remember(allPublishedReplays, teacherUid) {
        ImiAcademyCatalogRepository.filterPublishedLiveReplays(allPublishedReplays)
            .filter { it.ownerUid == teacherUid }
    }
    var savedPageOverride by remember(teacherUid) { mutableStateOf<ImiTeacherPageRecord?>(null) }
    val effectivePage = savedPageOverride ?: teacherPage

    val displayName = effectivePage?.teacherName?.takeIf { it.isNotBlank() }
        ?: activeLive?.teacherName?.takeIf { it.isNotBlank() }
        ?: teacherReplays.firstOrNull()?.teacherName?.takeIf { it.isNotBlank() }
        ?: teacherUid

    val subjectId = effectivePage?.subjectId?.takeIf { it.isNotBlank() }
        ?: activeLive?.subjectId?.takeIf { it.isNotBlank() }
        ?: teacherReplays.firstOrNull()?.subjectId.orEmpty()

    var editName by remember(showEditDialog) {
        mutableStateOf(
            if (showEditDialog) effectivePage?.teacherName?.takeIf { it.isNotBlank() } ?: displayName else ""
        )
    }
    var editSubjectId by remember(showEditDialog) {
        mutableStateOf(
            if (showEditDialog) {
                effectivePage?.subjectId?.takeIf { it in subjectIds }
                    ?: subjectId.takeIf { it in subjectIds }
                    ?: ""
            } else {
                ""
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("academy_teacher_page_view"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tp_header_bar") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("teacher_page_back_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = ui.backLabel, tint = Blue)
                }
                Text(displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                if (isOwner) {
                    OutlinedButton(
                        onClick = {
                            editError = null
                            showEditDialog = true
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("teacher_page_edit_btn")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = ui.teacherPageEditBtn, tint = Blue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(ui.teacherPageEditBtn, color = Blue, fontSize = 12.sp)
                    }
                }
            }
        }

        item(key = "tp_profile_card") {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ImiAvatarCircle(
                        name = displayName,
                        photoUrl = effectivePage?.photoUrl ?: activeLive?.teacherPhotoUrl
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            if (effectivePage?.verified == true) {
                                Icon(Icons.Filled.Verified, contentDescription = null, tint = SuccessColor, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (subjectId.isNotBlank()) {
                            Text(subjectId, color = Teal, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        actionError?.let { err ->
            item(key = "tp_err") { AcademyErrorCard(message = err) }
        }

        // Owner-only pending consent prompts
        if (isOwner && pendingConsentSessions.isNotEmpty()) {
            items(pendingConsentSessions, key = { "tp_consent_${it.id}" }) { pending ->
                PendingConsentBannerCard(
                    session = pending,
                    ui = ui,
                    onReview = { activeConsent = pending }
                )
            }
        }

        item(key = "tp_live_heading") {
            Text(ui.teacherCurrentLive, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        item(key = "tp_live_body") {
            if (activeLive == null) {
                Text(ui.teacherNoCurrentLive, color = TextMuted, fontSize = 13.sp)
            } else {
                LiveSessionFeedCard(
                    session = activeLive,
                    isOwner = isOwner,
                    ui = ui,
                    onTeacherClick = {},
                    onWatchClick = { onWatchSession(activeLive) },
                    onEndClick = if (isOwner) {
                        {
                            scope.launch {
                                liveRepo.endLiveSession(activeLive.id, disconnected = false)
                                    .onFailure { err ->
                                        actionError = ServerErrorMapper.toLocalizedMessage(err, language, ui.liveConnectionFailedError)
                                    }
                            }
                        }
                    } else null
                )
            }
        }

        item(key = "tp_replays_heading") {
            Text(
                text = "${ui.teacherPublishedReplays} (${teacherReplays.size})",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }

        if (teacherReplays.isEmpty()) {
            item(key = "tp_replays_empty") {
                AcademyEmptyCard(
                    title = ui.videoEmpty,
                    subtitle = ui.videoNoUploadNote,
                    testTag = "teacher_page_empty_replays"
                )
            }
        } else {
            items(teacherReplays, key = { it.id }) { replay ->
                ReplayVideoCard(
                    replay = replay,
                    ui = ui,
                    isPlayingInline = activeReplayId == replay.id,
                    liveRepo = liveRepo,
                    onTeacherClick = {},
                    onPlayClick = {
                        if (activeReplayId != replay.id) {
                            activeReplayId = replay.id
                            onPlayReplay(replay)
                        }
                    },
                    onStopInline = {
                        if (activeReplayId == replay.id) activeReplayId = null
                    },
                    trailingAction = if (isOwner) {
                        {
                            OutlinedButton(
                                onClick = {
                                    actionError = null
                                    scope.launch {
                                        liveRepo.deleteOwnReplay(replay.id)
                                            .onFailure { err ->
                                                actionError = ServerErrorMapper.toLocalizedMessage(err, language, ui.openLinkError)
                                            }
                                    }
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("teacher_delete_replay_${replay.id}")
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = ui.teacherDeleteReplayBtn, tint = ErrorColor, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(ui.teacherDeleteReplayBtn, color = ErrorColor, fontSize = 11.sp)
                            }
                        }
                    } else null
                )
            }
        }
    }

    if (showEditDialog && isOwner) {
        val nameValidationMessage = when (language.code) {
            "ar" -> "يرجى إدخال اسم الأستاذ (من حرفين إلى 80 حرفاً)."
            "fr" -> "Veuillez saisir le nom du professeur (2 à 80 caractères)."
            "es" -> "Introduce el nombre del profesor (2 a 80 caracteres)."
            "de" -> "Bitte gib den Namen der Lehrkraft ein (2 bis 80 Zeichen)."
            "tr" -> "Lütfen öğretmen adını girin (2 ila 80 karakter)."
            else -> "Please enter the teacher name (2 to 80 characters)."
        }
        val subjectValidationMessage = when (language.code) {
            "ar" -> "يرجى اختيار مادة دراسية من القائمة."
            "fr" -> "Veuillez choisir une matière dans la liste."
            "es" -> "Selecciona una asignatura de la lista."
            "de" -> "Bitte wähle ein Fach aus der Liste."
            "tr" -> "Lütfen listeden bir ders seçin."
            else -> "Please choose a subject from the list."
        }
        val nameHasError = editError == nameValidationMessage
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Blue,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            errorBorderColor = ErrorColor,
            focusedLabelColor = Blue,
            unfocusedLabelColor = TextMuted,
            errorLabelColor = ErrorColor
        )
        AlertDialog(
            onDismissRequest = { if (!editBusy) showEditDialog = false },
            title = { Text(ui.teacherPageEditTitle, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = {
                            editName = it
                            if (nameHasError) editError = null
                        },
                        label = { Text(ui.teacherPageNameLabel) },
                        isError = nameHasError,
                        supportingText = if (nameHasError) {
                            { Text(nameValidationMessage, color = ErrorColor, fontSize = 11.sp) }
                        } else null,
                        singleLine = true,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("teacher_page_edit_name_input")
                    )
                    Text(ui.teacherPageSubjectLabel, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        subjectIds.forEach { subj ->
                            val isSelected = editSubjectId == subj
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    editSubjectId = subj
                                    if (editError == subjectValidationMessage) editError = null
                                },
                                leadingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                label = {
                                    Text(
                                        text = subj,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Blue,
                                    selectedLabelColor = androidx.compose.ui.graphics.Color.White,
                                    selectedLeadingIconColor = androidx.compose.ui.graphics.Color.White
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    selectedBorderColor = Blue
                                ),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                    if (editError != null && !nameHasError) {
                        Text(editError.orEmpty(), color = ErrorColor, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !editBusy,
                    onClick = {
                        val cleanName = editName.trim()
                        if (cleanName.length !in 2..80) {
                            editError = nameValidationMessage
                            return@Button
                        }
                        if (editSubjectId !in subjectIds) {
                            editError = subjectValidationMessage
                            return@Button
                        }
                        editBusy = true
                        editError = null
                        scope.launch {
                            try {
                                liveRepo.upsertTeacherPage(
                                    teacherName = cleanName,
                                    subjectId = editSubjectId,
                                    photoUrl = effectivePage?.photoUrl
                                ).onSuccess { saved ->
                                    savedPageOverride = saved
                                    showEditDialog = false
                                }.onFailure { err ->
                                    editError = ServerErrorMapper.toLocalizedMessage(err, language, ui.liveConnectionFailedError)
                                }
                            } finally {
                                editBusy = false
                            }
                        }
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("teacher_page_edit_save_btn")
                ) {
                    Text(ui.teacherPageSaveBtn)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !editBusy,
                    onClick = { showEditDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(ui.cancelLabel)
                }
            }
        )
    }

    activeConsent?.let { pending ->
        ImiReplayConsentDialog(
            session = pending,
            liveRepo = liveRepo,
            ui = ui,
            onDismiss = { activeConsent = null }
        )
    }
}
