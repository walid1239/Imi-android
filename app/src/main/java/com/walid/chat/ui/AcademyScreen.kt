package com.walid.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.AcademyMainTab
import com.walid.chat.data.model.CoursSectionTab
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.ImiAcademyCatalog
import com.walid.chat.data.model.ImiAcademyLesson
import com.walid.chat.data.model.ImiAcademyPath
import com.walid.chat.data.model.ImiLiveSessionRecord
import com.walid.chat.data.model.ImiReplayVideoRecord
import com.walid.chat.data.repository.AcademyHierarchy
import com.walid.chat.data.repository.AcademyRepositories
import com.walid.chat.data.repository.FirebaseImiAcademyLiveRepository
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
import com.walid.chat.data.repository.OfflineImiAcademyLiveRepository
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
internal fun AcademyScreen(
    repository: SocialAcademyRepository,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isOnline by remember(context) { NetworkMonitor.observeOnline(context) }
        .collectAsStateWithLifecycle(initialValue = true)
    val liveRepositories = remember(repository) { AcademyRepositories.from(repository) }

    AcademyScreen(
        repositories = liveRepositories,
        currentUid = repository.currentUid(),
        isOnline = isOnline,
        onBack = onBack
    )
}

@Composable
internal fun AcademyScreen(
    repositories: AcademyRepositories,
    currentUid: String?,
    isOnline: Boolean = true,
    @Suppress("UNUSED_PARAMETER") initialRoute: AcademyRoute = AcademyRoute.Levels,
    initialHomeSection: AcademyHomeSection = AcademyHomeSection.LEVELS,
    @Suppress("UNUSED_PARAMETER") externalRouteVersion: Int = 0,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val ui = remember(language) { academyV2Strings(language) }
    val scope = rememberCoroutineScope()

    val socialRepo = repositories.socialRepository
    val liveRepo = remember(socialRepo) {
        if (socialRepo != null) FirebaseImiAcademyLiveRepository(socialRepo)
        else OfflineImiAcademyLiveRepository
    }

    // Load offline-first bundled IMI-Academy catalog (single source JSON, zero Firestore dump)
    var catalog by remember { mutableStateOf<ImiAcademyCatalog?>(null) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context) {
        runCatching { ImiAcademyCatalogRepository.loadCatalog(context) }
            .onSuccess { loaded ->
                catalog = loaded
                catalogError = null
            }
            .onFailure { err ->
                catalogError = ServerErrorMapper.toLocalizedMessage(err, language, strings.academyServerErrorFallback)
            }
    }

    // Preserved top-level & Cours filter selections across navigation back
    val initialTab = remember(initialHomeSection) {
        when (initialHomeSection) {
            AcademyHomeSection.LIVE -> AcademyMainTab.LIVE
            else -> AcademyMainTab.COURS
        }
    }
    var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var selectedLevelId by rememberSaveable { mutableStateOf("1AC") }
    var selectedTrackId by rememberSaveable { mutableStateOf("") }
    var selectedSubjectId by rememberSaveable { mutableStateOf("") }
    var selectedCoursSection by rememberSaveable { mutableStateOf(CoursSectionTab.LECONS) }
    var exerciseLessonFilterId by rememberSaveable { mutableStateOf<String?>(null) }

    // Secondary sub-screen overlays (preserve all selections underneath!)
    var openLesson by remember { mutableStateOf<Pair<ImiAcademyLesson, ImiAcademyPath>?>(null) }
    var openTeacherUid by remember { mutableStateOf<String?>(null) }
    var watchingSession by remember { mutableStateOf<ImiLiveSessionRecord?>(null) }
    var showApplyDialog by remember { mutableStateOf(false) }

    // Handle system Back for secondary views before popping parent
    BackHandler(enabled = openLesson != null || openTeacherUid != null || onBack != null) {
        when {
            openLesson != null -> openLesson = null
            openTeacherUid != null -> openTeacherUid = null
            else -> onBack?.invoke()
        }
    }

    // Auto-select track & subject whenever catalog or parent filter changes
    LaunchedEffect(catalog, selectedLevelId) {
        val c = catalog ?: return@LaunchedEffect
        val tracks = ImiAcademyCatalogRepository.tracksForLevel(c, selectedLevelId)
        val validTrack = tracks.firstOrNull { it.id == selectedTrackId } ?: tracks.firstOrNull()
        if (validTrack != null && validTrack.id != selectedTrackId) {
            selectedTrackId = validTrack.id
        }
        val subjects = ImiAcademyCatalogRepository.subjectsForTrack(c, validTrack)
        if (subjects.none { it.id == selectedSubjectId }) {
            selectedSubjectId = subjects.firstOrNull()?.id.orEmpty()
        }
    }

    LaunchedEffect(catalog, selectedTrackId) {
        val c = catalog ?: return@LaunchedEffect
        val track = c.tracks.firstOrNull { it.id == selectedTrackId } ?: return@LaunchedEffect
        val subjects = ImiAcademyCatalogRepository.subjectsForTrack(c, track)
        if (subjects.none { it.id == selectedSubjectId }) {
            selectedSubjectId = subjects.firstOrNull()?.id.orEmpty()
        }
    }

    // Live / Replay / TeacherPage streams (server-verified Firestore data, zero fake records)
    val activeLivesState by remember(liveRepo) { liveRepo.observeActiveLives() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val publishedReplaysState by remember(liveRepo) { liveRepo.observePublishedReplays() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val teacherPagesState by remember(liveRepo) { liveRepo.observeTeacherPages() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val pendingConsentState by remember(liveRepo, currentUid) {
        if (!currentUid.isNullOrBlank()) liveRepo.observeOwnPendingConsentSessions(currentUid)
        else flowOf(Result.success(emptyList()))
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    var isTeacherVerified by remember(liveRepo, currentUid) { mutableStateOf(false) }
    LaunchedEffect(liveRepo, currentUid) {
        isTeacherVerified = if (!currentUid.isNullOrBlank()) liveRepo.isCurrentUserVerifiedTeacher() else false
    }

    val activeLives = activeLivesState.getOrDefault(emptyList())
    val publishedReplays = publishedReplaysState.getOrDefault(emptyList())
    val teacherPages = teacherPagesState.getOrDefault(emptyList())
    val pendingConsents = pendingConsentState.getOrDefault(emptyList())
    val ownTeacherPage = remember(teacherPages, currentUid) {
        currentUid?.let { uid -> teacherPages.firstOrNull { it.teacherUid == uid } }
    }

    val liveError = activeLivesState.exceptionOrNull()?.let {
        ServerErrorMapper.toLocalizedMessage(it, language, strings.academyServerErrorFallback)
    }
    val videoError = publishedReplaysState.exceptionOrNull()?.let {
        ServerErrorMapper.toLocalizedMessage(it, language, strings.academyServerErrorFallback)
    }

    // Optional legacy published nodes solely for existing TeacherApplicationDialog when requested
    val legacyNodesState by remember(repositories.levelsRepository, showApplyDialog) {
        if (showApplyDialog) repositories.levelsRepository.observePublishedNodes()
        else flowOf(Result.success(emptyList()))
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("academy_v2_root")
    ) {
        val loadedCatalog = catalog
        when {
            openTeacherUid != null -> {
                val targetUid = openTeacherUid!!
                AcademyTeacherPageView(
                    teacherUid = targetUid,
                    teacherPage = teacherPages.firstOrNull { it.teacherUid == targetUid },
                    liveSessions = activeLives,
                    allPublishedReplays = publishedReplays,
                    pendingConsentSessions = pendingConsents,
                    currentUid = currentUid,
                    liveRepo = liveRepo,
                    onBack = { openTeacherUid = null },
                    onWatchSession = { session ->
                        watchingSession = session
                        scope.launch { runCatching { liveRepo.recordLiveView(session.id) } }
                    },
                    onPlayReplay = { replay ->
                        scope.launch { runCatching { liveRepo.recordReplayView(replay.id) } }
                    },
                    subjectIds = loadedCatalog?.subjects?.map { it.id }?.takeIf { it.isNotEmpty() }
                        ?: listOf("MATH", "FR", "EN", "PC", "SVT")
                )
            }

            openLesson != null && loadedCatalog != null -> {
                val (lesson, path) = openLesson!!
                val pathLessons = remember(loadedCatalog, path) {
                    ImiAcademyCatalogRepository.lessonsForPath(loadedCatalog, path)
                }
                AcademyLessonReaderView(
                    lesson = lesson,
                    pathLessons = pathLessons,
                    onBack = { openLesson = null },
                    onOpenLesson = { next -> openLesson = next to path },
                    onOpenExercisesForLesson = { lessonId ->
                        exerciseLessonFilterId = lessonId
                        selectedCoursSection = CoursSectionTab.EXERCICES
                        selectedTab = AcademyMainTab.COURS
                        openLesson = null
                    }
                )
            }

            else -> {
                // Header with optional back button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("academy_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = ui.backLabel, tint = Blue)
                        }
                    }
                    Text(
                        text = strings.academyTitle,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                // EXACT 3 top navigation tabs ordered from reading-start: Cours | Live | Vidéo
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("academy_v2_top_tabs"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AcademyMainTab.entries.forEach { tab ->
                        val isSelected = tab == selectedTab
                        val label = when (tab) {
                            AcademyMainTab.COURS -> ui.tabCours
                            AcademyMainTab.LIVE -> ui.tabLive
                            AcademyMainTab.VIDEO -> ui.tabVideo
                        }
                        Surface(
                            color = if (isSelected) Blue.copy(alpha = 0.18f) else SurfaceRaised,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) Blue else DividerColor),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { selectedTab = tab }
                                .testTag(tab.testTag)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) Blue else TextPrimary,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                when {
                    catalogError != null -> {
                        Box(Modifier.padding(16.dp)) { AcademyErrorCard(message = catalogError!!) }
                    }
                    loadedCatalog == null -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp), color = Blue)
                        }
                    }
                    else -> {
                        when (selectedTab) {
                            AcademyMainTab.COURS -> {
                                AcademyCoursTabContent(
                                    catalog = loadedCatalog,
                                    selectedLevelId = selectedLevelId,
                                    selectedTrackId = selectedTrackId,
                                    selectedSubjectId = selectedSubjectId,
                                    selectedSection = selectedCoursSection,
                                    exerciseLessonFilterId = exerciseLessonFilterId,
                                    onSelectLevel = { lvlId ->
                                        selectedLevelId = lvlId
                                        exerciseLessonFilterId = null
                                        val tracks = ImiAcademyCatalogRepository.tracksForLevel(loadedCatalog, lvlId)
                                        val nextTrack = tracks.firstOrNull()
                                        selectedTrackId = nextTrack?.id.orEmpty()
                                        val subjects = ImiAcademyCatalogRepository.subjectsForTrack(loadedCatalog, nextTrack)
                                        selectedSubjectId = subjects.firstOrNull()?.id.orEmpty()
                                    },
                                    onSelectTrack = { trId ->
                                        selectedTrackId = trId
                                        exerciseLessonFilterId = null
                                        val track = loadedCatalog.tracks.firstOrNull { it.id == trId }
                                        val subjects = ImiAcademyCatalogRepository.subjectsForTrack(loadedCatalog, track)
                                        if (subjects.none { it.id == selectedSubjectId }) {
                                            selectedSubjectId = subjects.firstOrNull()?.id.orEmpty()
                                        }
                                    },
                                    onSelectSubject = { subjId ->
                                        selectedSubjectId = subjId
                                        exerciseLessonFilterId = null
                                    },
                                    onSelectSection = { section ->
                                        selectedCoursSection = section
                                        if (section != CoursSectionTab.EXERCICES) exerciseLessonFilterId = null
                                    },
                                    onClearExerciseFilter = { exerciseLessonFilterId = null },
                                    onOpenLesson = { lesson, path -> openLesson = lesson to path }
                                )
                            }

                            AcademyMainTab.LIVE -> {
                                AcademyLiveTabContent(
                                    catalog = loadedCatalog,
                                    liveSessions = activeLives,
                                    pendingConsentSessions = pendingConsents,
                                    ownTeacherPage = ownTeacherPage,
                                    isTeacherVerified = isTeacherVerified,
                                    currentUid = currentUid,
                                    isOnline = isOnline,
                                    liveRepo = liveRepo,
                                    errorMessage = liveError,
                                    onOpenTeacherPage = { uid -> openTeacherUid = uid },
                                    onWatchSession = { session ->
                                        watchingSession = session
                                        scope.launch { runCatching { liveRepo.recordLiveView(session.id) } }
                                    },
                                    onOpenTeacherApplication = if (!liveRepo.isSparkDirectMode() && socialRepo != null && !currentUid.isNullOrBlank()) {
                                        { showApplyDialog = true }
                                    } else null
                                )
                            }

                            AcademyMainTab.VIDEO -> {
                                AcademyVideoTabContent(
                                    catalog = loadedCatalog,
                                    replays = publishedReplays,
                                    errorMessage = videoError,
                                    onOpenTeacherPage = { uid -> openTeacherUid = uid },
                                    onPlayReplay = { replay ->
                                        scope.launch { runCatching { liveRepo.recordReplayView(replay.id) } }
                                    },
                                    liveRepo = liveRepo
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    watchingSession?.let { session ->
        ImiMediaWatchDialog(
            title = session.title,
            subtitle = listOf(
                session.teacherName,
                session.subjectId,
                session.levelId,
                session.trackId,
                "${session.viewerCount ?: 0} ${ui.liveViewersSuffix}"
            ).filter { it.isNotBlank() }.joinToString(" • "),
            mediaUrl = session.streamUrl,
            ui = ui,
            onDismiss = { watchingSession = null },
            liveSession = session,
            firestore = liveRepo.firestoreDbOrNull(),
            currentUid = currentUid,
            liveRepo = liveRepo
        )
    }


    if (showApplyDialog && socialRepo != null) {
        val rawNodes = legacyNodesState.getOrDefault(emptyList())
        val pubNodes = remember(rawNodes) { AcademyHierarchy.publishedOnly(rawNodes) }
        val legacyRootLevels = remember(pubNodes) { AcademyHierarchy.rootLevels(pubNodes) }
        val legacySubjects = remember(pubNodes) { AcademyHierarchy.allPublishedSubjects(pubNodes) }
        val dialogLevels = remember(legacyRootLevels, catalog) {
            if (legacyRootLevels.isNotEmpty()) {
                legacyRootLevels
            } else {
                catalog?.levels.orEmpty().map { lvl ->
                    CurriculumNode(
                        id = lvl.id,
                        parentId = null,
                        type = "level",
                        nameAr = lvl.label.ar.ifBlank { lvl.id },
                        nameFr = lvl.label.fr.ifBlank { lvl.id },
                        order = lvl.order
                    )
                }
            }
        }
        val dialogSubjects = remember(legacySubjects, catalog) {
            if (legacySubjects.isNotEmpty()) {
                legacySubjects
            } else {
                catalog?.subjects.orEmpty().map { subj ->
                    CurriculumNode(
                        id = subj.id,
                        parentId = null,
                        type = "subject",
                        nameAr = subj.label.ar.ifBlank { subj.id },
                        nameFr = subj.label.fr.ifBlank { subj.id },
                        order = subj.order
                    )
                }
            }
        }
        TeacherApplicationDialog(
            repository = socialRepo,
            levels = dialogLevels,
            subjects = dialogSubjects,
            onSubmitDirect = if (liveRepo.isSparkDirectMode()) {
                { fullName, levelId, subjectId ->
                    liveRepo.upsertTeacherPage(
                        teacherName = fullName,
                        subjectId = subjectId,
                        photoUrl = ownTeacherPage?.photoUrl
                    ).map {
                        selectedLevelId = levelId
                        selectedSubjectId = subjectId
                    }
                }
            } else null,
            onSuccess = {
                showApplyDialog = false
                if (liveRepo.isSparkDirectMode()) {
                    selectedTab = AcademyMainTab.LIVE
                }
            },
            onDismiss = { showApplyDialog = false }
        )
    }
}
