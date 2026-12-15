package com.walid.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.AcademyLevelCollectionSummary
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.repository.AcademyHierarchy
import com.walid.chat.data.repository.AcademyMathCatalog
import com.walid.chat.data.repository.AcademyRepositories
import com.walid.chat.data.repository.SocialAcademyRepository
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
    initialRoute: AcademyRoute = AcademyRoute.Levels,
    initialHomeSection: AcademyHomeSection = AcademyHomeSection.LEVELS,
    externalRouteVersion: Int = 0,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val routeStack = remember(initialRoute, externalRouteVersion) {
        mutableStateListOf<AcademyRoute>(initialRoute)
    }
    var mathCatalog by remember { mutableStateOf<List<AcademyLevelCollectionSummary>>(emptyList()) }
    LaunchedEffect(context) {
        mathCatalog = AcademyMathCatalog.loadCatalog(context)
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
            is AcademyRoute.MathLessonDetail,
            is AcademyRoute.MathCollectionUnits -> {
                if (routeStack.size > 1) routeStack.removeAt(routeStack.lastIndex)
                else navigateRoot()
            }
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
    var userDisplayName by remember { mutableStateOf("") }
    var profileLoadError by remember { mutableStateOf<Throwable?>(null) }

    LaunchedEffect(repositories.liveSessionsRepository, currentUid) {
        repositories.liveSessionsRepository.loadCurrentUserProfile()
            .onSuccess { profile ->
                userRole = profile.role
                userDisplayName = profile.displayName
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
    val subjectNamesById = remember(allPublishedSubjects, language) {
        allPublishedSubjects.associate { it.id to it.localizedTitle(language) }
    }

    val liveSessions = liveState.getOrDefault(emptyList())
    val teachers = teachersState.getOrDefault(emptyList())
    val ownTeacherPage = remember(teachers, currentUid) {
        currentUid?.let { uid -> teachers.firstOrNull { it.uid == uid } }
    }
    val ownApplication = ownAppState.getOrNull()
    val ownVideos = ownTeacherVideosState.getOrDefault(emptyList())
    val pendingApplications = pendingAppsState.getOrDefault(emptyList())

    var selectedHomeSection by rememberSaveable(initialHomeSection) {
        mutableStateOf(initialHomeSection)
    }
    var showApplyDialog by remember { mutableStateOf(false) }
    var showAdminReviewDialog by remember { mutableStateOf(false) }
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
        ServerErrorMapper.toLocalizedMessage(it, language, strings.academyServerErrorFallback)
    }

    when (val route = currentRoute) {
        AcademyRoute.Levels -> {
            AcademyLevelsView(
                rootLevels = rootLevels,
                liveSessions = liveSessions,
                teachers = teachers,
                userRole = userRole,
                ownTeacherPage = ownTeacherPage,
                ownApplication = ownApplication,
                pendingApplicationsCount = pendingApplications.size,
                isLoadingNodes = isLoadingNodes,
                isOnline = isOnline,
                errorMessage = errorMessage,
                actionFeedback = actionFeedback,
                selectedSection = selectedHomeSection,
                onSelectSection = { selectedHomeSection = it },
                onOpenLevel = { level ->
                    navigateTo(AcademyRoute.LevelChildren(listOf(level)))
                },
                onOpenOwnTeacherPage = {
                    if (!isTeacher) {
                        showApplyDialog = true
                    } else if (!currentUid.isNullOrBlank()) {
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
                    if (isTeacher) {
                        navigateTo(AcademyRoute.CreateTeacherPage(redirectToLiveAfter = false))
                    } else {
                        showApplyDialog = true
                    }
                },
                onApplyTeacher = { showApplyDialog = true },
                onAdminReview = { showAdminReviewDialog = true },
                onAdminPublishCurriculum = { showAdminPublishDialog = true },
                canApplyTeacher = !currentUid.isNullOrBlank(),
                mathCollections = mathCatalog,
                onOpenMathCollection = { collectionId ->
                    navigateTo(AcademyRoute.MathCollectionUnits(collectionId))
                },
                onOpenMathLesson = { collectionId, lessonId ->
                    navigateTo(AcademyRoute.MathLessonDetail(collectionId, lessonId))
                }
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
            val subjectName = route.nodePath.lastOrNull()?.nameAr.orEmpty()
            val matchingCollection = mathCatalog.firstOrNull { col ->
                val shortCode = col.collectionId.removePrefix("level-")
                val levelMatches = route.nodePath.any {
                    it.nameAr == col.levelName ||
                        it.id.contains(col.collectionId, ignoreCase = true) ||
                        it.id.contains(shortCode, ignoreCase = true)
                }
                val subjectMatches = col.subjects.any { it == subjectName } ||
                    (route.nodePath.lastOrNull()?.id?.contains("math", ignoreCase = true) == true && col.subjects.contains("الرياضيات"))
                levelMatches && subjectMatches
            }
            AcademySubjectLessonsView(
                nodePath = route.nodePath,
                allPublishedNodes = publishedNodes,
                isOnline = isOnline,
                errorMessage = errorMessage,
                onCrumbClick = { idx -> navigateByBreadcrumb(route.nodePath, idx) },
                onBack = { navigateBack() },
                matchingMathCollection = matchingCollection,
                onOpenMathCollection = { collectionId ->
                    val matchedSubj = matchingCollection?.subjects?.firstOrNull { it == subjectName }
                    navigateTo(AcademyRoute.MathCollectionUnits(collectionId, initialSubject = matchedSubj))
                },
                onOpenLessonTitle = { lessonNode ->
                    val matchedLesson = matchingCollection?.orderedLessons?.firstOrNull {
                        it.title == lessonNode.nameAr || it.id == lessonNode.id
                    }
                    val matchedUnit = matchingCollection?.units?.firstOrNull {
                        it.unitName == lessonNode.nameAr
                    }
                    when {
                        matchingCollection != null && matchedLesson != null -> {
                            navigateTo(AcademyRoute.MathLessonDetail(matchingCollection.collectionId, matchedLesson.id))
                        }
                        matchingCollection != null && matchedUnit != null -> {
                            val matchedSubj = matchingCollection.subjects.firstOrNull { it == subjectName }
                            navigateTo(AcademyRoute.MathCollectionUnits(matchingCollection.collectionId, initialSubject = matchedSubj))
                        }
                        else -> {
                            navigateTo(AcademyRoute.LessonPreparing(route.nodePath, lessonNode.localizedTitle(language)))
                        }
                    }
                }
            )
        }

        is AcademyRoute.MathCollectionUnits -> {
            val collection = AcademyMathCatalog.findCollection(mathCatalog, route.collectionId)
            AcademyMathUnitsView(
                collection = collection,
                initialSubjectFilter = route.initialSubject,
                onCrumbHome = {
                    selectedHomeSection = AcademyHomeSection.LESSONS
                    navigateRoot()
                },
                onBack = { navigateBack() },
                onOpenLesson = { lessonId ->
                    navigateTo(AcademyRoute.MathLessonDetail(route.collectionId, lessonId))
                }
            )
        }

        is AcademyRoute.MathLessonDetail -> {
            val collection = AcademyMathCatalog.findCollection(mathCatalog, route.collectionId)
            val lesson = AcademyMathCatalog.findLesson(mathCatalog, route.collectionId, route.lessonId)
            AcademyMathLessonDetailView(
                collection = collection,
                lesson = lesson,
                onCrumbHome = {
                    selectedHomeSection = AcademyHomeSection.LESSONS
                    navigateRoot()
                },
                onCrumbCollection = {
                    routeStack.clear()
                    routeStack.add(AcademyRoute.Levels)
                    routeStack.add(AcademyRoute.MathCollectionUnits(route.collectionId))
                },
                onBack = { navigateBack() },
                onOpenLesson = { nextLessonId ->
                    if (routeStack.isNotEmpty() && routeStack.last() is AcademyRoute.MathLessonDetail) {
                        routeStack[routeStack.lastIndex] = AcademyRoute.MathLessonDetail(route.collectionId, nextLessonId)
                    } else {
                        navigateTo(AcademyRoute.MathLessonDetail(route.collectionId, nextLessonId))
                    }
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
                initialDisplayName = ownTeacherPage?.displayName ?: userDisplayName,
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
                    routeStack.add(AcademyRoute.TeacherProfile(profile.uid))
                }
            )
        }

        AcademyRoute.TeacherLiveStudio -> {
            TeacherLiveStudioView(
                currentUid = currentUid.orEmpty(),
                sessions = liveSessions,
                teacherVideos = ownVideos,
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
                videos = profileVideos,
                liveSessions = liveSessions,
                subjectNamesById = subjectNamesById,
                reactionsRepository = repositories.reactionsRepository,
                isOnline = isOnline,
                onCrumbHome = { navigateRoot() },
                onBack = { navigateBack() },
                onWatchLive = { sessionId -> navigateTo(AcademyRoute.LiveWatch(sessionId)) }
            )
        }
    }

    if (showApplyDialog && socialRepo != null) {
        TeacherApplicationDialog(
            repository = socialRepo,
            levels = rootLevels,
            subjects = allPublishedSubjects,
            onSuccess = { msg ->
                actionFeedback = msg
                showApplyDialog = false
            },
            onDismiss = { showApplyDialog = false }
        )
    }

    if (showAdminReviewDialog && socialRepo != null) {
        AdminTeacherReviewDialog(
            repository = socialRepo,
            applications = pendingApplications,
            onFeedback = { msg ->
                actionFeedback = msg
                showAdminReviewDialog = false
            },
            onDismiss = { showAdminReviewDialog = false }
        )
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
