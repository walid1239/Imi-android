package com.walid.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.walid.chat.BuildConfig
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.repository.AcademyHierarchy
import com.walid.chat.data.repository.AcademyRepositories
import com.walid.chat.data.repository.AcademyRules
import com.walid.chat.data.repository.LiveBroadcastGate
import com.walid.chat.data.repository.PreviewAcademySession
import com.walid.chat.data.repository.PreviewUserMode
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.flow.flowOf

@Composable
internal fun AcademyScreen(
    repository: SocialAcademyRepository,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isOnline by remember(context) { NetworkMonitor.observeOnline(context) }
        .collectAsStateWithLifecycle(initialValue = true)
    val liveRepositories = remember(repository) { AcademyRepositories.from(repository) }
    var previewModeEnabled by rememberSaveable { mutableStateOf(false) }

    if (BuildConfig.DEBUG && previewModeEnabled) {
        AcademyDebugPreviewHost(
            onExitPreview = { previewModeEnabled = false },
            onBack = onBack
        )
    } else {
        AcademyScreen(
            repositories = liveRepositories,
            currentUid = repository.currentUid(),
            isOnline = isOnline,
            onOpenPreviewMode = if (BuildConfig.DEBUG) {
                { previewModeEnabled = true }
            } else {
                null
            },
            onBack = onBack
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AcademyDebugPreviewHost(
    onExitPreview: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val previewSession = remember { PreviewAcademySession() }
    val previewRepos = remember(previewSession) { previewSession.repositories() }
    var userMode by remember { mutableStateOf(PreviewUserMode.WITH_TEACHER_PAGE) }
    var activeInitialRoute by remember { mutableStateOf<AcademyRoute>(AcademyRoute.Levels) }
    var routeNavigationVersion by remember { mutableIntStateOf(0) }

    val highNode = CurriculumNode(
        id = "high",
        parentId = null,
        type = "level",
        nameAr = "التعليم الثانوي التأهيلي",
        nameFr = "Enseignement qualifiant",
        order = 3,
        status = "published"
    )
    val trackNode = CurriculumNode(
        id = "high-exp",
        parentId = "high",
        type = "track",
        nameAr = "مسلك العلوم التجريبية",
        nameFr = "Sciences expérimentales",
        order = 1,
        status = "published"
    )
    val subjectNode = CurriculumNode(
        id = "high-exp-math",
        parentId = "high-exp",
        type = "subject",
        nameAr = "الرياضيات",
        nameFr = "Mathématiques",
        order = 1,
        status = "published"
    )

    fun jumpTo(route: AcademyRoute) {
        activeInitialRoute = route
        routeNavigationVersion++
    }

    val previewScreens = remember(userMode, activeInitialRoute, highNode, trackNode, subjectNode) {
        listOf(
            Triple("preview_jump_levels", "1. المستويات", AcademyRoute.Levels to (activeInitialRoute is AcademyRoute.Levels)),
            Triple(
                "preview_jump_children",
                "2. التخصصات",
                AcademyRoute.LevelChildren(listOf(highNode)) to (activeInitialRoute is AcademyRoute.LevelChildren)
            ),
            Triple(
                "preview_jump_lessons",
                "3. الدروس",
                AcademyRoute.SubjectLessons(listOf(highNode, trackNode, subjectNode)) to
                    (activeInitialRoute is AcademyRoute.SubjectLessons || activeInitialRoute is AcademyRoute.LessonPreparing)
            ),
            Triple(
                "preview_jump_live",
                "4. البث المباشر",
                (if (userMode == PreviewUserMode.NEW_USER) {
                    AcademyRoute.CreateTeacherPage(redirectToLiveAfter = true)
                } else {
                    AcademyRoute.TeacherLiveStudio
                }) to (activeInitialRoute is AcademyRoute.TeacherLiveStudio || activeInitialRoute is AcademyRoute.CreateTeacherPage)
            ),
            Triple(
                "preview_jump_watch",
                "4ب. مشاهدة",
                AcademyRoute.LiveWatch("preview-live-now") to (activeInitialRoute is AcademyRoute.LiveWatch)
            ),
            Triple(
                "preview_jump_teacher",
                "5. صفحة الأستاذ",
                AcademyRoute.TeacherProfile("preview-teacher-1") to (activeInitialRoute is AcademyRoute.TeacherProfile)
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("academy_debug_preview_host")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Purple.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "وضع المعاينة التفاعلي (بيانات محلية)",
                    color = Purple,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onExitPreview,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("academy_preview_exit_button")
                ) {
                    Text("إغلاق المعاينة", color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preview_screens_row"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                previewScreens.forEach { (tag, label, targetPair) ->
                    val (targetRoute, isSelected) = targetPair
                    PreviewChipPill(
                        label = label,
                        selected = isSelected,
                        testTag = tag,
                        onClick = { jumpTo(targetRoute) }
                    )
                }
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preview_roles_row"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PreviewUserMode.entries.forEach { mode ->
                    PreviewChipPill(
                        label = mode.labelAr,
                        selected = userMode == mode,
                        testTag = "preview_role_${mode.name.lowercase()}",
                        onClick = {
                            userMode = mode
                            previewSession.setMode(mode)
                        }
                    )
                }
            }
        }
        HorizontalDivider(color = DividerColor)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            androidx.compose.runtime.key(routeNavigationVersion) {
                AcademyScreen(
                    repositories = previewRepos,
                    currentUid = userMode.uid,
                    isOnline = true,
                    initialRoute = activeInitialRoute,
                    externalRouteVersion = routeNavigationVersion,
                    onBack = onBack
                )
            }
        }
    }
}

@Composable
private fun PreviewChipPill(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) Purple.copy(alpha = 0.16f) else ImiSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (selected) Purple else DividerColor),
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) Purple else TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
internal fun AcademyScreen(
    repositories: AcademyRepositories,
    currentUid: String?,
    isOnline: Boolean = true,
    initialRoute: AcademyRoute = AcademyRoute.Levels,
    externalRouteVersion: Int = 0,
    onOpenPreviewMode: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null
) {
    val routeStack = remember(initialRoute, externalRouteVersion) {
        mutableStateListOf<AcademyRoute>(initialRoute)
    }
    val currentRoute = routeStack.lastOrNull() ?: AcademyRoute.Levels

    fun navigateTo(route: AcademyRoute) {
        routeStack.add(route)
    }

    fun navigateRoot() {
        routeStack.clear()
        routeStack.add(AcademyRoute.Levels)
    }

    fun navigateBack() {
        when (val active = currentRoute) {
            is AcademyRoute.LessonPreparing -> {
                routeStack.removeAt(routeStack.lastIndex)
                if (routeStack.isEmpty()) routeStack.add(AcademyRoute.SubjectLessons(active.nodePath))
            }
            is AcademyRoute.SubjectLessons -> {
                if (routeStack.size > 1) {
                    routeStack.removeAt(routeStack.lastIndex)
                } else if (active.nodePath.size > 1) {
                    routeStack[0] = AcademyRoute.LevelChildren(active.nodePath.dropLast(1))
                } else {
                    navigateRoot()
                }
            }
            is AcademyRoute.LevelChildren -> {
                if (routeStack.size > 1) {
                    routeStack.removeAt(routeStack.lastIndex)
                } else if (active.nodePath.size > 1) {
                    routeStack[0] = AcademyRoute.LevelChildren(active.nodePath.dropLast(1))
                } else {
                    navigateRoot()
                }
            }
            AcademyRoute.Levels -> onBack?.invoke()
            else -> {
                if (routeStack.size > 1) routeStack.removeAt(routeStack.lastIndex)
                else navigateRoot()
            }
        }
    }

    fun navigateByBreadcrumb(nodePath: List<CurriculumNode>, crumbIndex: Int) {
        if (crumbIndex <= 0) {
            navigateRoot()
            return
        }
        val targetPath = nodePath.take(crumbIndex)
        val target = targetPath.lastOrNull()
        if (target == null) {
            navigateRoot()
            return
        }
        routeStack.clear()
        routeStack.add(AcademyRoute.Levels)
        if (target.type == "subject") {
            routeStack.add(AcademyRoute.SubjectLessons(targetPath))
        } else {
            routeStack.add(AcademyRoute.LevelChildren(targetPath))
        }
    }

    if (currentRoute !is AcademyRoute.Levels || onBack != null) {
        BackHandler { navigateBack() }
    }

    var userRole by remember { mutableStateOf("student") }
    var profileLoadError by remember { mutableStateOf<Throwable?>(null) }

    LaunchedEffect(repositories.liveSessionsRepository, currentUid) {
        repositories.liveSessionsRepository.loadCurrentUserProfile()
            .onSuccess { profile ->
                userRole = profile.role
                profileLoadError = null
            }
            .onFailure { err ->
                profileLoadError = err
            }
    }

    val nodesState by remember(repositories.levelsRepository) {
        repositories.levelsRepository.observePublishedNodes()
    }.collectAsStateWithLifecycle(initialValue = null)

    val liveState by remember(repositories.liveSessionsRepository) {
        repositories.liveSessionsRepository.observeLiveSessions()
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val teachersState by remember(repositories.liveSessionsRepository) {
        repositories.liveSessionsRepository.observePublishedTeachers()
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val ownAppState by remember(repositories.liveSessionsRepository) {
        repositories.liveSessionsRepository.observeOwnTeacherApplication()
    }.collectAsStateWithLifecycle(initialValue = Result.success(null))

    val isTeacher = userRole == "teacher"
    val isAdmin = userRole == "admin"

    val ownTeacherVideosState by remember(repositories.teacherVideosRepository, currentUid, isTeacher) {
        if (isTeacher && !currentUid.isNullOrBlank()) {
            repositories.teacherVideosRepository.observeTeacherVideos(
                teacherUid = currentUid,
                includePendingForOwner = true
            )
        } else {
            flowOf(Result.success(emptyList()))
        }
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val viewedTeacherUid = (currentRoute as? AcademyRoute.TeacherProfile)?.teacherUid
    val viewedTeacherVideosState by remember(repositories.teacherVideosRepository, viewedTeacherUid, currentUid, isTeacher) {
        if (viewedTeacherUid != null) {
            repositories.teacherVideosRepository.observeTeacherVideos(
                teacherUid = viewedTeacherUid,
                includePendingForOwner = isTeacher && viewedTeacherUid == currentUid
            )
        } else {
            flowOf(Result.success(emptyList()))
        }
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val socialRepo = repositories.socialRepository
    val pendingAppsState by remember(socialRepo, isAdmin) {
        if (isAdmin && socialRepo != null) socialRepo.observePendingTeacherApplications()
        else flowOf(Result.success(emptyList()))
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val adminNodesState by remember(socialRepo, isAdmin) {
        if (isAdmin && socialRepo != null) socialRepo.observeCurriculumNodes(includeHiddenForAdmin = true)
        else flowOf(Result.success(emptyList()))
    }.collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val isLoadingNodes = nodesState == null
    val rawNodes = nodesState?.getOrDefault(emptyList()).orEmpty()
    val publishedNodes = remember(rawNodes) { AcademyHierarchy.publishedOnly(rawNodes) }
    val rootLevels = remember(publishedNodes) { AcademyHierarchy.rootLevels(publishedNodes) }
    val allPublishedSubjects = remember(publishedNodes) { AcademyHierarchy.allPublishedSubjects(publishedNodes) }
    val subjectNamesById = remember(allPublishedSubjects) { allPublishedSubjects.associate { it.id to it.nameAr } }

    val liveSessions = liveState.getOrDefault(emptyList())
    val teachers = teachersState.getOrDefault(emptyList())
    val ownTeacherPage = remember(teachers, currentUid) {
        currentUid?.let { uid -> teachers.firstOrNull { it.uid == uid } }
    }
    val ownApplication = ownAppState.getOrNull()
    val ownVideos = ownTeacherVideosState.getOrDefault(emptyList())
    val pendingOwnerVideos = remember(ownVideos, currentUid, isTeacher) {
        if (isTeacher && !currentUid.isNullOrBlank()) {
            AcademyRules.filterPendingDecisionForOwner(ownVideos, currentUid)
        } else {
            emptyList()
        }
    }

    var selectedHomeSection by rememberSaveable { mutableStateOf(AcademyHomeSection.LEVELS) }
    var showAdminPublishDialog by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    val primaryError = profileLoadError
        ?: nodesState?.exceptionOrNull()
        ?: liveState.exceptionOrNull()
        ?: teachersState.exceptionOrNull()
        ?: ownAppState.exceptionOrNull()
        ?: ownTeacherVideosState.exceptionOrNull()
        ?: viewedTeacherVideosState.exceptionOrNull()
        ?: pendingAppsState.exceptionOrNull()

    val errorMessage = primaryError?.let {
        ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً لتحميل بيانات الأكاديمية.")
    }

    when (val route = currentRoute) {
        AcademyRoute.Levels -> {
            AcademyLevelsView(
                rootLevels = rootLevels,
                liveSessions = liveSessions,
                teachers = teachers,
                userRole = userRole,
                currentUid = currentUid,
                ownTeacherPage = ownTeacherPage,
                pendingOwnerVideos = pendingOwnerVideos,
                isLoadingNodes = isLoadingNodes,
                isOnline = isOnline,
                errorMessage = errorMessage,
                actionFeedback = actionFeedback,
                selectedSection = selectedHomeSection,
                onSelectSection = { selectedHomeSection = it },
                onOpenLevel = { level ->
                    navigateTo(AcademyRoute.LevelChildren(listOf(level)))
                },
                onStartLiveClick = {
                    when (AcademyRules.evaluateBroadcastGate(ownTeacherPage)) {
                        LiveBroadcastGate.NeedsTeacherPage -> {
                            navigateTo(AcademyRoute.CreateTeacherPage(redirectToLiveAfter = true))
                        }
                        LiveBroadcastGate.Allowed -> {
                            navigateTo(AcademyRoute.TeacherLiveStudio)
                        }
                    }
                },
                onOpenOwnTeacherPage = {
                    if (!currentUid.isNullOrBlank()) {
                        if (ownTeacherPage == null || !ownTeacherPage.published) {
                            navigateTo(AcademyRoute.CreateTeacherPage(redirectToLiveAfter = false))
                        } else {
                            navigateTo(AcademyRoute.TeacherProfile(currentUid))
                        }
                    }
                },
                onOpenTeacherProfile = { uid ->
                    navigateTo(AcademyRoute.TeacherProfile(uid))
                },
                onWatchLive = { sessionId ->
                    navigateTo(AcademyRoute.LiveWatch(sessionId))
                },
                onCreateTeacherPage = {
                    navigateTo(AcademyRoute.CreateTeacherPage(redirectToLiveAfter = true))
                },
                onAdminPublishCurriculum = { showAdminPublishDialog = true },
                onOpenPreviewMode = onOpenPreviewMode
            )
        }

        is AcademyRoute.LevelChildren -> {
            AcademyLevelChildrenView(
                nodePath = route.nodePath,
                allPublishedNodes = publishedNodes,
                isOnline = isOnline,
                errorMessage = errorMessage,
                onCrumbClick = { idx -> navigateByBreadcrumb(route.nodePath, idx) },
                onBack = { navigateBack() },
                onOpenChild = { child ->
                    val nextPath = route.nodePath + child
                    if (child.type == "subject") {
                        navigateTo(AcademyRoute.SubjectLessons(nextPath))
                    } else {
                        navigateTo(AcademyRoute.LevelChildren(nextPath))
                    }
                }
            )
        }

        is AcademyRoute.SubjectLessons -> {
            AcademySubjectLessonsView(
                nodePath = route.nodePath,
                allPublishedNodes = publishedNodes,
                isOnline = isOnline,
                errorMessage = errorMessage,
                onCrumbClick = { idx -> navigateByBreadcrumb(route.nodePath, idx) },
                onBack = { navigateBack() },
                onOpenLessonTitle = { lessonNode ->
                    navigateTo(AcademyRoute.LessonPreparing(route.nodePath, lessonNode.nameAr))
                }
            )
        }

        is AcademyRoute.LessonPreparing -> {
            AcademyLessonPreparingView(
                nodePath = route.nodePath,
                lessonTitle = route.lessonTitle,
                onCrumbClick = { idx ->
                    if (idx <= route.nodePath.size) {
                        navigateByBreadcrumb(route.nodePath, idx)
                    }
                },
                onBack = { navigateBack() }
            )
        }

        is AcademyRoute.CreateTeacherPage -> {
            CreateTeacherPageView(
                existingProfile = ownTeacherPage,
                publishedSubjects = allPublishedSubjects,
                publishedLevels = rootLevels,
                liveSessionsRepository = repositories.liveSessionsRepository,
                isOnline = isOnline,
                onCrumbHome = { navigateRoot() },
                onBack = { navigateBack() },
                onSuccess = { profile, msg ->
                    actionFeedback = msg
                    routeStack.removeAt(routeStack.lastIndex)
                    if (route.redirectToLiveAfter) {
                        routeStack.add(AcademyRoute.TeacherLiveStudio)
                    } else {
                        routeStack.add(AcademyRoute.TeacherProfile(profile.uid))
                    }
                }
            )
        }

        AcademyRoute.TeacherLiveStudio -> {
            TeacherLiveStudioView(
                currentUid = currentUid.orEmpty(),
                publishedLevels = rootLevels,
                publishedSubjects = allPublishedSubjects,
                sessions = liveSessions,
                teacherVideos = ownVideos,
                liveSessionsRepository = repositories.liveSessionsRepository,
                teacherVideosRepository = repositories.teacherVideosRepository,
                isOnline = isOnline,
                onCrumbHome = { navigateRoot() },
                onBack = { navigateBack() },
                onWatchLive = { sessionId -> navigateTo(AcademyRoute.LiveWatch(sessionId)) }
            )
        }

        is AcademyRoute.LiveWatch -> {
            val session = liveSessions.firstOrNull { it.id == route.sessionId }
            LiveWatchView(
                session = session,
                reactionsRepository = repositories.reactionsRepository,
                currentUid = currentUid,
                isOnline = isOnline,
                onCrumbHome = { navigateRoot() },
                onBack = { navigateBack() },
                onOpenTeacher = { uid -> navigateTo(AcademyRoute.TeacherProfile(uid)) }
            )
        }

        is AcademyRoute.TeacherProfile -> {
            val profile = teachers.firstOrNull { it.uid == route.teacherUid }
            val profileVideos = viewedTeacherVideosState.getOrDefault(emptyList())
            TeacherProfileView(
                teacherUid = route.teacherUid,
                teacher = profile,
                currentUid = currentUid,
                userRole = userRole,
                videos = profileVideos,
                liveSessions = liveSessions,
                subjectNamesById = subjectNamesById,
                teacherVideosRepository = repositories.teacherVideosRepository,
                reactionsRepository = repositories.reactionsRepository,
                isOnline = isOnline,
                onCrumbHome = { navigateRoot() },
                onBack = { navigateBack() },
                onOpenStudio = { navigateTo(AcademyRoute.TeacherLiveStudio) },
                onWatchLive = { sessionId -> navigateTo(AcademyRoute.LiveWatch(sessionId)) }
            )
        }
    }



    if (showAdminPublishDialog && socialRepo != null) {
        val adminLevels = remember(adminNodesState) {
            adminNodesState.getOrDefault(emptyList()).filter { it.type == "level" && it.parentId == null }
        }
        AdminCurriculumPublishDialog(
            repository = socialRepo,
            levels = adminLevels,
            onPublished = { msg ->
                actionFeedback = msg
                showAdminPublishDialog = false
            },
            onDismiss = { showAdminPublishDialog = false }
        )
    }
}
