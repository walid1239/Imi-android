package com.walid.chat.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.MediaKind
import com.walid.chat.core.MediaUploadManager
import com.walid.chat.core.MediaUploadUiState
import com.walid.chat.core.MediaValidationError
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ReelComment
import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import com.walid.chat.core.ReelsCreatorPreferences
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.core.VideoPreferences
import com.walid.chat.core.VideoQualityPreset
import com.walid.chat.core.media.ReelsDownloader
import com.walid.chat.core.media.ReelsVideoCache
import com.walid.chat.core.media.ReelsVideoProcessor
import com.walid.chat.core.playback.ReelsFeedCursor
import com.walid.chat.core.playback.ReelsFeedEngine
import com.walid.chat.core.playback.ReelsNetworkEngine
import com.walid.chat.core.playback.ReelsPlaybackEngine
import com.walid.chat.core.playback.ReelsPreloadEngine
import com.walid.chat.core.recommendations.ReelsBehavioralEngine
import com.walid.chat.core.upload.ReelUploadCoordinator
import com.walid.chat.core.upload.ReelUploadState
import com.walid.chat.core.upload.ReelUploadStateMachine
import com.walid.chat.core.upload.ReelUploadWorker
import com.walid.chat.data.local.ChatDao
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.ReelBookmarkEntity
import com.walid.chat.data.local.ReelUploadJobEntity
import com.walid.chat.data.model.ReelItem
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.Teal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(UnstableApi::class)
@Composable
internal fun ReelsScreen(repository: SocialAcademyRepository) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val currentUid = repository.currentUid().orEmpty()

    val chatDao = remember(context) { ImiChatDatabase.getInstance(context).chatDao() }
    val uploadJobDao = remember(context) { ImiChatDatabase.getInstance(context).reelUploadJobDao() }
    val uploadCoordinator = remember(context) { ReelUploadCoordinator(context, uploadJobDao) }
    val activeUploadJobs by remember(uploadJobDao, currentUid) {
        uploadJobDao.observeActiveJobsForUser(currentUid)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val savedBookmarks by remember(chatDao) { chatDao.observeBookmarks() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val bookmarkedIds = remember(savedBookmarks) { savedBookmarks.map { it.reelId }.toSet() }
    val initialVideoSettings = remember(context) { VideoPreferences.read(context) }
    val videoSettings by VideoPreferences.state.collectAsStateWithLifecycle()
    val blockedUsersResult by remember(repository, currentUid) { repository.observeBlockedUsers() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val blockedCreatorUids = remember(blockedUsersResult) {
        blockedUsersResult.getOrNull().orEmpty().map { it.uid }.toSet()
    }
    var notInterestedIds by remember(currentUid) {
        mutableStateOf(ReelsEngagementPreferences.getNotInterestedReelIds(context, currentUid))
    }

    var loading by remember { mutableStateOf(true) }
    var captionDraft by remember { mutableStateOf("") }
    var showUploadDialog by remember { mutableStateOf(false) }
    var mediaUploadState by remember { mutableStateOf<MediaUploadUiState>(MediaUploadUiState.Idle) }
    var coverThumbnailFile by remember { mutableStateOf<File?>(null) }
    var trimStartMs by remember { mutableStateOf(0L) }
    var trimEndMs by remember { mutableStateOf(0L) }
    var uploadQuality by remember(initialVideoSettings) { mutableStateOf(initialVideoSettings.qualityPreset) }
    var processingVideo by remember { mutableStateOf(false) }
    var uploadJob by remember { mutableStateOf<Job?>(null) }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                MediaUploadManager.tryPersistReadPermission(context, uri)
                mediaUploadState = MediaUploadUiState.Validating
                coverThumbnailFile = null
                val inspected = MediaUploadManager.inspectUri(context, uri, MediaKind.VIDEO)
                inspected.onSuccess { meta ->
                    val freeBytes = runCatching {
                        android.os.StatFs(context.cacheDir.absolutePath).availableBytes
                    }.getOrNull()
                    val err = MediaUploadManager.validateMetadata(
                        metadata = meta,
                        expectedKind = MediaKind.VIDEO,
                        isOnline = NetworkMonitor.isOnline(context),
                        requireOnline = false,
                        freeStorageBytes = freeBytes
                    )
                    if (err != null) {
                        mediaUploadState = MediaUploadUiState.Error(
                            metadata = meta,
                            error = err,
                            message = MediaUploadManager.localizedValidationMessage(err, MediaKind.VIDEO, language, strings)
                        )
                    } else {
                        trimStartMs = 0L
                        trimEndMs = meta.durationMillis ?: 0L
                        mediaUploadState = MediaUploadUiState.PreviewReady(meta)
                        coverThumbnailFile = ReelsVideoProcessor.extractCoverThumbnail(context, uri).getOrNull()
                    }
                }.onFailure {
                    mediaUploadState = MediaUploadUiState.Error(
                        metadata = null,
                        error = MediaValidationError.UNREADABLE_URI,
                        message = strings.mediaErrorUnreadable
                    )
                }
            }
        }
    }

    var hasCreatorPage by remember(currentUid) {
        mutableStateOf(ReelsCreatorPreferences.hasCreatorPage(context, currentUid))
    }
    var creatorHandle by remember(currentUid) {
        mutableStateOf(ReelsCreatorPreferences.getCreatorHandle(context, currentUid))
    }
    var creatorBio by remember(currentUid) {
        mutableStateOf(ReelsCreatorPreferences.getCreatorBio(context, currentUid))
    }
    var showCreatePageDialog by remember { mutableStateOf(false) }
    var showMyPageDialog by remember { mutableStateOf(false) }
    var isEditingCreatorPage by remember { mutableStateOf(false) }
    var openUploadAfterPageCreation by remember { mutableStateOf(false) }
    var creatorHandleInput by remember(currentUid) {
        mutableStateOf(
            creatorHandle.ifBlank { "@" + currentUid.take(6).ifBlank { "creator" } }
        )
    }
    var creatorBioInput by remember(currentUid) { mutableStateOf(creatorBio) }
    var creatorPageError by remember { mutableStateOf<String?>(null) }

    var viewsMap by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var commentsCountMap by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var serverLikeStates by remember { mutableStateOf<Map<String, Pair<Boolean, Int>>>(emptyMap()) }
    var followingCreators by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var creatorHandlesByUid by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var newCommentText by remember { mutableStateOf("") }
    var sendingComment by remember { mutableStateOf(false) }
    var commentError by remember { mutableStateOf<String?>(null) }
    var showDoubleTapHeart by remember { mutableStateOf(false) }
    var reportingReel by remember { mutableStateOf<ReelItem?>(null) }
    var submittingReport by remember { mutableStateOf(false) }
    var reportError by remember { mutableStateOf<String?>(null) }
    var pendingDeleteReelId by remember { mutableStateOf<String?>(null) }
    var deletingReel by remember { mutableStateOf(false) }

    val openCreatorPageEditor: (Boolean, Boolean) -> Unit = { editing, openUploadAfter ->
        isEditingCreatorPage = editing
        openUploadAfterPageCreation = openUploadAfter
        creatorHandleInput = creatorHandle.ifBlank { "@" + currentUid.take(6).ifBlank { "creator" } }
        creatorBioInput = creatorBio
        creatorPageError = null
        showCreatePageDialog = true
    }

    val handlePublishClick: () -> Unit = {
        if (!hasCreatorPage) {
            openCreatorPageEditor(false, true)
        } else {
            showUploadDialog = true
        }
    }

    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackError by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reels by remember { mutableStateOf<List<ReelItem>>(emptyList()) }
    var isMuted by remember(initialVideoSettings) { mutableStateOf(initialVideoSettings.autoplayMute) }
    var activeCommentsReel by remember { mutableStateOf<ReelItem?>(null) }

    BackHandler(
        enabled = showUploadDialog || showCreatePageDialog || showMyPageDialog ||
            activeCommentsReel != null || reportingReel != null || pendingDeleteReelId != null
    ) {
        when {
            showUploadDialog -> {
                showUploadDialog = false
                openUploadAfterPageCreation = false
            }
            showCreatePageDialog -> {
                showCreatePageDialog = false
                openUploadAfterPageCreation = false
            }
            showMyPageDialog -> showMyPageDialog = false
            activeCommentsReel != null -> activeCommentsReel = null
            reportingReel != null -> reportingReel = null
            pendingDeleteReelId != null -> pendingDeleteReelId = null
        }
    }

    var isAdmin by remember { mutableStateOf(false) }
    var moderatingId by remember { mutableStateOf<String?>(null) }
    var requestedScrollReelId by remember { mutableStateOf<String?>(null) }
    var feedCursor by remember { mutableStateOf<ReelsFeedCursor?>(null) }
    var hasMoreReels by remember { mutableStateOf(false) }
    var loadingMoreReels by remember { mutableStateOf(false) }

    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(3500)
            feedback = null
        }
    }

    LaunchedEffect(showDoubleTapHeart) {
        if (showDoubleTapHeart) {
            delay(650)
            showDoubleTapHeart = false
        }
    }

    fun reload(adminOverride: Boolean = isAdmin) {
        loading = true
        error = null
        feedCursor = null
        hasMoreReels = false
        scope.launch {
            repository.loadApprovedReelsPage(
                cursor = null,
                pageSize = ReelsFeedEngine.DEFAULT_PAGE_SIZE,
                includePendingForAdmin = adminOverride
            )
                .onSuccess { page ->
                    val ranked = withContext(Dispatchers.IO) {
                        val behaviors = runCatching { chatDao.getAllBehaviors() }.getOrDefault(emptyList())
                        val followedUids = page.items.filter { it.isFollowingCreator }.map { it.ownerUid }.toSet()
                        ReelsBehavioralEngine.rankForYouReels(
                            reels = page.items,
                            behaviors = behaviors,
                            followedCreatorUids = followedUids,
                            blockedCreatorUids = blockedCreatorUids,
                            notInterestedReelIds = notInterestedIds
                        )
                    }
                    reels = ranked
                    feedCursor = page.nextCursor
                    hasMoreReels = page.hasMore
                }
                .onFailure { err ->
                    error = ServerErrorMapper.toLocalizedMessage(err, language, strings.academyServerErrorFallback)
                }
            loading = false
        }
    }

    fun loadMoreReels() {
        val cursor = feedCursor ?: return
        if (loadingMoreReels || !hasMoreReels) return
        loadingMoreReels = true
        scope.launch {
            try {
                repository.loadApprovedReelsPage(
                    cursor = cursor,
                    pageSize = ReelsFeedEngine.DEFAULT_PAGE_SIZE,
                    includePendingForAdmin = false
                ).onSuccess { page ->
                    val filteredIncoming = ReelsBehavioralEngine.filterPrivacyAndIntegrity(
                        reels = page.items,
                        blockedCreatorUids = blockedCreatorUids,
                        notInterestedReelIds = notInterestedIds
                    )
                    reels = ReelsFeedEngine.mergeUniquePages(reels, filteredIncoming)
                    feedCursor = page.nextCursor
                    hasMoreReels = page.hasMore
                }
            } finally {
                loadingMoreReels = false
            }
        }
    }

    LaunchedEffect(blockedCreatorUids, notInterestedIds) {
        if (reels.isNotEmpty()) {
            reels = ReelsBehavioralEngine.filterPrivacyAndIntegrity(
                reels = reels,
                blockedCreatorUids = blockedCreatorUids,
                notInterestedReelIds = notInterestedIds
            )
        }
    }

    LaunchedEffect(reels, currentUid, creatorHandle) {
        if (reels.isNotEmpty()) {
            viewsMap = reels.associate { it.id to it.viewsCount }
            commentsCountMap = reels.associate { it.id to it.commentsCount }
            serverLikeStates = reels.associate { it.id to (it.isLiked to it.likesCount) }
            followingCreators = reels.associate { it.ownerUid to it.isFollowingCreator }
            creatorHandlesByUid = reels
                .associate { reel ->
                    val resolved = reel.ownerHandle.ifBlank {
                        if (reel.ownerUid == currentUid && creatorHandle.isNotBlank()) creatorHandle
                        else "@${reel.ownerUid.take(8).ifBlank { "imi_user" }}"
                    }
                    reel.ownerUid to resolved
                }
        } else {
            creatorHandlesByUid = emptyMap()
        }
    }

    LaunchedEffect(repository, currentUid) {
        ReelsVideoCache.bindUserScope(context, currentUid)
        launch(Dispatchers.IO) {
            val activePaths = runCatching {
                uploadJobDao.getRecoverableJobsForUser(currentUid)
                    .mapNotNull { it.preparedFilePath }
                    .toSet()
            }.getOrDefault(emptySet())
            ReelsVideoProcessor.cleanupStaleTempFiles(context, keepPaths = activePaths)
        }
        val admin = repository.loadUserProfile().getOrNull()?.role == "admin"
        isAdmin = admin
        reload(adminOverride = admin)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF06080F))
    ) {
        when {
            loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Teal)
                }
            }
            error != null -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Surface(
                        color = Color(0xFF141926),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reels_server_error_banner")
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(error.orEmpty(), color = ErrorColor, fontSize = 14.sp)
                            Button(
                                onClick = { reload() },
                                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Text(strings.retryBtn, color = Color.White)
                            }
                        }
                    }
                }
            }
            reels.isEmpty() -> {
                val browse = when (language.code) {
                    "ar" -> "تصفّح المجتمع"
                    "fr" -> "Explorer la communauté"
                    "es" -> "Explorar la comunidad"
                    "de" -> "Community entdecken"
                    "tr" -> "Topluluğu keşfet"
                    else -> "Browse community"
                }
                Box(Modifier.fillMaxSize().drawBehind {
                    val radius = size.maxDimension * 0.78f
                    drawRect(Brush.radialGradient(
                        listOf(Color(0x77307E83), Color.Transparent), Offset.Zero, radius
                    ))
                    drawRect(Brush.radialGradient(
                        listOf(Color(0x664C328F), Color.Transparent),
                        Offset(size.width, size.height), radius
                    ))
                }.padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 18.dp),
                    contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(Modifier.size(168.dp).background(Brush.radialGradient(
                            listOf(Color(0x885A5AAA), Color.Transparent)
                        )), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(104.dp).background(Brush.linearGradient(
                                listOf(Color(0xAA46D0C4), Color(0x66202342), Color(0xAA9D76E4))
                            ), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.VideoCall, null, Modifier.size(54.dp), Color(0xFFA3FFF2))
                            }
                            Icon(Icons.Filled.MusicNote, null,
                                Modifier.offset((-54).dp, (-54).dp), Color(0xFF9D9CFF))
                            listOf(
                                Triple((-46).dp, 46.dp, 6.dp),
                                Triple(58.dp, 48.dp, 5.dp),
                                Triple(18.dp, (-64).dp, 4.dp)
                            ).forEach { (dx, dy, dotSize) ->
                                Box(
                                    Modifier
                                        .offset(dx, dy)
                                        .size(dotSize)
                                        .background(Color(0xFFA3FFF2).copy(alpha = 0.72f), CircleShape)
                                )
                            }
                            listOf(-1, 1).forEach { sign ->
                                Surface(
                                    Modifier
                                        .offset((sign * 61).dp, (-sign * 42).dp)
                                        .size(38.dp)
                                        .graphicsLayer { rotationZ = sign * 12f },
                                    color = Color.White.copy(alpha = .12f),
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = .23f))
                                ) {
                                    Icon(Icons.Filled.PlayArrow, null, Modifier.padding(7.dp), Color.White)
                                }
                            }
                        }
                        Text(
                            text = strings.noReelsTitle,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = strings.noReelsDesc,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = handlePublishClick,
                            colors = ButtonDefaults.buttonColors(containerColor = Teal),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("reels_empty_publish_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.size(6.dp))
                            Text(strings.postReelBtn, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        androidx.compose.material3.TextButton(
                            onClick = { reload() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("reels_browse_community")
                        ) { Text(browse, color = Color(0xFF73F0E0)) }
                    }
                }
            }
            else -> {
                fun performLikeToggle(reelId: String, forceLikeOnly: Boolean) {
                    val currentState = serverLikeStates[reelId] ?: (false to 0)
                    if (forceLikeOnly && currentState.first) return
                    val nextLiked = !currentState.first
                    val nextCount = (currentState.second + if (nextLiked) 1 else -1).coerceAtLeast(0)
                    serverLikeStates = serverLikeStates + (reelId to (nextLiked to nextCount))
                    scope.launch {
                        reels.firstOrNull { it.id == reelId }?.let { target ->
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    ReelsBehavioralEngine.recordEngagementAction(
                                        dao = chatDao,
                                        reel = target,
                                        liked = nextLiked
                                    )
                                }
                            }
                        }
                        repository.toggleReelLike(reelId)
                            .onSuccess { (serverLiked, serverCount) ->
                                serverLikeStates = serverLikeStates + (reelId to (serverLiked to serverCount))
                            }
                            .onFailure { err ->
                                serverLikeStates = serverLikeStates + (reelId to currentState)
                                feedbackError = true
                                feedback = ServerErrorMapper.toLocalizedMessage(
                                    err,
                                    language,
                                    strings.offlineBanner
                                )
                            }
                    }
                }

                ReelsFeedPager(
                    reels = reels,
                    currentUid = currentUid,
                    creatorHandlesByUid = creatorHandlesByUid,
                    serverLikeStates = serverLikeStates,
                    viewsMap = viewsMap,
                    commentsCountMap = commentsCountMap,
                    followingCreators = followingCreators,
                    bookmarkedIds = bookmarkedIds,
                    wifiOnlyPreload = videoSettings.wifiOnlyPreload,
                    isMuted = isMuted,
                    isAdmin = isAdmin,
                    moderatingId = moderatingId,
                    showDoubleTapHeart = showDoubleTapHeart,
                    requestedScrollReelId = requestedScrollReelId,
                    onScrolledToRequestedReel = { requestedScrollReelId = null },
                    hasMoreReels = hasMoreReels,
                    loadingMoreReels = loadingMoreReels,
                    onLoadMore = { loadMoreReels() },
                    repository = repository,
                    chatDao = chatDao,
                    onToggleMute = { isMuted = !isMuted },
                    onViewRecorded = { reelId ->
                        scope.launch {
                            repository.recordReelView(reelId)
                                .onSuccess { serverViews ->
                                    viewsMap = viewsMap + (reelId to serverViews)
                                }
                        }
                    },
                    onToggleLike = { reelId -> performLikeToggle(reelId, forceLikeOnly = false) },
                    onDoubleTapLike = { reelId ->
                        performLikeToggle(reelId, forceLikeOnly = true)
                        showDoubleTapHeart = true
                    },
                    onToggleFollow = { targetUid ->
                        val prev = followingCreators[targetUid] == true
                        followingCreators = followingCreators + (targetUid to !prev)
                        scope.launch {
                            repository.toggleFollowCreator(targetUid)
                                .onSuccess { (isFollowing, _) ->
                                    followingCreators = followingCreators + (targetUid to isFollowing)
                                }
                                .onFailure { err ->
                                    followingCreators = followingCreators + (targetUid to prev)
                                    feedbackError = true
                                    feedback = ServerErrorMapper.toLocalizedMessage(
                                        err,
                                        language,
                                        strings.offlineBanner
                                    )
                                }
                        }
                    },
                    onToggleBookmark = { targetReel ->
                        scope.launch {
                            val currentlyBookmarked = targetReel.id in bookmarkedIds
                            withContext(Dispatchers.IO) {
                                if (currentlyBookmarked) {
                                    chatDao.deleteBookmark(targetReel.id)
                                } else {
                                    chatDao.upsertBookmark(
                                        ReelBookmarkEntity(
                                            reelId = targetReel.id,
                                            authorUid = targetReel.ownerUid,
                                            authorHandle = creatorHandlesByUid[targetReel.ownerUid] ?: targetReel.ownerHandle,
                                            caption = targetReel.caption,
                                            videoUrl = targetReel.mediaPath,
                                            thumbnailUrl = null,
                                            likesCount = serverLikeStates[targetReel.id]?.second ?: targetReel.likesCount,
                                            viewsCount = viewsMap[targetReel.id] ?: targetReel.viewsCount,
                                            savedAtMillis = System.currentTimeMillis()
                                        )
                                    )
                                }
                                ReelsBehavioralEngine.recordEngagementAction(
                                    dao = chatDao,
                                    reel = targetReel,
                                    bookmarked = !currentlyBookmarked
                                )
                            }
                            feedbackError = false
                            feedback = if (!currentlyBookmarked) strings.reelsBookmarkedBtn else strings.reelsBookmarkBtn
                        }
                    },
                    onDownloadReel = { targetReel, resolvedUrl ->
                        scope.launch {
                            val downloadUrl = resolvedUrl ?: repository.resolveReelPlayableUri(context, targetReel).getOrNull()
                            if (downloadUrl.isNullOrBlank()) {
                                feedbackError = true
                                feedback = strings.reelsDownloadFailed
                            } else {
                                ReelsDownloader.downloadReelToGallery(
                                    context = context,
                                    sourceUrlOrFileUri = downloadUrl,
                                    fileNameHint = "imi_${targetReel.id.take(10)}"
                                ).onSuccess {
                                    feedbackError = false
                                    feedback = strings.reelsDownloadSuccess
                                }.onFailure {
                                    feedbackError = true
                                    feedback = strings.reelsDownloadFailed
                                }
                            }
                        }
                    },
                    onOpenCreatorPage = {
                        if (hasCreatorPage) {
                            showMyPageDialog = true
                        } else {
                            openCreatorPageEditor(false, false)
                        }
                    },
                    onOpenComments = {
                        commentError = null
                        activeCommentsReel = it
                    },
                    onReportReel = {
                        reportError = null
                        reportingReel = it
                    },
                    onShowViewsFeedback = { totalViews ->
                        feedbackError = false
                        feedback = "$totalViews ${strings.reelsViewsSuffix}"
                    },
                    onSharedReel = { sharedReel ->
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                ReelsBehavioralEngine.recordEngagementAction(
                                    dao = chatDao,
                                    reel = sharedReel,
                                    shared = true
                                )
                            }
                        }
                    },
                    onShareError = {
                        feedbackError = true
                        feedback = strings.academyServerErrorFallback
                    },
                    onDeleteReel = { reelId ->
                        pendingDeleteReelId = reelId
                    },
                    onNotInterested = { dismissedReel ->
                        notInterestedIds = ReelsEngagementPreferences.markNotInterested(
                            context = context,
                            uid = currentUid,
                            reelId = dismissedReel.id
                        )
                        reels = reels.filterNot { it.id == dismissedReel.id }
                        feedbackError = false
                        feedback = strings.reelsNotInterestedFeedback
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                ReelsBehavioralEngine.recordNotInterested(chatDao, dismissedReel)
                            }
                        }
                    },
                    onReviewReel = { reelId, approved ->
                        moderatingId = reelId
                        scope.launch {
                            repository.reviewReel(reelId, approved = approved)
                                .onSuccess { reload() }
                                .onFailure { err ->
                                    feedbackError = true
                                    feedback = ServerErrorMapper.toLocalizedMessage(
                                        err,
                                        language,
                                        strings.academyServerErrorFallback
                                    )
                                }
                            moderatingId = null
                        }
                    }
                )
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color(0xA8000000), Color.Transparent)))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReelHeaderPill(strings.postReelBtn, Icons.Filled.Add,
                    Modifier.weight(1.35f).testTag("reels_publish_button"), onClick = handlePublishClick)
                ReelHeaderPill(strings.reelsMyPageBtn, Icons.Filled.Person,
                    Modifier.weight(1f).testTag("reels_my_page_button")) {
                    if (hasCreatorPage) showMyPageDialog = true
                    else openCreatorPageEditor(false, false)
                }
                ReelHeaderPill(strings.reelsForYou, null, Modifier.weight(1f), active = true) {
                    reload()
                }
                Surface(Modifier.size(48.dp), color = Color.Black.copy(alpha = .36f),
                    shape = CircleShape, border = BorderStroke(1.dp, Color.White.copy(alpha = .18f))) {
                    IconButton(onClick = { reload() },
                        modifier = Modifier.testTag("reels_refresh_button")) {
                        Icon(Icons.Filled.Refresh, strings.refreshBtn, tint = Color.White)
                    }
                }
            }
        }

        feedback?.let { msg ->
            Surface(
                color = if (feedbackError) ErrorColor else SuccessColor,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }

    if (showCreatePageDialog) {
        CreateOrEditCreatorPageDialog(
            isEditing = isEditingCreatorPage,
            handleInput = creatorHandleInput,
            onHandleChange = {
                creatorHandleInput = it
                creatorPageError = null
            },
            bioInput = creatorBioInput,
            onBioChange = { creatorBioInput = it },
            errorMessage = creatorPageError,
            onDismiss = {
                showCreatePageDialog = false
                openUploadAfterPageCreation = false
            },
            onSubmit = {
                val normalized = ReelsEngagementPreferences.normalizeHandle(creatorHandleInput)
                if (normalized.removePrefix("@").length < 3) {
                    creatorPageError = strings.reelsHandleMinLengthError
                    return@CreateOrEditCreatorPageDialog
                }
                val cleanBio = creatorBioInput.trim().take(160)
                ReelsCreatorPreferences.saveCreatorPage(context, currentUid, normalized, cleanBio)
                hasCreatorPage = true
                creatorHandle = normalized
                creatorBio = cleanBio
                showCreatePageDialog = false
                if (openUploadAfterPageCreation) {
                    openUploadAfterPageCreation = false
                    showUploadDialog = true
                }
            }
        )
    }

    if (showMyPageDialog) {
        val myReels = reels.filter { it.ownerUid == currentUid }
        val myTotalViews = myReels.sumOf { viewsMap[it.id] ?: it.viewsCount }
        val myTotalLikes = myReels.sumOf { serverLikeStates[it.id]?.second ?: it.likesCount }
        MyCreatorPageDialog(
            handle = creatorHandle,
            bio = creatorBio,
            myReelsCount = myReels.size,
            totalViews = myTotalViews,
            totalLikes = myTotalLikes,
            onDismiss = { showMyPageDialog = false },
            onEditPage = {
                showMyPageDialog = false
                openCreatorPageEditor(true, false)
            },
            onPublishReel = {
                showMyPageDialog = false
                showUploadDialog = true
            },
            myReels = myReels,
            savedBookmarks = savedBookmarks,
            onSelectReel = { targetReel ->
                showMyPageDialog = false
                requestedScrollReelId = targetReel.id
            },
            onDeleteReel = { targetReelId ->
                showMyPageDialog = false
                pendingDeleteReelId = targetReelId
            },
            onRemoveBookmark = { bookmarkId ->
                scope.launch(Dispatchers.IO) {
                    chatDao.deleteBookmark(bookmarkId)
                }
            }
        )
    }

    if (showUploadDialog) {
        val pickedDuration = when (val st = mediaUploadState) {
            is MediaUploadUiState.PreviewReady -> st.metadata.durationMillis ?: 0L
            is MediaUploadUiState.Error -> st.metadata?.durationMillis ?: 0L
            else -> 0L
        }
        ReelsUploadDialog(
            creatorHandle = creatorHandle,
            captionDraft = captionDraft,
            onCaptionChange = { captionDraft = it },
            uploading = mediaUploadState is MediaUploadUiState.Uploading,
            mediaState = mediaUploadState,
            coverThumbnailFile = coverThumbnailFile,
            trimStartMs = trimStartMs,
            trimEndMs = trimEndMs,
            totalDurationMs = pickedDuration,
            onTrimRangeChange = { startMs, endMs ->
                val validated = ReelsVideoProcessor.validateTrimRange(startMs, endMs, pickedDuration)
                trimStartMs = validated.startMs
                trimEndMs = validated.endMs
            },
            selectedQuality = uploadQuality,
            onQualityChange = { uploadQuality = it },
            processingVideo = processingVideo,
            onEditCreatorPage = {
                if (uploadJob?.isActive != true) {
                    showUploadDialog = false
                    openCreatorPageEditor(true, true)
                }
            },
            onPickVideo = {
                if (uploadJob?.isActive != true) {
                    videoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                }
            },
            onClearVideo = {
                if (uploadJob?.isActive != true) {
                    mediaUploadState = MediaUploadUiState.Idle
                    coverThumbnailFile = null
                    trimStartMs = 0L
                    trimEndMs = 0L
                }
            },
            activeUploadJobs = activeUploadJobs,
            onResumeUploadJob = { job ->
                if (uploadJob?.isActive == true) return@ReelsUploadDialog
                uploadJob = scope.launch {
                    val result = uploadCoordinator.executeJob(
                        ownerUid = currentUid,
                        uploadId = job.uploadId,
                        fetchToken = { force -> repository.fetchIdToken(force) }
                    )
                    uploadJob = null
                    result.onSuccess { newReelId ->
                        feedbackError = false
                        feedback = strings.reelsPublishedSuccessMsg
                        requestedScrollReelId = newReelId
                        reload(isAdmin)
                    }.onFailure { err ->
                        val code = ReelUploadDiagnostics.classifyFailureCode(err)
                        if (code == ReelUploadDiagnostics.CODE_NETWORK) {
                            ReelUploadWorker.enqueue(context, currentUid, job.uploadId, replaceExisting = true)
                        }
                        feedbackError = true
                        feedback = ReelUploadDiagnostics.localizedMessage(code, language)
                    }
                }
            },
            onCancelUploadJob = { job ->
                ReelUploadWorker.cancel(context, job.uploadId)
                scope.launch {
                    uploadCoordinator.cancelJob(
                        ownerUid = currentUid,
                        uploadId = job.uploadId,
                        fetchToken = { force -> repository.fetchIdToken(force) }
                    )
                }
            },
            onUploadSubmit = {
                if (uploadJob?.isActive == true) return@ReelsUploadDialog
                val state = mediaUploadState
                val meta = when (state) {
                    is MediaUploadUiState.PreviewReady -> state.metadata
                    is MediaUploadUiState.Error -> state.metadata
                    is MediaUploadUiState.Success -> state.metadata
                    else -> null
                }
                if (meta != null) {
                    val useSparkDirectUpload = !repository.imiApi.isConfigured()
                    uploadJob = scope.launch {
                        var processedFile: File? = null
                        var persistedJob: ReelUploadJobEntity? = null
                        try {
                            processingVideo = true
                            val maxAllowedBytes = if (useSparkDirectUpload) {
                                SocialAcademyRepository.MAX_SPARK_REEL_BYTES
                            } else {
                                MediaUploadManager.MAX_VIDEO_BYTES
                            }
                            val sourceDurationMs = meta.durationMillis ?: 0L
                            val sourceUri = Uri.parse(meta.uriString)
                            val hasHardTrim = sourceDurationMs > 0L && (trimStartMs > 250L || (trimEndMs in 1L until (sourceDurationMs - 250L)))
                            mediaUploadState = MediaUploadUiState.Uploading(
                                metadata = meta,
                                progress = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PROCESSING, 0f),
                                stageLabel = ReelUploadStateMachine.localizedStateLabel(ReelUploadState.PROCESSING, language)
                            )
                            var processedResult = kotlinx.coroutines.withTimeoutOrNull(ReelsVideoProcessor.ATTEMPT_TIMEOUT_MS) {
                                ReelsVideoProcessor.processVideoForUpload(
                                    context = context,
                                    inputUri = sourceUri,
                                    trimStartMs = trimStartMs,
                                    trimEndMs = trimEndMs,
                                    totalDurationMs = sourceDurationMs,
                                    qualityPreset = uploadQuality,
                                    sourceMetadata = meta,
                                    maxOutputBytes = maxAllowedBytes,
                                    onProgress = { frac ->
                                        mediaUploadState = MediaUploadUiState.Uploading(
                                            metadata = meta,
                                            progress = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PROCESSING, frac),
                                            stageLabel = ReelUploadStateMachine.localizedStateLabel(ReelUploadState.PROCESSING, language)
                                        )
                                    }
                                )
                            } ?: Result.failure(IllegalStateException("انتهت مهلة معالجة الفيديو."))
                            var readyFile = processedResult.getOrNull()
                            if (readyFile != null && readyFile.length() > maxAllowedBytes && uploadQuality != VideoQualityPreset.P480) {
                                runCatching { readyFile.delete() }
                                processedResult = kotlinx.coroutines.withTimeoutOrNull(ReelsVideoProcessor.ATTEMPT_TIMEOUT_MS) {
                                    ReelsVideoProcessor.processVideoForUpload(
                                        context = context,
                                        inputUri = sourceUri,
                                        trimStartMs = trimStartMs,
                                        trimEndMs = trimEndMs,
                                        totalDurationMs = sourceDurationMs,
                                        qualityPreset = VideoQualityPreset.P480,
                                        sourceMetadata = meta,
                                        maxOutputBytes = maxAllowedBytes,
                                        onProgress = { frac ->
                                            mediaUploadState = MediaUploadUiState.Uploading(
                                                metadata = meta,
                                                progress = ReelUploadStateMachine.computeOverallProgress(ReelUploadState.PROCESSING, frac),
                                                stageLabel = ReelUploadStateMachine.localizedStateLabel(ReelUploadState.PROCESSING, language)
                                            )
                                        }
                                    )
                                } ?: Result.failure(IllegalStateException("TRANSFORMER_STALL_TIMEOUT"))
                                readyFile = processedResult.getOrNull()
                            }
                            if (readyFile == null && !hasHardTrim &&
                                processedResult.exceptionOrNull()?.message != "INSUFFICIENT_STORAGE"
                            ) {
                                processedResult = ReelsVideoProcessor.copyOriginalToTempFileIfWithinLimit(
                                    context = context,
                                    inputUri = sourceUri,
                                    maxBytes = maxAllowedBytes
                                )
                                readyFile = processedResult.getOrNull()
                            }
                            processingVideo = false
                            if (readyFile == null) {
                                uploadJob = null
                                val rawErrMsg = processedResult.exceptionOrNull()?.message.orEmpty()
                                val isTimeout = rawErrMsg.contains("TIMEOUT", ignoreCase = true) || rawErrMsg.contains("مهلة")
                                val errEnum = if (rawErrMsg == "INSUFFICIENT_STORAGE") {
                                    MediaValidationError.INSUFFICIENT_STORAGE
                                } else {
                                    MediaValidationError.UNREADABLE_URI
                                }
                                mediaUploadState = MediaUploadUiState.Error(
                                    metadata = meta,
                                    error = errEnum,
                                    message = if (isTimeout) {
                                        ReelUploadDiagnostics.localizedMessage(ReelUploadDiagnostics.CODE_TIMEOUT, language)
                                    } else {
                                        MediaUploadManager.localizedValidationMessage(errEnum, MediaKind.VIDEO, language, strings)
                                    }
                                )
                                return@launch
                            }
                            processedFile = readyFile
                            if (readyFile.length() > maxAllowedBytes) {
                                uploadJob = null
                                runCatching { readyFile.delete() }
                                mediaUploadState = MediaUploadUiState.Error(
                                    metadata = meta,
                                    error = MediaValidationError.TOO_LARGE,
                                    message = if (useSparkDirectUpload) {
                                        ReelUploadDiagnostics.localizedMessage(
                                            ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE,
                                            language
                                        )
                                    } else {
                                        strings.mediaErrorTooLargeVideo
                                    }
                                )
                                return@launch
                            }

                            if (useSparkDirectUpload) {
                                val resolvedDurationSec = if (trimEndMs > trimStartMs) {
                                    ((trimEndMs - trimStartMs) / 1000L).toInt()
                                } else {
                                    (sourceDurationMs / 1000L).toInt()
                                }.coerceIn(0, 600)
                                val totalBytes = readyFile.length()
                                repository.uploadSparkReelFile(
                                    file = readyFile,
                                    contentType = "video/mp4",
                                    caption = captionDraft,
                                    durationSec = resolvedDurationSec,
                                    ownerHandle = creatorHandle,
                                    onProgress = { frac ->
                                        val stage = if (frac >= 0.90f) {
                                            ReelUploadState.PUBLISHING
                                        } else {
                                            ReelUploadState.UPLOADING
                                        }
                                        val confirmed = (totalBytes * frac.coerceIn(0f, 1f)).toLong()
                                        mediaUploadState = MediaUploadUiState.Uploading(
                                            metadata = meta,
                                            progress = 0.25f + 0.75f * frac.coerceIn(0f, 1f),
                                            stageLabel = ReelUploadStateMachine.localizedStateLabel(stage, language),
                                            confirmedBytes = confirmed,
                                            totalBytes = totalBytes
                                        )
                                    }
                                ).onSuccess { newReelId ->
                                    uploadJob = null
                                    mediaUploadState = MediaUploadUiState.Idle
                                    coverThumbnailFile = null
                                    captionDraft = ""
                                    trimStartMs = 0L
                                    trimEndMs = 0L
                                    showUploadDialog = false
                                    feedbackError = false
                                    feedback = strings.reelsPublishedSuccessMsg
                                    requestedScrollReelId = newReelId
                                    reload(isAdmin)
                                }.onFailure { err ->
                                    uploadJob = null
                                    val diagCode = (err as? ReelUploadDiagnosticException)?.diagnosticCode
                                        ?: ReelUploadDiagnostics.classifyFailureCode(err)
                                    val message = if (err is ReelUploadDiagnosticException) {
                                        ReelUploadDiagnostics.localizedMessage(diagCode, language)
                                    } else {
                                        ServerErrorMapper.toLocalizedMessage(
                                            err,
                                            language,
                                            ReelUploadDiagnostics.localizedMessage(diagCode, language)
                                        )
                                    }
                                    mediaUploadState = MediaUploadUiState.Error(
                                        metadata = meta,
                                        error = MediaValidationError.UNREADABLE_URI,
                                        message = message
                                    )
                                }
                                return@launch
                            }

                            val job = uploadCoordinator.createOrGetJob(
                                ownerUid = currentUid,
                                sourceUri = meta.uriString,
                                preparedFile = readyFile,
                                caption = captionDraft,
                                contentType = "video/mp4"
                            )
                            persistedJob = job
                            uploadCoordinator.executeJob(
                                ownerUid = currentUid,
                                uploadId = job.uploadId,
                                fetchToken = { force -> repository.fetchIdToken(force) },
                                onSnapshot = { snap ->
                                    mediaUploadState = MediaUploadUiState.Uploading(
                                        metadata = meta,
                                        progress = snap.progress,
                                        stageLabel = ReelUploadStateMachine.localizedStateLabel(snap.state, language),
                                        confirmedBytes = snap.job.confirmedUploadedBytes,
                                        totalBytes = snap.job.totalBytes,
                                        uploadId = snap.job.uploadId
                                    )
                                }
                            ).onSuccess { newReelId ->
                                uploadJob = null
                                mediaUploadState = MediaUploadUiState.Idle
                                coverThumbnailFile = null
                                captionDraft = ""
                                trimStartMs = 0L
                                trimEndMs = 0L
                                showUploadDialog = false
                                feedbackError = false
                                feedback = strings.reelsPublishedSuccessMsg
                                requestedScrollReelId = newReelId
                                reload(isAdmin)
                            }.onFailure { err ->
                                uploadJob = null
                                val code = ReelUploadDiagnostics.classifyFailureCode(err)
                                if (code in setOf(
                                        ReelUploadDiagnostics.CODE_NETWORK,
                                        ReelUploadDiagnostics.CODE_TIMEOUT,
                                        ReelUploadDiagnostics.CODE_DEADLINE_EXCEEDED,
                                        ReelUploadDiagnostics.CODE_UNAVAILABLE
                                    )
                                ) {
                                    ReelUploadWorker.enqueue(context, currentUid, job.uploadId)
                                }
                                mediaUploadState = MediaUploadUiState.Error(
                                    metadata = meta,
                                    error = MediaValidationError.UNREADABLE_URI,
                                    message = ReelUploadDiagnostics.localizedMessage(code, language)
                                )
                            }
                        } finally {
                            processingVideo = false
                            // Only delete temp file immediately if no recoverable Room job still points to it.
                            if (persistedJob == null) {
                                runCatching { processedFile?.delete() }
                            }
                        }
                    }
                }
            },
            onCancelUpload = {
                val activeId = (mediaUploadState as? MediaUploadUiState.Uploading)?.uploadId
                uploadJob?.cancel()
                uploadJob = null
                processingVideo = false
                if (!activeId.isNullOrBlank()) {
                    ReelUploadWorker.cancel(context, activeId)
                    scope.launch {
                        uploadCoordinator.cancelJob(
                            ownerUid = currentUid,
                            uploadId = activeId,
                            fetchToken = { force -> repository.fetchIdToken(force) }
                        )
                    }
                }
                val current = mediaUploadState
                mediaUploadState = if (current is MediaUploadUiState.Uploading) {
                    MediaUploadUiState.PreviewReady(current.metadata)
                } else {
                    MediaUploadUiState.Idle
                }
            },
            onDismiss = {
                if (uploadJob?.isActive != true && !processingVideo) {
                    showUploadDialog = false
                }
            }
        )
    }

    activeCommentsReel?.let { reel ->
        val serverComments by remember(reel.id) { repository.observeReelComments(reel.id) }
            .collectAsStateWithLifecycle(initialValue = emptyList())
        val totalViewsForReel = viewsMap[reel.id] ?: reel.viewsCount
        val totalCommentsCount = maxOf(commentsCountMap[reel.id] ?: reel.commentsCount, serverComments.size)
        ReelsCommentsDialog(
            reel = reel,
            comments = serverComments,
            totalViews = totalViewsForReel,
            commentDraft = newCommentText,
            onCommentDraftChange = {
                newCommentText = it
                commentError = null
            },
            totalCommentsOverride = totalCommentsCount,
            sendingComment = sendingComment,
            errorMsg = commentError,
            onSendComment = {
                val cleanText = newCommentText.trim()
                if (cleanText.isEmpty() || sendingComment) return@ReelsCommentsDialog
                sendingComment = true
                commentError = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            ReelsBehavioralEngine.recordEngagementAction(
                                dao = chatDao,
                                reel = reel,
                                commented = true
                            )
                        }
                    }
                    repository.addReelComment(reel.id, cleanText)
                        .onSuccess { updatedCount ->
                            commentsCountMap = commentsCountMap + (reel.id to updatedCount)
                            newCommentText = ""
                        }
                        .onFailure { err ->
                            commentError = ServerErrorMapper.toLocalizedMessage(
                                err,
                                language,
                                strings.offlineBanner
                            )
                        }
                    sendingComment = false
                }
            },
            onDismiss = { activeCommentsReel = null }
        )
    }

    reportingReel?.let { targetReel ->
        ReportReelDialog(
            submitting = submittingReport,
            errorMsg = reportError,
            onSubmitReason = { reason ->
                submittingReport = true
                reportError = null
                scope.launch {
                    repository.reportReel(targetReel.id, reason)
                        .onSuccess {
                            reportingReel = null
                            feedbackError = false
                            feedback = strings.reelsReportSubmitted
                        }
                        .onFailure { err ->
                            reportError = ServerErrorMapper.toLocalizedMessage(
                                err,
                                language,
                                strings.offlineBanner
                            )
                        }
                    submittingReport = false
                }
            },
            onDismiss = { reportingReel = null }
        )
    }

    pendingDeleteReelId?.let { targetReelId ->
        ConfirmDeleteReelDialog(
            deleting = deletingReel,
            onConfirm = {
                deletingReel = true
                scope.launch {
                    repository.deleteOwnReel(targetReelId)
                        .onSuccess {
                            pendingDeleteReelId = null
                            feedbackError = false
                            feedback = strings.reelsDeletedMsg
                            reload()
                        }
                        .onFailure { err ->
                            pendingDeleteReelId = null
                            feedbackError = true
                            feedback = ServerErrorMapper.toLocalizedMessage(
                                err,
                                language,
                                strings.academyServerErrorFallback
                            )
                        }
                    deletingReel = false
                }
            },
            onDismiss = { pendingDeleteReelId = null }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ReelsFeedPager(
    reels: List<ReelItem>,
    currentUid: String,
    creatorHandlesByUid: Map<String, String>,
    serverLikeStates: Map<String, Pair<Boolean, Int>>,
    viewsMap: Map<String, Int>,
    commentsCountMap: Map<String, Int>,
    followingCreators: Map<String, Boolean>,
    bookmarkedIds: Set<String>,
    wifiOnlyPreload: Boolean,
    isMuted: Boolean,
    isAdmin: Boolean,
    moderatingId: String?,
    showDoubleTapHeart: Boolean,
    requestedScrollReelId: String? = null,
    onScrolledToRequestedReel: () -> Unit = {},
    hasMoreReels: Boolean = false,
    loadingMoreReels: Boolean = false,
    onLoadMore: () -> Unit = {},
    repository: SocialAcademyRepository,
    chatDao: ChatDao,
    onToggleMute: () -> Unit,
    onViewRecorded: (String) -> Unit,
    onToggleLike: (String) -> Unit,
    onDoubleTapLike: (String) -> Unit,
    onToggleFollow: (String) -> Unit,
    onToggleBookmark: (ReelItem) -> Unit,
    onDownloadReel: (ReelItem, String?) -> Unit,
    onOpenCreatorPage: () -> Unit,
    onOpenComments: (ReelItem) -> Unit,
    onReportReel: (ReelItem) -> Unit,
    onShowViewsFeedback: (Int) -> Unit,
    onSharedReel: (ReelItem) -> Unit,
    onShareError: () -> Unit,
    onDeleteReel: (String) -> Unit,
    onNotInterested: (ReelItem) -> Unit,
    onReviewReel: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val strings = LocalAppStrings.current
    val trackerScope = rememberCoroutineScope()
    var resolvedUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resolvingUrlIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var failedUrlIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isPlayerBuffering by remember { mutableStateOf(false) }
    var playerErrorReelId by remember { mutableStateOf<String?>(null) }
    var isCurrentVideoLandscape by remember { mutableStateOf(false) }
    var retryTrigger by remember { mutableStateOf(0) }
    var isPaused by remember { mutableStateOf(false) }
    var lastRecordedViewId by remember { mutableStateOf<String?>(null) }
    var currentNetworkProfile by remember { mutableStateOf(ReelsNetworkEngine.inspectProfile(context)) }

    val pagerState = rememberPagerState(pageCount = { reels.size })
    val currentActiveReelId by rememberUpdatedState(reels.getOrNull(pagerState.currentPage)?.id)
    val latestOnLoadMore by rememberUpdatedState(onLoadMore)

    LaunchedEffect(requestedScrollReelId, reels) {
        val targetId = requestedScrollReelId ?: return@LaunchedEffect
        val targetIndex = reels.indexOfFirst { it.id == targetId }
        if (targetIndex >= 0) {
            pagerState.animateScrollToPage(targetIndex)
            onScrolledToRequestedReel()
        }
    }

    LaunchedEffect(pagerState.currentPage, reels.size, hasMoreReels, loadingMoreReels) {
        if (ReelsFeedEngine.shouldLoadMore(
                currentIndex = pagerState.currentPage,
                totalLoaded = reels.size,
                hasMore = hasMoreReels,
                isLoadingMore = loadingMoreReels
            )
        ) {
            latestOnLoadMore()
        }
    }

    var engineVersion by remember { mutableStateOf(0) }
    val preloadEngine = remember(context, engineVersion) { ReelsPreloadEngine(context) }
    val initialPolicy = remember(context, wifiOnlyPreload) {
        ReelsNetworkEngine.currentPolicy(context, wifiOnlyPreload)
    }
    var transientRetryJob by remember { mutableStateOf<Job?>(null) }
    val playbackEngine = remember(context, engineVersion) {
        ReelsPlaybackEngine(
            context = context,
            initialPolicy = initialPolicy,
            onBufferingChanged = { buffering -> isPlayerBuffering = buffering },
            onFirstFrameRendered = { isPlayerBuffering = false },
            onVideoAspectChanged = { landscape -> isCurrentVideoLandscape = landscape },
            onTerminalError = { failedId, _ ->
                isPlayerBuffering = false
                if (currentActiveReelId == failedId) {
                    playerErrorReelId = failedId
                }
            },
            onRetryScheduled = { retryId, delayMs ->
                transientRetryJob?.cancel()
                transientRetryJob = trackerScope.launch {
                    delay(delayMs)
                    if (currentActiveReelId == retryId) {
                        retryTrigger++
                    }
                }
            }
        )
    }
    val exoPlayer = playbackEngine.player

    LaunchedEffect(context, wifiOnlyPreload, engineVersion) {
        ReelsNetworkEngine.observeProfile(context).collect { profile ->
            currentNetworkProfile = profile
            val updatedPolicy = ReelsNetworkEngine.computePolicy(
                profile = profile,
                wifiOnlyPreload = wifiOnlyPreload,
                isLowMemoryDevice = ReelsNetworkEngine.isLowMemoryDevice(context),
                isPowerSaveMode = ReelsNetworkEngine.isPowerSaveMode(context)
            )
            playbackEngine.updateNetworkPolicy(updatedPolicy)
            if (updatedPolicy.maxPreloadBytes <= 0L) {
                preloadEngine.cancelAll()
            }
        }
    }

    DisposableEffect(lifecycleOwner, playbackEngine, preloadEngine) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    preloadEngine.cancelAll()
                    transientRetryJob?.cancel()
                    playbackEngine.pauseForSystemEvent()
                }
                Lifecycle.Event.ON_RESUME -> {
                    playbackEngine.resumeFromSystemEvent()
                    isPaused = playbackEngine.isUserPaused()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            transientRetryJob?.cancel()
            preloadEngine.cancelAll()
            playbackEngine.release()
            engineVersion++
        }
    }

    LaunchedEffect(isMuted) {
        playbackEngine.setMuted(isMuted)
    }

    val activeReelForBehavior = reels.getOrNull(pagerState.currentPage)
    DisposableEffect(activeReelForBehavior?.id) {
        val watchedReel = activeReelForBehavior
        val startedAtMs = System.currentTimeMillis()
        onDispose {
            if (watchedReel != null) {
                val watchedMs = System.currentTimeMillis() - startedAtMs
                val durMs = playbackEngine.durationMs().takeIf { it > 0L }
                    ?: (watchedReel.durationSec.takeIf { it > 0 }?.times(1000L) ?: 10_000L)
                val skippedEarly = watchedMs < 2_500L && durMs > 5_000L
                trackerScope.launch(Dispatchers.IO) {
                    runCatching {
                        ReelsBehavioralEngine.recordWatchEvent(
                            dao = chatDao,
                            reel = watchedReel,
                            watchedMs = watchedMs,
                            durationMs = durMs,
                            skippedEarly = skippedEarly
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(pagerState.currentPage, reels, retryTrigger, wifiOnlyPreload, currentNetworkProfile) {
        val activeIndex = pagerState.currentPage
        val currentReel = reels.getOrNull(activeIndex)
        val token = playbackEngine.nextActivationToken()
        transientRetryJob?.cancel()
        playerErrorReelId = null
        isCurrentVideoLandscape = false
        if (currentReel == null) {
            preloadEngine.cancelAll()
            playbackEngine.stopCurrent()
            return@LaunchedEffect
        }

        // Fast-scroll settle debounce: immediately halt stale work, wait briefly before loading bytes.
        preloadEngine.cancelAll()
        delay(120L)
        if (!playbackEngine.isTokenCurrent(token)) return@LaunchedEffect

        if (currentReel.id != lastRecordedViewId) {
            onViewRecorded(currentReel.id)
            lastRecordedViewId = currentReel.id
        }
        isPaused = false

        val reelIds = reels.map { it.id }
        val prunedUrls = preloadEngine.pruneWindow(resolvedUrls, reelIds, activeIndex)
        if (prunedUrls !== resolvedUrls) {
            resolvedUrls = prunedUrls
        }

        val cached = resolvedUrls[currentReel.id]
        val url = if (cached != null) {
            cached
        } else {
            resolvingUrlIds = resolvingUrlIds + currentReel.id
            failedUrlIds = failedUrlIds - currentReel.id
            val fetched = try {
                repository.resolveReelPlayableUri(context, currentReel).getOrNull()
            } finally {
                resolvingUrlIds = resolvingUrlIds - currentReel.id
            }
            if (!playbackEngine.isTokenCurrent(token)) return@LaunchedEffect
            if (fetched != null) {
                resolvedUrls = resolvedUrls + (currentReel.id to fetched)
            } else {
                failedUrlIds = failedUrlIds + currentReel.id
            }
            fetched
        }
        if (!playbackEngine.isTokenCurrent(token)) return@LaunchedEffect
        if (url != null && (url.startsWith("file://") || InputSanitizer.isAllowedExternalHttpsUrl(url))) {
            playbackEngine.playReel(
                reelId = currentReel.id,
                url = url,
                token = token,
                isRetry = retryTrigger > 0
            )
        } else {
            if (url != null) {
                failedUrlIds = failedUrlIds + currentReel.id
            }
            playbackEngine.stopCurrent()
        }

        val policy = ReelsNetworkEngine.computePolicy(
            profile = currentNetworkProfile,
            wifiOnlyPreload = wifiOnlyPreload,
            isLowMemoryDevice = ReelsNetworkEngine.isLowMemoryDevice(context),
            isPowerSaveMode = ReelsNetworkEngine.isPowerSaveMode(context)
        )
        val targets = preloadEngine.planPreloadTargets(reelIds, activeIndex, policy)
        val keepIds = (targets + currentReel.id).toSet()
        for (targetId in targets) {
            if (!playbackEngine.isTokenCurrent(token)) break
            val targetReel = reels.firstOrNull { it.id == targetId } ?: continue
            val targetUrl = resolvedUrls[targetId]
                ?: repository.resolveReelPlayableUri(context, targetReel).getOrNull()?.also { fetched ->
                    if (playbackEngine.isTokenCurrent(token)) {
                        resolvedUrls = resolvedUrls + (targetId to fetched)
                    }
                }
            if (targetUrl != null && InputSanitizer.isAllowedExternalHttpsUrl(targetUrl)) {
                preloadEngine.preloadBytes(
                    scope = trackerScope,
                    reelId = targetId,
                    url = targetUrl,
                    maxBytes = policy.maxPreloadBytes,
                    keepIds = keepIds
                )
            }
        }
    }

    VerticalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("reels_vertical_pager")
    ) { page ->
        val reel = reels[page]
        val isActivePage = pagerState.currentPage == page
        val isMine = reel.ownerUid == currentUid
        val likePair = serverLikeStates[reel.id]
        val isLiked = likePair?.first ?: reel.isLiked
        val likeCount = likePair?.second ?: reel.likesCount
        val totalViews = viewsMap[reel.id] ?: reel.viewsCount
        val totalComments = commentsCountMap[reel.id] ?: reel.commentsCount
        val isFollowingCreator = followingCreators[reel.ownerUid] ?: reel.isFollowingCreator
        val resolvedOwnerHandle = creatorHandlesByUid[reel.ownerUid]
            ?: reel.ownerHandle.ifBlank { "@${reel.ownerUid.take(8).ifBlank { "imi_user" }}" }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(reel.id, isActivePage) {
                    detectTapGestures(
                        onTap = {
                            if (isActivePage) {
                                isPaused = playbackEngine.toggleUserPause()
                            }
                        },
                        onDoubleTap = { onDoubleTapLike(reel.id) }
                    )
                }
        ) {
            val isResolvingUrl = reel.id in resolvingUrlIds || (resolvedUrls[reel.id] == null && reel.id !in failedUrlIds)
            val hasVideoFailure = isActivePage && (reel.id in failedUrlIds || playerErrorReelId == reel.id)
            val showVideoLoadingSpinner = isActivePage && !hasVideoFailure && (isResolvingUrl || isPlayerBuffering)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0E162B), Color(0xFF1A1038), Color(0xFF06080F))
                        )
                    )
            )

            if (isActivePage && resolvedUrls[reel.id] != null && !hasVideoFailure) {
                val desiredResizeMode = if (isCurrentVideoLandscape) {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            runCatching {
                                if (!playbackEngine.isReleased()) {
                                    player = exoPlayer
                                }
                            }
                            useController = false
                            resizeMode = desiredResizeMode
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view ->
                        runCatching {
                            val targetPlayer = if (!playbackEngine.isReleased()) exoPlayer else null
                            if (view.player !== targetPlayer) view.player = targetPlayer
                            if (view.resizeMode != desiredResizeMode) view.resizeMode = desiredResizeMode
                        }
                    },
                    onRelease = { view ->
                        runCatching { view.player = null }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (showVideoLoadingSpinner) {
                ReelVideoLoadingOverlay(
                    isResolvingUrl = isResolvingUrl,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else if (hasVideoFailure) {
                ReelVideoErrorOverlay(
                    onRetry = {
                        repository.clearCachedReelMedia(context, reel)
                        failedUrlIds = failedUrlIds - reel.id
                        resolvedUrls = resolvedUrls - reel.id
                        playerErrorReelId = null
                        retryTrigger++
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
            } else if (isActivePage && isPaused) {
                Surface(
                    color = Color.Black.copy(alpha = 0.48f),
                    shape = CircleShape,
                    modifier = Modifier
                        .size(68.dp)
                        .align(Alignment.Center)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = strings.playPreviewBtn,
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isActivePage && showDoubleTapHeart,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = Color(0xFFFF3B5C),
                    modifier = Modifier.size(92.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                        )
                    )
            )

            val moreLabel = when (LocalAppLanguage.current.code) {
                "ar" -> "المزيد"
                "fr" -> "Plus"
                "es" -> "Más"
                "de" -> "Mehr"
                "tr" -> "Diğer"
                else -> "More"
            }
            var more by remember(reel.id) { mutableStateOf(false) }
            Column(
                modifier = Modifier.align(AbsoluteAlignment.BottomRight)
                    .absolutePadding(right = 10.dp, bottom = 16.dp, top = 76.dp)
                    .widthIn(max = 72.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val follow = !isMine && reel.ownerUid.isNotBlank()
                val label = if (isFollowingCreator) strings.reelsFollowingBtn else strings.reelsFollowBtn
                Box(Modifier.size(56.dp).clickable(
                    enabled = isMine || follow,
                    onClickLabel = if (isMine) strings.reelsMyPageBtn else label
                ) {
                    if (isMine) onOpenCreatorPage() else onToggleFollow(reel.ownerUid)
                }.then(if (follow) Modifier.testTag("reels_follow_button_" + reel.id) else Modifier),
                    contentAlignment = Alignment.TopCenter) {
                    Surface(Modifier.size(44.dp), color = Teal, shape = CircleShape,
                        border = BorderStroke(2.dp, Color.White)) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(resolvedOwnerHandle.removePrefix("@").take(1).uppercase().ifBlank { "I" },
                                color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (follow) {
                        Icon(if (isFollowingCreator) Icons.Filled.CheckCircle else Icons.Filled.Add,
                            label, Modifier.align(Alignment.BottomCenter).size(21.dp)
                                .background(if (isFollowingCreator) Teal else Color(0xFFFF3862), CircleShape),
                            Color.White)
                    }
                }
                ReelActionButton(
                    icon = if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    tint = if (isLiked) Color(0xFFFF3B5C) else Color.White,
                    label = ReelsEngagementPreferences.formatCompactCount(likeCount),
                    contentDescription = strings.likeLabel,
                    modifier = Modifier.testTag("reels_like_button"),
                    onClick = { onToggleLike(reel.id) }
                )
                ReelActionButton(
                    icon = Icons.Filled.ChatBubbleOutline,
                    tint = Color.White,
                    label = ReelsEngagementPreferences.formatCompactCount(totalComments),
                    contentDescription = strings.commentsLabel,
                    modifier = Modifier.testTag("reels_comments_button"),
                    onClick = { onOpenComments(reel) }
                )
                ReelActionButton(
                    icon = Icons.Filled.Share,
                    tint = Color.White,
                    label = strings.share,
                    contentDescription = strings.share,
                    modifier = Modifier.testTag("reels_share_button"),
                    onClick = {
                        onSharedReel(reel)
                        if (!SafeIntentHelper.sharePlainText(
                                context = context,
                                text = "${strings.appName} Reels: ${reel.caption.ifBlank { strings.originalAudioLabel }}",
                                chooserTitle = strings.share
                            )
                        ) {
                            onShareError()
                        }
                    }
                )
                val isBookmarked = reel.id in bookmarkedIds
                ReelActionButton(
                    icon = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    tint = if (isBookmarked) Teal else Color.White,
                    label = if (isBookmarked) strings.reelsBookmarkedBtn else strings.reelsBookmarkBtn,
                    contentDescription = if (isBookmarked) strings.reelsBookmarkedBtn else strings.reelsBookmarkBtn,
                    modifier = Modifier.testTag("reels_bookmark_button"),
                    onClick = { onToggleBookmark(reel) }
                )
                ReelActionButton(
                    icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    tint = Color.White,
                    label = if (isMuted) strings.muteLabel else strings.soundLabel,
                    contentDescription = if (isMuted) strings.muteLabel else strings.soundLabel,
                    modifier = Modifier.testTag("reels_mute_button"),
                    onClick = onToggleMute
                )
                IconButton(
                    onClick = { more = !more },
                    modifier = Modifier.testTag("reels_more_button")
                ) {
                    Icon(Icons.Filled.MoreVert, moreLabel, tint = Color.White)
                }
                if (more) {
                    ReelActionButton(
                        icon = Icons.Filled.Visibility,
                        tint = Color.White,
                        label = ReelsEngagementPreferences.formatCompactCount(totalViews),
                        contentDescription = strings.reelsTotalViewsLabel,
                        modifier = Modifier.testTag("reels_views_indicator"),
                        onClick = { onShowViewsFeedback(totalViews) }
                    )
                    ReelActionButton(
                        icon = Icons.Filled.Download,
                        tint = Color.White,
                        label = strings.reelsDownloadBtn,
                        contentDescription = strings.reelsDownloadBtn,
                        modifier = Modifier.testTag("reels_download_button"),
                        onClick = { onDownloadReel(reel, resolvedUrls[reel.id]) }
                    )
                    if (isMine || isAdmin) {
                        ReelActionButton(
                            icon = Icons.Filled.DeleteOutline,
                            tint = ErrorColor,
                            label = strings.delete,
                            contentDescription = strings.delete,
                            modifier = Modifier.testTag("reels_delete_button"),
                            onClick = { onDeleteReel(reel.id) }
                        )
                    }
                    if (!isMine) {
                        ReelActionButton(
                            icon = Icons.Filled.VisibilityOff,
                            tint = Color.White,
                            label = strings.reelsNotInterestedBtn,
                            contentDescription = strings.reelsNotInterestedBtn,
                            modifier = Modifier.testTag("reels_not_interested_button"),
                            onClick = { onNotInterested(reel) }
                        )
                        ReelActionButton(
                            icon = Icons.Filled.Flag,
                            tint = Color.White,
                            label = strings.reelsReportBtn,
                            contentDescription = strings.reelsReportBtn,
                            modifier = Modifier.testTag("reels_report_button"),
                            onClick = { onReportReel(reel) }
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(AbsoluteAlignment.BottomLeft)
                    .absolutePadding(left = 16.dp, right = 94.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = resolvedOwnerHandle,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    if (reel.createdAtMillis > 0L) {
                        Text(android.text.format.DateUtils.getRelativeTimeSpanString(
                            reel.createdAtMillis, System.currentTimeMillis(),
                            android.text.format.DateUtils.MINUTE_IN_MILLIS
                        ).toString(), color = Color.LightGray, fontSize = 11.sp, maxLines = 1)
                    }
                    val statusLabel = when (reel.status) {
                        "pending" -> strings.pendingLabel
                        "uploading" -> strings.uploadingProgressLabel
                        "rejected" -> strings.chatsRejectBtn
                        else -> strings.approvedLabel
                    }
                    if (reel.status != "approved") Surface(
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = statusLabel,
                            color = Color.White,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                if (reel.caption.isNotBlank()) {
                    var captionExpanded by remember(reel.id) { mutableStateOf(false) }
                    Text(
                        text = reel.caption,
                        color = Color.White,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = if (captionExpanded) 10 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clickable { captionExpanded = !captionExpanded }
                            .testTag("reels_caption_text")
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(
                        text = "$totalViews ${strings.reelsViewsSuffix}",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp
                    )
                }
                if (isAdmin && reel.status == "pending") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = moderatingId != reel.id,
                            onClick = { onReviewReel(reel.id, true) },
                            colors = ButtonDefaults.buttonColors(containerColor = SuccessColor),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(strings.approvedLabel, fontSize = 12.sp)
                        }
                        Button(
                            enabled = moderatingId != reel.id,
                            onClick = { onReviewReel(reel.id, false) },
                            colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(strings.chatsRejectBtn, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReelActionButton(
    icon: ImageVector,
    tint: Color,
    label: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.42f),
            shape = CircleShape,
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun ReelVideoLoadingOverlay(
    isResolvingUrl: Boolean,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Surface(
        color = Color.Black.copy(alpha = 0.58f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier.testTag("reels_video_loading_overlay")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                color = Teal,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("reels_video_loading_spinner")
            )
            Text(
                text = if (isResolvingUrl) {
                    strings.reelsFetchingCloudVideo
                } else {
                    strings.reelsBufferingVideo
                },
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
internal fun ReelVideoErrorOverlay(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    Surface(
        color = Color.Black.copy(alpha = 0.65f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier.testTag("reels_video_error_overlay")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.reelsVideoLoadFailed,
                color = ErrorColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = Teal),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("reels_video_retry_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(strings.reelsRetryVideoBtn, color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun isWifiConnection(context: Context): Boolean {
    return runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val active = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(false)
}

@Composable
private fun ReelHeaderPill(
    label: String,
    icon: ImageVector?,
    modifier: Modifier,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Surface(modifier.heightIn(min = 48.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .18f)),
        color = Color.White.copy(alpha = if (active) .23f else .10f)) {
        Box(contentAlignment = Alignment.Center) {
            Row(
                Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) {
                    Icon(icon, null, Modifier.size(15.dp), Color(0xFF7FFFF1))
                    Spacer(Modifier.size(4.dp))
                }
                Text(
                    label,
                    color = Color.White,
                    fontSize = 11.sp,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (active) Box(Modifier.align(Alignment.BottomCenter)
                .size(6.dp).background(Color(0xFF49F4DC), CircleShape))
        }
    }
}
