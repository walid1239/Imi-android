package com.walid.chat.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.google.firebase.firestore.FirebaseFirestore
import com.walid.chat.R
import com.walid.chat.academy.live.AcademyLiveLimits
import com.walid.chat.academy.live.AcademyLiveLocalRecorder
import com.walid.chat.academy.live.AcademyLiveWebRtcManager
import com.walid.chat.academy.live.LiveDurationPreset
import com.walid.chat.academy.live.LocalRecordingMeter
import com.walid.chat.academy.live.LocalReplayArtifact
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.ImiAcademyCatalog
import com.walid.chat.data.model.ImiLiveFlowState
import com.walid.chat.data.model.ImiLiveSessionRecord
import com.walid.chat.data.model.ImiTeacherPageRecord
import com.walid.chat.data.repository.AcademyUrlHelper
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
import com.walid.chat.data.repository.ImiAcademyLiveRepository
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
import org.webrtc.PeerConnection
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
internal fun AcademyLiveTabContent(
    catalog: ImiAcademyCatalog,
    liveSessions: List<ImiLiveSessionRecord>,
    pendingConsentSessions: List<ImiLiveSessionRecord>,
    ownTeacherPage: ImiTeacherPageRecord?,
    isTeacherVerified: Boolean,
    currentUid: String?,
    isOnline: Boolean,
    liveRepo: ImiAcademyLiveRepository,
    errorMessage: String?,
    onOpenTeacherPage: (String) -> Unit,
    onWatchSession: (ImiLiveSessionRecord) -> Unit,
    onOpenTeacherApplication: (() -> Unit)? = null
) {
    val language = LocalAppLanguage.current
    val ui = remember(language) { academyV2Strings(language) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var flowState by remember { mutableStateOf(ImiLiveFlowState.IDLE) }
    var flowError by remember { mutableStateOf<String?>(null) }
    var flowNotice by remember { mutableStateOf<String?>(null) }
    var activeStartSessionId by remember { mutableStateOf<String?>(null) }
    var activeConsentSession by remember { mutableStateOf<ImiLiveSessionRecord?>(null) }
    var busy by remember { mutableStateOf(false) }

    // Active WebRTC P2P broadcaster + automatic private local recording state
    var activeWebRtcManager by remember { mutableStateOf<AcademyLiveWebRtcManager?>(null) }
    var activeBroadcastSessionId by remember { mutableStateOf<String?>(null) }
    var activeBroadcastTitle by remember { mutableStateOf("") }
    var activeBroadcastLevelId by remember { mutableStateOf("") }
    var activeBroadcastTrackId by remember { mutableStateOf("") }
    var localVideoTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var connectedPeers by remember { mutableStateOf(0) }
    var localRecorder by remember { mutableStateOf<AcademyLiveLocalRecorder?>(null) }
    val recordingMeter by (localRecorder?.meter?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(LocalRecordingMeter()) })

    // Post-end automatic local replay consent & upload state
    var pendingArtifact by remember { mutableStateOf<LocalReplayArtifact?>(null) }
    var pendingArtifactSession by remember { mutableStateOf<ImiLiveSessionRecord?>(null) }
    var showLocalConsentDialog by remember { mutableStateOf(false) }
    var uploadedReplayUrl by remember { mutableStateOf<String?>(null) }
    var uploadPercent by remember { mutableStateOf<Int?>(null) }
    var uploadError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            // Stop active recording/broadcast cleanly without wiping a finalized replay awaiting consent.
            val recorderToStop = localRecorder
            if (recorderToStop != null) {
                val saved = runCatching { recorderToStop.stop() }.getOrNull()
                if (saved != null && pendingArtifact == null) {
                    // Keep finalized local file protected in cache until user reviews or 7d stale sweep.
                } else if (saved == null && pendingArtifact == null) {
                    recorderToStop.discard(null)
                }
            }
            localRecorder = null
            activeWebRtcManager?.release()
            activeWebRtcManager = null
        }
    }

    // Simplified Start Live state: level + subject only
    var justSaved by remember(currentUid, ownTeacherPage) {
        mutableStateOf<ImiTeacherPageRecord?>(null)
    }
    val teacherPageNow = justSaved ?: ownTeacherPage?.takeIf { it.teacherUid == currentUid }
    val validSubjectIds = remember(catalog) { catalog.subjects.map { it.id }.toSet() }
    var draftLevelId by remember(catalog) { mutableStateOf(catalog.levels.firstOrNull()?.id ?: "1AC") }
    var draftSubjectId by remember(flowState == ImiLiveFlowState.PREPARE, teacherPageNow, catalog) {
        mutableStateOf(
            teacherPageNow?.subjectId?.takeIf { it in validSubjectIds }
                ?: catalog.subjects.firstOrNull()?.id
                ?: "MATH"
        )
    }
    var pageName by remember(flowState == ImiLiveFlowState.CREATE_PAGE) {
        mutableStateOf(if (flowState == ImiLiveFlowState.CREATE_PAGE) teacherPageNow?.teacherName.orEmpty() else "")
    }
    var pageLevelId by remember(flowState == ImiLiveFlowState.CREATE_PAGE, catalog) {
        mutableStateOf(
            draftLevelId.takeIf { id -> catalog.levels.any { it.id == id } }
                ?: catalog.levels.firstOrNull()?.id
                ?: "1AC"
        )
    }
    var pendingStartAfterPageSave by remember { mutableStateOf(false) }
    var pageSubjectId by remember(flowState == ImiLiveFlowState.CREATE_PAGE, catalog) {
        mutableStateOf(
            if (flowState == ImiLiveFlowState.CREATE_PAGE) {
                draftSubjectId.takeIf { it in validSubjectIds }
                    ?: teacherPageNow?.subjectId?.takeIf { it in validSubjectIds }
                    ?: catalog.subjects.firstOrNull()?.id.orEmpty()
            } else {
                ""
            }
        )
    }

    fun releaseActiveBroadcast() {
        activeWebRtcManager?.setAudioSamplesListener(null)
        activeWebRtcManager?.release()
        activeWebRtcManager = null
        localVideoTrack = null
        activeBroadcastSessionId = null
        activeBroadcastTitle = ""
        activeBroadcastLevelId = ""
        activeBroadcastTrackId = ""
        connectedPeers = 0
    }

    fun uploadAndPublishArtifact(session: ImiLiveSessionRecord, artifact: LocalReplayArtifact) {
        busy = true
        uploadError = null
        uploadPercent = 0
        scope.launch {
            try {
                liveRepo.publishRecordedReplay(
                    session = session,
                    file = artifact.file,
                    durationSec = artifact.durationSec,
                    onProgress = { pct -> mainHandler.post { uploadPercent = pct } }
                ).onSuccess {
                    artifact.file.delete()
                    showLocalConsentDialog = false
                    pendingArtifact = null
                    pendingArtifactSession = null
                    uploadedReplayUrl = null
                    uploadPercent = null
                    uploadError = null
                }.onFailure { err ->
                    uploadPercent = null
                    uploadError = ServerErrorMapper.toLocalizedMessage(err, language, ui.liveUploadFailedMsg)
                }
            } finally {
                busy = false
            }
        }
    }

    fun discardLocalArtifact(session: ImiLiveSessionRecord?, artifact: LocalReplayArtifact?) {
        artifact?.file?.delete()
        if (session != null && (session.workflowState == "awaiting_consent" || session.workflowState == "save_failed")) {
            scope.launch {
                runCatching { liveRepo.decideReplayConsent(session.id, "consent_decline") }
            }
        }
        showLocalConsentDialog = false
        pendingArtifact = null
        pendingArtifactSession = null
        uploadedReplayUrl = null
        uploadPercent = null
        uploadError = null
    }

    fun executePrepareAndConnect(
        overrideLevelId: String? = null,
        overrideSubjectId: String? = null,
        overrideTeacherName: String? = null
    ) {
        val resolvedLevelId = catalog.levels.firstOrNull { it.id == (overrideLevelId ?: draftLevelId) }?.id
            ?: catalog.levels.firstOrNull()?.id
            ?: "1AC"
        val resolvedSubjectId = catalog.subjects.firstOrNull { it.id == (overrideSubjectId ?: draftSubjectId) }?.id
            ?: teacherPageNow?.subjectId?.takeIf { it in validSubjectIds }
            ?: catalog.subjects.firstOrNull()?.id
            ?: "MATH"
        val tracks = ImiAcademyCatalogRepository.tracksForLevel(catalog, resolvedLevelId)
        val resolvedTrackId = tracks.firstOrNull()?.id ?: resolvedLevelId
        val autoTitle = buildString {
            append(resolvedSubjectId)
            append(" • ")
            append(resolvedLevelId)
            val teacherLabel = (overrideTeacherName ?: teacherPageNow?.teacherName)?.trim().orEmpty()
            if (teacherLabel.isNotBlank()) {
                append(" — ")
                append(teacherLabel)
            }
        }.trim().take(120)

        if (activeBroadcastSessionId != null) {
            flowError = if (language.code == "ar") "لديك بث مباشر نشط بالفعل." else "Un direct est déjà actif."
            return
        }
        flowError = null
        flowNotice = null
        flowState = ImiLiveFlowState.CONNECTING
        busy = true
        scope.launch {
            try {
                val prep = liveRepo.prepareLiveStart(
                    title = autoTitle,
                    levelId = resolvedLevelId,
                    trackId = resolvedTrackId,
                    lessonId = null,
                    streamUrl = null,
                    subjectId = resolvedSubjectId
                )
                prep.onFailure { err ->
                    flowState = ImiLiveFlowState.PREPARE
                    flowError = ServerErrorMapper.toLocalizedMessage(err, language, ui.liveConnectionFailedError)
                }.onSuccess { result ->
                    activeStartSessionId = result.sessionId
                    flowNotice = null
                    val connectRes = liveRepo.markLiveConnected(result.sessionId, null)
                    connectRes.onSuccess {
                        val db = liveRepo.firestoreDbOrNull()
                        if (db != null) {
                            localRecorder?.discard(null)
                            localRecorder = null
                            releaseActiveBroadcast()
                            val mgr = AcademyLiveWebRtcManager(context, db)
                            val recorder = AcademyLiveLocalRecorder(context)
                            mgr.setAudioSamplesListener { rate, channels, pcm ->
                                recorder.onAudioSamples(rate, channels, pcm)
                            }
                            localRecorder = recorder
                            activeWebRtcManager = mgr
                            activeBroadcastSessionId = result.sessionId
                            activeBroadcastTitle = autoTitle
                            activeBroadcastLevelId = resolvedLevelId
                            activeBroadcastTrackId = resolvedTrackId
                            connectedPeers = 0
                            val iceConfig = liveRepo.fetchIceConfig()
                            mgr.startBroadcast(
                                sessionId = result.sessionId,
                                onViewerCountChanged = { count -> mainHandler.post { connectedPeers = count } },
                                onLocalVideoReady = { track ->
                                    mainHandler.post {
                                        localVideoTrack = track
                                        if (track != null) {
                                            recorder.start(result.sessionId, track, LiveDurationPreset.AUTO)
                                        } else {
                                            recorder.discard(null)
                                            localRecorder = null
                                            val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                                PackageManager.PERMISSION_GRANTED
                                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                                PackageManager.PERMISSION_GRANTED
                                            if (!hasCam || !hasMic) {
                                                flowError = ui.livePermissionDeniedError
                                            }
                                        }
                                    }
                                },
                                iceServers = iceConfig.servers,
                                onError = { errMsg -> mainHandler.post { flowError = errMsg } }
                            )
                        }
                        flowState = ImiLiveFlowState.IDLE
                    }.onFailure { err ->
                        // Clean failure transition so session never lingers as fake live
                        scope.launch { liveRepo.markLiveConnectionFailed(result.sessionId) }
                        flowState = ImiLiveFlowState.PREPARE
                        flowError = ServerErrorMapper.toLocalizedMessage(err, language, ui.liveConnectionFailedError)
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val cameraOk = grants[Manifest.permission.CAMERA] == true
        val micOk = grants[Manifest.permission.RECORD_AUDIO] == true
        if (cameraOk && micOk) {
            executePrepareAndConnect()
        } else {
            flowError = ui.livePermissionDeniedError
        }
    }

    fun startPlusFlow() {
        flowError = null
        flowNotice = null
        if (currentUid.isNullOrBlank()) {
            flowError = ui.authRequiredNotice
            return
        }
        pendingStartAfterPageSave = false
        // Always choose Subject & Level first; page name is asked once after that if missing.
        flowState = ImiLiveFlowState.PREPARE
    }

    fun handleEndSession(session: ImiLiveSessionRecord) {
        val capturedArtifact = localRecorder?.stop()
        localRecorder = null
        if (activeBroadcastSessionId == session.id || activeWebRtcManager != null) {
            releaseActiveBroadcast()
        }
        busy = true
        scope.launch {
            var autoUploadPair: Pair<ImiLiveSessionRecord, LocalReplayArtifact>? = null
            try {
                liveRepo.endLiveSession(session.id, disconnected = false)
                    .onSuccess { res ->
                        val ended = session.copy(
                            status = "ended",
                            workflowState = res.workflowState,
                            recordingAvailable = capturedArtifact != null || res.recordingReady
                        )
                        if (capturedArtifact != null) {
                            pendingArtifact = capturedArtifact
                            pendingArtifactSession = ended
                            uploadedReplayUrl = null
                            uploadPercent = null
                            uploadError = null
                            showLocalConsentDialog = true
                            if (liveRepo.isSparkDirectMode()) {
                                autoUploadPair = ended to capturedArtifact
                            }
                        } else if (res.workflowState == "awaiting_consent") {
                            activeConsentSession = ended.copy(workflowState = "awaiting_consent")
                        }
                    }
                    .onFailure { err ->
                        flowError = ServerErrorMapper.toLocalizedMessage(err, language, ui.liveConnectionFailedError)
                        if (capturedArtifact != null) {
                            pendingArtifact = capturedArtifact
                            pendingArtifactSession = session.copy(status = "ended")
                            showLocalConsentDialog = true
                        }
                    }
            } finally {
                busy = false
            }
            autoUploadPair?.let { (ended, artifact) ->
                uploadAndPublishArtifact(ended, artifact)
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("academy_live_tab_content"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!isOnline) {
            item(key = "live_offline") { AcademyOfflineCard() }
        }
        if (errorMessage != null) {
            item(key = "live_err") { AcademyErrorCard(message = errorMessage) }
        }
        if (flowError != null && flowState == ImiLiveFlowState.IDLE) {
            item(key = "live_flow_err") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AcademyErrorCard(message = flowError!!)
                    if (flowError == ui.livePermissionDeniedError) {
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(
                                text = when (language.code) {
                                    "ar" -> "فتح إعدادات الصلاحيات"
                                    "fr" -> "Ouvrir les paramètres"
                                    else -> "Open app settings"
                                },
                                color = Blue
                            )
                        }
                    }
                }
            }
        }
        if (!flowNotice.isNullOrBlank() && flowState == ImiLiveFlowState.IDLE) {
            item(key = "live_notice") {
                AcademyNoticeCard(message = flowNotice!!, tint = Teal)
            }
        }

        // Top action bar with + button (Démarrer un direct) + active page switcher
        item(key = "live_header_bar") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${ui.tabLive} (${liveSessions.size})",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Button(
                        onClick = { startPlusFlow() },
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("academy_live_start_plus_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(ui.liveStartPlus, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                val savedPage = teacherPageNow?.takeIf { it.teacherName.isNotBlank() }
                if (savedPage != null) {
                    val publishAsLabel = when (language.code) {
                        "ar" -> "صفحة النشر: ${savedPage.teacherName}"
                        "fr" -> "Page active : ${savedPage.teacherName}"
                        else -> "Publishing as: ${savedPage.teacherName}"
                    }
                    val changePageLabel = when (language.code) {
                        "ar" -> "تغيير الصفحة"
                        "fr" -> "Changer"
                        else -> "Change page"
                    }
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = publishAsLabel,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    flowError = null
                                    pendingStartAfterPageSave = false
                                    flowState = ImiLiveFlowState.CREATE_PAGE
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("academy_live_change_page_btn")
                            ) {
                                Text(changePageLabel, color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    val createPromptLabel = when (language.code) {
                        "ar" -> "أنشئ صفحتك لنشر البث والفيديو باسمها"
                        "fr" -> "Créez votre page pour publier vos directs et vidéos"
                        else -> "Create your page to publish live and videos"
                    }
                    val createPageLabel = when (language.code) {
                        "ar" -> "إنشاء صفحة"
                        "fr" -> "Créer une page"
                        else -> "Create page"
                    }
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = createPromptLabel,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    if (currentUid.isNullOrBlank()) {
                                        flowError = if (language.code == "ar") {
                                            "سجّل الدخول أولاً لإنشاء صفحة."
                                        } else {
                                            "Please sign in first to create a page."
                                        }
                                    } else {
                                        flowError = null
                                        pendingStartAfterPageSave = false
                                        flowState = ImiLiveFlowState.CREATE_PAGE
                                    }
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("academy_live_create_page_btn")
                            ) {
                                Text(createPageLabel, color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Active broadcaster preview panel (WebRTC P2P)
        val activeSessionId = activeBroadcastSessionId
        val activeMgr = activeWebRtcManager
        if (activeSessionId != null && activeMgr != null) {
            val activeSessionRecord = liveSessions.firstOrNull { it.id == activeSessionId }
                ?: ImiLiveSessionRecord(
                    id = activeSessionId,
                    title = activeBroadcastTitle.ifBlank { ui.liveBroadcasterActiveTitle },
                    teacherUid = currentUid.orEmpty(),
                    teacherName = teacherPageNow?.teacherName.orEmpty(),
                    teacherPhotoUrl = teacherPageNow?.photoUrl,
                    subjectId = teacherPageNow?.subjectId.orEmpty(),
                    levelId = activeBroadcastLevelId,
                    trackId = activeBroadcastTrackId,
                    status = "live",
                    workflowState = "live",
                    broadcastMode = "webrtc_p2p",
                    recordingAvailable = true
                )
            item(key = "active_broadcaster_panel") {
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.5.dp, ErrorColor.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("academy_live_broadcaster_panel")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val simpleLiveLabel = when (language.code) {
                                    "ar" -> "بث مباشر"
                                    "fr" -> "En direct"
                                    else -> "Live"
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(ErrorColor)
                                    )
                                    Text(
                                        text = simpleLiveLabel,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.testTag("live_connected_peers")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Visibility,
                                            contentDescription = ui.liveViewersSuffix,
                                            tint = TextMuted,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "$connectedPeers",
                                            color = TextMuted,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    val timerText = if (recordingMeter.isRecording) {
                                        val mins = recordingMeter.elapsedSec / 60
                                        val secs = recordingMeter.elapsedSec % 60
                                        "%02d:%02d".format(mins, secs)
                                    } else {
                                        recordingMeter.errorMessage
                                    }
                                    if (!timerText.isNullOrBlank()) {
                                        Text(
                                            text = timerText,
                                            color = if (recordingMeter.overBudget || recordingMeter.errorMessage != null) ErrorColor else TextMuted,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.testTag("live_recording_meter")
                                        )
                                    }
                                }
                            }
                            Button(
                                enabled = !busy,
                                colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                                onClick = { handleEndSession(activeSessionRecord) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("live_broadcaster_end_btn")
                            ) {
                                Text(ui.liveEndBtn, color = Color.White, fontSize = 12.sp)
                            }
                        }
                        val eglCtx = activeMgr.eglContext
                        val track = localVideoTrack
                        if (eglCtx != null && track != null) {
                            WebRtcVideoRendererBox(
                                eglContext = eglCtx,
                                videoTrack = track,
                                mirror = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }
                    }
                }
            }
        }

        // Pending private local recording banner if teacher tapped "Later (keep private)"
        val savedArtifact = pendingArtifact
        val savedArtifactSession = pendingArtifactSession
        if (savedArtifact != null && savedArtifactSession != null && !showLocalConsentDialog) {
            item(key = "pending_local_recording") {
                Surface(
                    color = Purple.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Purple.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLocalConsentDialog = true }
                        .testTag("pending_local_recording_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(savedArtifactSession.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(ui.consentPromptTitle, color = Purple, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { showLocalConsentDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = SuccessColor),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(ui.consentApproveBtn, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Pending consent prompts owned by the signed-in teacher
        if (pendingConsentSessions.isNotEmpty()) {
            items(pendingConsentSessions, key = { "consent_${it.id}" }) { pending ->
                PendingConsentBannerCard(
                    session = pending,
                    ui = ui,
                    onReview = { activeConsentSession = pending }
                )
            }
        }

        if (liveSessions.isEmpty()) {
            item(key = "live_empty_state") {
                AcademyEmptyCard(
                    title = ui.liveEmpty,
                    subtitle = ui.liveNoReplayNotice,
                    testTag = "academy_live_empty"
                )
            }
        } else {
            items(liveSessions, key = { it.id }) { session ->
                LiveSessionFeedCard(
                    session = session,
                    isOwner = !currentUid.isNullOrBlank() && session.teacherUid == currentUid,
                    ui = ui,
                    onTeacherClick = { onOpenTeacherPage(session.teacherUid) },
                    onWatchClick = { onWatchSession(session) },
                    onEndClick = { handleEndSession(session) }
                )
            }
        }
    }

    // Create / edit unique teacher page dialog
    if (flowState == ImiLiveFlowState.CREATE_PAGE) {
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
        val nameHasError = flowError == nameValidationMessage
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Blue,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            errorBorderColor = ErrorColor,
            focusedLabelColor = Blue,
            unfocusedLabelColor = TextMuted,
            errorLabelColor = ErrorColor
        )
        AlertDialog(
            onDismissRequest = { if (!busy) flowState = ImiLiveFlowState.IDLE },
            title = {
                val hasExisting = teacherPageNow?.teacherName?.isNotBlank() == true
                val dialogTitle = if (hasExisting) {
                    when (language.code) {
                        "ar" -> "تغيير الصفحة"
                        "fr" -> "Changer de page"
                        else -> "Change page"
                    }
                } else {
                    when (language.code) {
                        "ar" -> "إنشاء صفحة"
                        "fr" -> "Créer une page"
                        else -> "Create page"
                    }
                }
                Text(dialogTitle, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = pageName,
                        onValueChange = {
                            pageName = it
                            if (nameHasError) flowError = null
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
                            .testTag("teacher_page_name_input")
                    )
                    Text(ui.labelLevel, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        catalog.levels.forEach { lvl ->
                            val isSelected = pageLevelId == lvl.id
                            FilterChip(
                                selected = isSelected,
                                onClick = { pageLevelId = lvl.id },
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
                                        text = lvl.id,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Blue,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    selectedBorderColor = Blue
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("teacher_page_level_${lvl.id}")
                            )
                        }
                    }
                    Text(ui.teacherPageSubjectLabel, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        catalog.subjects.forEach { subj ->
                            val isSelected = pageSubjectId == subj.id
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    pageSubjectId = subj.id
                                    if (flowError == subjectValidationMessage) flowError = null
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
                                        text = subj.id,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Blue,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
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
                    if (flowError != null && !nameHasError) {
                        Text(flowError.orEmpty(), color = ErrorColor, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        val cleanName = pageName.trim()
                        if (cleanName.length !in 2..80) {
                            flowError = nameValidationMessage
                            return@Button
                        }
                        if (pageSubjectId !in validSubjectIds) {
                            flowError = subjectValidationMessage
                            return@Button
                        }
                        busy = true
                        flowError = null
                        scope.launch {
                            var autoStartAfterSave: Triple<String, String, String>? = null
                            var requestPermissionsAfterSave = false
                            try {
                                liveRepo.upsertTeacherPage(
                                    teacherName = cleanName,
                                    subjectId = pageSubjectId,
                                    photoUrl = teacherPageNow?.photoUrl
                                ).onSuccess { saved ->
                                    justSaved = saved
                                    draftLevelId = pageLevelId
                                    draftSubjectId = pageSubjectId
                                    if (liveRepo.isSparkDirectMode()) {
                                        if (pendingStartAfterPageSave) {
                                            pendingStartAfterPageSave = false
                                            val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                                PackageManager.PERMISSION_GRANTED
                                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                                PackageManager.PERMISSION_GRANTED
                                            if (hasCam && hasMic) {
                                                autoStartAfterSave = Triple(pageLevelId, pageSubjectId, saved.teacherName)
                                            } else {
                                                flowState = ImiLiveFlowState.PREPARE
                                                requestPermissionsAfterSave = true
                                            }
                                        } else {
                                            flowState = ImiLiveFlowState.IDLE
                                        }
                                    } else if (isTeacherVerified || saved.verified) {
                                        flowState = ImiLiveFlowState.PREPARE
                                    } else {
                                        flowState = ImiLiveFlowState.WAITING
                                    }
                                }.onFailure { err ->
                                    flowError = ServerErrorMapper.toLocalizedMessage(err, language, ui.liveConnectionFailedError)
                                }
                            } finally {
                                busy = false
                            }
                            val startParams = autoStartAfterSave
                            if (startParams != null) {
                                val (lvlId, subjId, tName) = startParams
                                executePrepareAndConnect(
                                    overrideLevelId = lvlId,
                                    overrideSubjectId = subjId,
                                    overrideTeacherName = tName
                                )
                            } else if (requestPermissionsAfterSave) {
                                mediaPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("teacher_page_save_btn")
                ) {
                    Text(
                        if (liveRepo.isSparkDirectMode() && pendingStartAfterPageSave) {
                            ui.liveStartButton
                        } else {
                            ui.teacherPageSaveBtn
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = {
                    pendingStartAfterPageSave = false
                    flowState = ImiLiveFlowState.IDLE
                }) {
                    Text(ui.cancelLabel)
                }
            }
        )
    }

    // Waiting verification state (never bypasses teacherVerified claim)
    if (flowState == ImiLiveFlowState.WAITING) {
        AlertDialog(
            onDismissRequest = { flowState = ImiLiveFlowState.IDLE },
            title = { Text(ui.teacherWaitingVerificationTitle, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ui.teacherWaitingVerificationBody, fontSize = 13.sp, lineHeight = 19.sp)
                }
            },
            confirmButton = {
                if (onOpenTeacherApplication != null) {
                    Button(
                        onClick = {
                            flowState = ImiLiveFlowState.IDLE
                            onOpenTeacherApplication()
                        },
                        modifier = Modifier.testTag("teacher_waiting_apply_btn")
                    ) {
                        Text(ui.teacherPageSaveBtn)
                    }
                } else {
                    Button(onClick = { flowState = ImiLiveFlowState.IDLE }) { Text(ui.closeLabel) }
                }
            },
            dismissButton = {
                TextButton(onClick = { flowState = ImiLiveFlowState.IDLE }) { Text(ui.closeLabel) }
            }
        )
    }

    // Simplified Start Live dialog: Level + Subject + Start Live
    if (flowState == ImiLiveFlowState.PREPARE || flowState == ImiLiveFlowState.CONNECTING) {
        AlertDialog(
            onDismissRequest = { if (!busy) flowState = ImiLiveFlowState.IDLE },
            title = { Text(ui.liveStartPlus, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(ui.labelLevel, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        catalog.levels.forEach { lvl ->
                            val isSelected = draftLevelId == lvl.id
                            FilterChip(
                                selected = isSelected,
                                onClick = { draftLevelId = lvl.id },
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
                                        text = lvl.id,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Blue,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    selectedBorderColor = Blue
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("live_start_level_${lvl.id}")
                            )
                        }
                    }

                    Text(ui.teacherPageSubjectLabel, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        catalog.subjects.forEach { subj ->
                            val isSelected = draftSubjectId == subj.id
                            FilterChip(
                                selected = isSelected,
                                onClick = { draftSubjectId = subj.id },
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
                                        text = subj.id,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Blue,
                                    selectedLabelColor = Color.White,
                                    selectedLeadingIconColor = Color.White
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    selectedBorderColor = Blue
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("live_start_subject_${subj.id}")
                            )
                        }
                    }

                    val savedPage = teacherPageNow?.takeIf { it.teacherName.isNotBlank() }
                    if (savedPage != null) {
                        val activePageLabel = when (language.code) {
                            "ar" -> "النشر باسم: ${savedPage.teacherName}"
                            "fr" -> "Publier sous : ${savedPage.teacherName}"
                            else -> "Publishing as: ${savedPage.teacherName}"
                        }
                        val changePageLabel = when (language.code) {
                            "ar" -> "تغيير الصفحة"
                            "fr" -> "Changer"
                            else -> "Change page"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = activePageLabel,
                                color = Teal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    pendingStartAfterPageSave = true
                                    flowError = null
                                    flowState = ImiLiveFlowState.CREATE_PAGE
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("live_change_page_btn")
                            ) {
                                Text(changePageLabel, color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        val firstTimeHint = when (language.code) {
                            "ar" -> "في الخطوة التالية ستختار اسم صفحتك (مرة واحدة فقط)."
                            "fr" -> "À l’étape suivante, choisissez le nom de votre page (une seule fois)."
                            else -> "Next, you’ll choose your page name (first time only)."
                        }
                        Text(
                            text = firstTimeHint,
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }

                    if (flowState == ImiLiveFlowState.CONNECTING) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(ui.liveConnectingLabel, fontSize = 12.sp, color = Teal)
                        }
                    }
                    flowError?.let { errText ->
                        Text(errText, color = ErrorColor, fontSize = 12.sp)
                        if (errText == ui.livePermissionDeniedError) {
                            TextButton(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(
                                    text = when (language.code) {
                                        "ar" -> "فتح إعدادات الصلاحيات"
                                        "fr" -> "Ouvrir les paramètres"
                                        else -> "Open app settings"
                                    },
                                    color = Blue,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val hasSavedPage = teacherPageNow != null && teacherPageNow.teacherName.isNotBlank()
                val nextLabel = when (language.code) {
                    "ar" -> "التالي"
                    "fr" -> "Suivant"
                    else -> "Next"
                }
                Button(
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                    onClick = {
                        if (!hasSavedPage) {
                            // First time only: ask for page name after Subject & Level are selected.
                            pendingStartAfterPageSave = true
                            flowError = null
                            flowState = ImiLiveFlowState.CREATE_PAGE
                        } else if (!isTeacherVerified && !liveRepo.isSparkDirectMode()) {
                            flowState = ImiLiveFlowState.WAITING
                        } else {
                            val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (hasCam && hasMic) {
                                executePrepareAndConnect()
                            } else {
                                mediaPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("live_start_confirm_btn")
                ) {
                    Text(if (hasSavedPage) ui.liveStartButton else nextLabel, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { flowState = ImiLiveFlowState.IDLE }) {
                    Text(ui.cancelLabel)
                }
            }
        )
    }

    // Owner-only automatic local recording consent + upload/delete modal
    val localArt = pendingArtifact
    val localArtSess = pendingArtifactSession
    if (showLocalConsentDialog && localArt != null && localArtSess != null) {
        val sizeMb = "%.2f".format(localArt.sizeBytes.toDouble() / (1024.0 * 1024.0))
        AlertDialog(
            onDismissRequest = { if (!busy) showLocalConsentDialog = false },
            title = { Text(localArtSess.title, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ui.consentPromptTitle, fontSize = 14.sp, lineHeight = 20.sp)
                    Text("$sizeMb MB • ${localArt.durationSec}s", color = TextMuted, fontSize = 12.sp)
                    uploadPercent?.let { pct ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${ui.liveUploadingLabel} $pct%", color = Teal, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            LinearProgressIndicator(
                                progress = { (pct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    uploadError?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessColor),
                    onClick = { uploadAndPublishArtifact(localArtSess, localArt) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("local_consent_approve_btn")
                ) {
                    Text(if (uploadError != null) ui.consentRetryBtn else ui.consentApproveBtn, color = Color.White)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = !busy,
                        onClick = { discardLocalArtifact(localArtSess, localArt) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("local_consent_decline_btn")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = ErrorColor)
                        Spacer(Modifier.size(4.dp))
                        Text(ui.consentDeclineBtn, color = ErrorColor, fontSize = 12.sp)
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = { showLocalConsentDialog = false },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(ui.consentDismissBtn, fontSize = 12.sp)
                    }
                }
            }
        )
    }

    // Owner-only post-end recording consent prompt (server-side pending state)
    activeConsentSession?.let { pending ->
        ImiReplayConsentDialog(
            session = pending,
            liveRepo = liveRepo,
            ui = ui,
            onDismiss = { activeConsentSession = null }
        )
    }
}

@Composable
internal fun WebRtcVideoRendererBox(
    eglContext: org.webrtc.EglBase.Context,
    videoTrack: VideoTrack?,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    DisposableEffect(rendererRef, videoTrack) {
        val r = rendererRef
        if (r != null && videoTrack != null) {
            runCatching { videoTrack.addSink(r) }
        }
        onDispose {
            if (r != null && videoTrack != null) {
                runCatching { videoTrack.removeSink(r) }
            }
        }
    }

    DisposableEffect(rendererRef) {
        onDispose {
            runCatching { rendererRef?.release() }
        }
    }

    AndroidView(
        factory = { ctx ->
            val renderer = runCatching {
                LayoutInflater.from(ctx).inflate(
                    R.layout.view_webrtc_surface_renderer,
                    null,
                    false
                ) as SurfaceViewRenderer
            }.getOrElse { SurfaceViewRenderer(ctx) }
            renderer.apply {
                init(eglContext, null)
                setMirror(mirror)
                setEnableHardwareScaler(true)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                rendererRef = this
            }
        },
        modifier = modifier
    )
}

@Composable
internal fun AcademyNoticeCard(message: String, tint: Color = Teal) {
    Surface(
        color = SurfaceRaised,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(message, color = TextPrimary, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
internal fun PendingConsentBannerCard(
    session: ImiLiveSessionRecord,
    ui: AcademyV2Strings,
    onReview: () -> Unit
) {
    Surface(
        color = Purple.copy(alpha = 0.12f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Purple.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onReview)
            .testTag("pending_consent_banner_${session.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (session.workflowState == "save_failed") ui.consentSaveFailedMsg else ui.consentPromptTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            Text(session.title, color = Purple, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ImiReplayConsentDialog(
    session: ImiLiveSessionRecord,
    liveRepo: ImiAcademyLiveRepository,
    ui: AcademyV2Strings,
    onDismiss: () -> Unit
) {
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var errText by remember { mutableStateOf<String?>(null) }
    val isSaveFailed = session.workflowState == "save_failed"

    AlertDialog(
        onDismissRequest = {
            if (!working) {
                scope.launch { liveRepo.decideReplayConsent(session.id, "consent_dismiss") }
                onDismiss()
            }
        },
        title = { Text(session.title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (isSaveFailed) ui.consentSaveFailedMsg else ui.consentPromptTitle,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                errText?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(
                enabled = !working,
                colors = ButtonDefaults.buttonColors(containerColor = SuccessColor),
                onClick = {
                    working = true
                    errText = null
                    scope.launch {
                        try {
                            val action = if (isSaveFailed) "consent_retry" else "consent_approve"
                            liveRepo.decideReplayConsent(session.id, action)
                                .onSuccess {
                                    onDismiss()
                                }
                                .onFailure { err ->
                                    errText = ServerErrorMapper.toLocalizedMessage(err, language, ui.consentSaveFailedMsg)
                                }
                        } finally {
                            working = false
                        }
                    }
                },
                modifier = Modifier.testTag("consent_approve_btn")
            ) {
                Text(if (isSaveFailed) ui.consentRetryBtn else ui.consentApproveBtn, color = Color.White)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !working,
                    onClick = {
                        working = true
                        scope.launch {
                            try {
                                val action = if (isSaveFailed) "consent_cancel" else "consent_decline"
                                liveRepo.decideReplayConsent(session.id, action)
                                onDismiss()
                            } finally {
                                working = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("consent_decline_btn")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = ErrorColor)
                    Spacer(Modifier.size(4.dp))
                    Text(if (isSaveFailed) ui.cancelLabel else ui.consentDeclineBtn, color = ErrorColor, fontSize = 12.sp)
                }
                if (!isSaveFailed) {
                    TextButton(
                        enabled = !working,
                        onClick = {
                            scope.launch { liveRepo.decideReplayConsent(session.id, "consent_dismiss") }
                            onDismiss()
                        },
                        modifier = Modifier.testTag("consent_dismiss_btn")
                    ) {
                        Text(ui.consentDismissBtn, fontSize = 12.sp)
                    }
                }
            }
        }
    )
}

@Composable
internal fun LiveSessionFeedCard(
    session: ImiLiveSessionRecord,
    isOwner: Boolean,
    ui: AcademyV2Strings,
    onTeacherClick: () -> Unit,
    onWatchClick: () -> Unit,
    onEndClick: (() -> Unit)? = null
) {
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_session_card_${session.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ImiAvatarCircle(
                    name = session.teacherName,
                    photoUrl = session.teacherPhotoUrl,
                    onClick = onTeacherClick
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.teacherName.ifBlank { session.teacherUid },
                        color = Blue,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(onClick = onTeacherClick)
                            .testTag("live_teacher_name_${session.id}")
                    )
                    Text(
                        text = listOf(session.subjectId, session.levelId, session.trackId)
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        color = Teal,
                        fontSize = 11.sp
                    )
                }
                Surface(color = ErrorColor, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = ui.liveBadge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Text(session.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.testTag("live_views_count_${session.id}")
                ) {
                    Icon(Icons.Filled.Visibility, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                    Text("${session.viewerCount ?: 0} ${ui.liveViewersSuffix}", color = TextMuted, fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isOwner && onEndClick != null) {
                        OutlinedButton(
                            onClick = onEndClick,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("live_end_btn_${session.id}")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, tint = ErrorColor, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(ui.liveEndBtn, color = ErrorColor, fontSize = 12.sp)
                        }
                    }
                    Button(
                        onClick = onWatchClick,
                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("live_watch_btn_${session.id}")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(ui.liveWatchBtn, color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ImiAvatarCircle(
    name: String,
    photoUrl: String?,
    onClick: (() -> Unit)? = null
) {
    val initials = name.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("").ifBlank { "P" }
    val baseModifier = Modifier
        .let { if (onClick != null) it.minimumInteractiveComponentSize() else it }
        .size(44.dp)
        .clip(CircleShape)
        .background(Blue.copy(alpha = 0.16f))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Box(modifier = baseModifier, contentAlignment = Alignment.Center) {
        if (!photoUrl.isNullOrBlank() && InputSanitizer.isAllowedExternalHttpsUrl(photoUrl)) {
            AsyncImage(
                model = photoUrl,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(initials, color = Blue, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
internal fun ImiMediaWatchDialog(
    title: String,
    subtitle: String,
    mediaUrl: String,
    ui: AcademyV2Strings,
    onDismiss: () -> Unit,
    liveSession: ImiLiveSessionRecord? = null,
    firestore: FirebaseFirestore? = null,
    currentUid: String? = null,
    liveRepo: ImiAcademyLiveRepository? = null
) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val isWebRtcLive = liveSession != null &&
        (liveSession.broadcastMode == "webrtc_p2p" || liveSession.streamUrl.isBlank())
    val isPlayable = remember(mediaUrl) { AcademyUrlHelper.isPlayableInAppMediaUrl(mediaUrl) }
    val isSafeHttps = remember(mediaUrl) { InputSanitizer.isAllowedExternalHttpsUrl(mediaUrl) }
    var playbackError by remember(mediaUrl, liveSession?.id) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) Text(subtitle, color = Teal, fontSize = 11.sp)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = ui.closeLabel)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isWebRtcLive) {
                    if (firestore == null || currentUid.isNullOrBlank()) {
                        AcademyNoticeCard(message = ui.authRequiredNotice, tint = Purple)
                    } else {
                        var remoteTrack by remember(liveSession.id) { mutableStateOf<VideoTrack?>(null) }
                        var iceState by remember(liveSession.id) { mutableStateOf<PeerConnection.IceConnectionState?>(null) }
                        var watchErr by remember(liveSession.id) { mutableStateOf<String?>(null) }
                        val watchManager = remember(liveSession.id, currentUid) {
                            AcademyLiveWebRtcManager(context, firestore)
                        }
                        var isLiveEnded by remember(liveSession.id) { mutableStateOf(false) }
                        DisposableEffect(liveSession.id, firestore) {
                            val reg = firestore.collection("teacherLiveSessions").document(liveSession.id)
                                .addSnapshotListener { snap, _ ->
                                    if (snap != null) {
                                        val status = snap.getString("status")
                                        if (status == "ended" || !snap.exists()) {
                                            isLiveEnded = true
                                        }
                                    }
                                }
                            onDispose { reg.remove() }
                        }
                        LaunchedEffect(watchManager, liveSession.id, currentUid, liveRepo) {
                            val iceConfig = liveRepo?.fetchIceConfig()
                            watchManager.startWatching(
                                sessionId = liveSession.id,
                                viewerUid = currentUid,
                                onStateChanged = { st -> mainHandler.post { iceState = st } },
                                onRemoteVideoReady = { track -> mainHandler.post { remoteTrack = track } },
                                iceServers = iceConfig?.servers,
                                onError = { err -> mainHandler.post { watchErr = err } }
                            )
                        }
                        DisposableEffect(watchManager) {
                            onDispose { watchManager.release() }
                        }

                        if (isLiveEnded) {
                            AcademyNoticeCard(
                                message = if (language.code == "ar") "انتهى هذا البث المباشر." else "Ce direct est terminé.",
                                tint = Blue
                            )
                        }

                        val eglCtx = watchManager.eglContext
                        val activeRemote = remoteTrack
                        if (eglCtx != null && activeRemote != null) {
                            WebRtcVideoRendererBox(
                                eglContext = eglCtx,
                                videoTrack = activeRemote,
                                mirror = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        } else {
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (watchErr == null) {
                                        CircularProgressIndicator(modifier = Modifier.size(26.dp), color = Teal, strokeWidth = 2.5.dp)
                                    } else {
                                        Icon(Icons.Filled.LiveTv, contentDescription = null, tint = ErrorColor, modifier = Modifier.size(28.dp))
                                    }
                                    Text(
                                        text = watchErr ?: ui.liveViewerConnecting,
                                        color = if (watchErr != null) ErrorColor else TextMuted,
                                        fontSize = 12.sp
                                    )
                                    iceState?.let { st ->
                                        Text(st.name, color = Teal, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                } else if (isPlayable && playbackError == null) {
                    val isSparkChunkedReplay = mediaUrl.trim().startsWith("imi://firestore/replays/")
                    var resolvedPlayableUrl by remember(mediaUrl) {
                        mutableStateOf(if (isSparkChunkedReplay) null else mediaUrl)
                    }
                    if (isSparkChunkedReplay) {
                        LaunchedEffect(mediaUrl, liveRepo) {
                            val repo = liveRepo
                            if (repo == null) {
                                playbackError = ui.openLinkError
                            } else {
                                repo.resolveReplayPlayableUri(context, mediaUrl)
                                    .onSuccess { uri -> resolvedPlayableUrl = uri }
                                    .onFailure { err ->
                                        playbackError = ServerErrorMapper.toLocalizedMessage(err, language, ui.openLinkError)
                                    }
                            }
                        }
                    }

                    val targetPlayable = resolvedPlayableUrl
                    if (targetPlayable == null) {
                        Surface(
                            color = SurfaceRaised,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), color = Teal, strokeWidth = 2.5.dp)
                                Text(ui.liveConnectingLabel, color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    } else {
                        val exoPlayer = remember(targetPlayable) {
                            ExoPlayer.Builder(context).build().apply {
                                setMediaItem(MediaItem.fromUri(Uri.parse(targetPlayable)))
                                prepare()
                                playWhenReady = true
                                addListener(object : Player.Listener {
                                    override fun onPlayerError(error: PlaybackException) {
                                        playbackError = ui.openLinkError
                                    }
                                })
                            }
                        }
                        DisposableEffect(exoPlayer) {
                            onDispose { exoPlayer.release() }
                        }
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = exoPlayer
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        520
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                } else {
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.LiveTv, contentDescription = null, tint = TextMuted, modifier = Modifier.size(32.dp))
                            Text(
                                text = playbackError ?: ui.openLinkError,
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                if (isSafeHttps) {
                    OutlinedButton(
                        onClick = {
                            if (!SafeIntentHelper.openExternalHttpsUrl(context, mediaUrl)) {
                                playbackError = ui.openLinkError
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(ui.openPdfBtn)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(ui.closeLabel) }
        }
    )
}
