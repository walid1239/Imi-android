package com.walid.chat.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.view.ViewGroup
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
import com.walid.chat.core.ReelsCreatorPreferences
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.core.VideoPreferences
import com.walid.chat.core.VideoQualityPreset
import com.walid.chat.core.media.ReelsDownloader
import com.walid.chat.core.media.ReelsVideoCache
import com.walid.chat.core.media.ReelsVideoProcessor
import com.walid.chat.core.recommendations.ReelsBehavioralEngine
import com.walid.chat.data.local.ChatDao
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.ReelBookmarkEntity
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
    var reelsUploadAvailable by remember { mutableStateOf(true) }
    var captionDraft by remember { mutableStateOf("") }
    var videoUrlDraft by remember { mutableStateOf("") }
    var publishingUrl by remember { mutableStateOf(false) }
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
                mediaUploadState = MediaUploadUiState.Validating
                coverThumbnailFile = null
                val inspected = MediaUploadManager.inspectUri(context, uri, MediaKind.VIDEO)
                inspected.onSuccess { meta ->
                    val err = MediaUploadManager.validateMetadata(
                        metadata = meta,
                        expectedKind = MediaKind.VIDEO,
                        isOnline = NetworkMonitor.isOnline(context)
                    )
                    if (err != null) {
                        mediaUploadState = MediaUploadUiState.Error(
                            metadata = meta,
                            error = err,
                            message = MediaUploadManager.errorMessage(err, MediaKind.VIDEO, strings)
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

    var isAdmin by remember { mutableStateOf(false) }
    var moderatingId by remember { mutableStateOf<String?>(null) }
    var requestedScrollReelId by remember { mutableStateOf<String?>(null) }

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
        scope.launch {
            repository.loadApprovedReels(includePendingForAdmin = adminOverride)
                .onSuccess { loaded ->
                    val ranked = withContext(Dispatchers.IO) {
                        val behaviors = runCatching { chatDao.getAllBehaviors() }.getOrDefault(emptyList())
                        val followedUids = loaded.filter { it.isFollowingCreator }.map { it.ownerUid }.toSet()
                        ReelsBehavioralEngine.rankForYouReels(
                            reels = loaded,
                            behaviors = behaviors,
                            followedCreatorUids = followedUids,
                            blockedCreatorUids = blockedCreatorUids,
                            notInterestedReelIds = notInterestedIds
                        )
                    }
                    reels = ranked
                }
                .onFailure { err ->
                    error = ServerErrorMapper.toLocalizedMessage(err, language, strings.academyServerErrorFallback)
                }
            loading = false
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

    LaunchedEffect(repository) {
        launch {
            reelsUploadAvailable = repository.checkReelsUploadAvailability()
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
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = Purple.copy(alpha = 0.22f),
                            shape = CircleShape,
                            modifier = Modifier.size(68.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.VideoCall, contentDescription = null, tint = Teal, modifier = Modifier.size(34.dp))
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

        // Top IMI Reels header bar with scrim for readable overlay contrast
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                    )
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.58f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(onClick = handlePublishClick)
                            .testTag("reels_publish_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = strings.postReelBtn, tint = Blue, modifier = Modifier.size(18.dp))
                            Text(strings.postReelBtn, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.58f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable {
                                if (hasCreatorPage) {
                                    showMyPageDialog = true
                                } else {
                                    openCreatorPageEditor(false, false)
                                }
                            }
                            .testTag("reels_my_page_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Filled.Person,
                                contentDescription = strings.reelsMyPageBtn,
                                tint = if (hasCreatorPage) Teal else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (hasCreatorPage) strings.reelsMyPageBtn else strings.reelsCreatePageTitle,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = strings.reelsForYou,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                    if (reels.isNotEmpty()) {
                        Text(
                            text = strings.reelsSmartFeedBadge,
                            color = Teal.copy(alpha = 0.95f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.52f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        onClick = { reload() },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("reels_refresh_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = strings.refreshBtn, tint = Color.White)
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
            reelsUploadAvailable = reelsUploadAvailable,
            videoUrlDraft = videoUrlDraft,
            onVideoUrlChange = { videoUrlDraft = it },
            publishingUrl = publishingUrl,
            onPublishUrlSubmit = {
                val cleanUrl = videoUrlDraft.trim()
                if (!cleanUrl.startsWith("https://") || cleanUrl.length < 12) {
                    feedback = strings.reelsInvalidVideoUrlError
                    feedbackError = true
                    return@ReelsUploadDialog
                }
                publishingUrl = true
                scope.launch {
                    try {
                        repository.publishReelWithUrl(
                            videoUrl = cleanUrl,
                            caption = captionDraft,
                            ownerHandle = creatorHandle
                        ).onSuccess { newReelId ->
                            videoUrlDraft = ""
                            captionDraft = ""
                            showUploadDialog = false
                            feedback = strings.reelsPublishedSuccessMsg
                            feedbackError = false
                            requestedScrollReelId = newReelId
                            reload(isAdmin)
                        }.onFailure { err ->
                            feedback = ServerErrorMapper.toLocalizedMessage(
                                err,
                                language,
                                strings.sparkMediaBlockerBody
                            )
                            feedbackError = true
                        }
                    } finally {
                        publishingUrl = false
                    }
                }
            },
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
                    uploadJob = scope.launch {
                        var processedFile: File? = null
                        try {
                            processingVideo = true
                            val sourceDurationMs = meta.durationMillis ?: 0L
                            val sourceUri = Uri.parse(meta.uriString)
                            val hasHardTrim = sourceDurationMs > 0L && (trimStartMs > 250L || (trimEndMs in 1L until (sourceDurationMs - 250L)))
                            var processedResult = ReelsVideoProcessor.processVideoForUpload(
                                context = context,
                                inputUri = sourceUri,
                                trimStartMs = trimStartMs,
                                trimEndMs = trimEndMs,
                                totalDurationMs = sourceDurationMs,
                                qualityPreset = uploadQuality
                            )
                            var readyFile = processedResult.getOrNull()
                            if (readyFile != null && readyFile.length() > SocialAcademyRepository.MAX_SPARK_REEL_BYTES && uploadQuality != VideoQualityPreset.P480) {
                                runCatching { readyFile.delete() }
                                processedResult = ReelsVideoProcessor.processVideoForUpload(
                                    context = context,
                                    inputUri = sourceUri,
                                    trimStartMs = trimStartMs,
                                    trimEndMs = trimEndMs,
                                    totalDurationMs = sourceDurationMs,
                                    qualityPreset = VideoQualityPreset.P480
                                )
                                readyFile = processedResult.getOrNull()
                            }
                            if (readyFile == null && !hasHardTrim) {
                                processedResult = ReelsVideoProcessor.copyOriginalToTempFileIfWithinLimit(
                                    context = context,
                                    inputUri = sourceUri,
                                    maxBytes = SocialAcademyRepository.MAX_SPARK_REEL_BYTES
                                )
                                readyFile = processedResult.getOrNull()
                            }
                            processingVideo = false
                            if (readyFile == null) {
                                uploadJob = null
                                mediaUploadState = MediaUploadUiState.Error(
                                    metadata = meta,
                                    error = MediaValidationError.UNREADABLE_URI,
                                    message = processedResult.exceptionOrNull()?.message ?: strings.mediaErrorUnreadable
                                )
                                return@launch
                            }
                            processedFile = readyFile
                            if (readyFile.length() > SocialAcademyRepository.MAX_SPARK_REEL_BYTES) {
                                uploadJob = null
                                mediaUploadState = MediaUploadUiState.Error(
                                    metadata = meta,
                                    error = MediaValidationError.TOO_LARGE,
                                    message = strings.mediaErrorTooLargeVideo
                                )
                                return@launch
                            }
                            val effectiveEndMs = trimEndMs.takeIf { it > trimStartMs } ?: sourceDurationMs
                            val computedDurationSec = (((effectiveEndMs - trimStartMs).coerceAtLeast(1_000L)) / 1_000L).toInt()
                            mediaUploadState = MediaUploadUiState.Uploading(meta, 0.01f)
                            repository.uploadAndSubmitReel(
                                videoUri = Uri.fromFile(readyFile),
                                contentType = "video/mp4",
                                caption = captionDraft,
                                durationSec = computedDurationSec,
                                ownerHandle = creatorHandle,
                                onProgress = { p -> mediaUploadState = MediaUploadUiState.Uploading(meta, p) }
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
                                mediaUploadState = MediaUploadUiState.Error(
                                    metadata = meta,
                                    error = MediaValidationError.UNREADABLE_URI,
                                    message = ServerErrorMapper.toLocalizedMessage(err, language, strings.offlineBanner)
                                )
                            }
                        } finally {
                            processingVideo = false
                            runCatching { processedFile?.delete() }
                        }
                    }
                }
            },
            onCancelUpload = {
                uploadJob?.cancel()
                uploadJob = null
                processingVideo = false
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
    val strings = LocalAppStrings.current
    val trackerScope = rememberCoroutineScope()
    var resolvedUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resolvingUrlIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var failedUrlIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isPlayerBuffering by remember { mutableStateOf(false) }
    var playerErrorReelId by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableStateOf(0) }
    var isPaused by remember { mutableStateOf(false) }
    var lastRecordedViewId by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(pageCount = { reels.size })
    val currentActiveReelId by rememberUpdatedState(reels.getOrNull(pagerState.currentPage)?.id)

    LaunchedEffect(requestedScrollReelId, reels) {
        val targetId = requestedScrollReelId ?: return@LaunchedEffect
        val targetIndex = reels.indexOfFirst { it.id == targetId }
        if (targetIndex >= 0) {
            pagerState.animateScrollToPage(targetIndex)
            onScrolledToRequestedReel()
        }
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(ReelsVideoCache.getDataSourceFactory(context))
            )
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
            }
    }
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isPlayerBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onRenderedFirstFrame() {
                isPlayerBuffering = false
            }

            override fun onPlayerError(error: PlaybackException) {
                isPlayerBuffering = false
                playerErrorReelId = currentActiveReelId
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    val activeReelForBehavior = reels.getOrNull(pagerState.currentPage)
    DisposableEffect(activeReelForBehavior?.id) {
        val watchedReel = activeReelForBehavior
        val startedAtMs = System.currentTimeMillis()
        onDispose {
            if (watchedReel != null) {
                val watchedMs = System.currentTimeMillis() - startedAtMs
                val durMs = exoPlayer.duration.takeIf { it > 0L }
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

    LaunchedEffect(pagerState.currentPage, reels, retryTrigger, wifiOnlyPreload) {
        val currentReel = reels.getOrNull(pagerState.currentPage)
        playerErrorReelId = null
        if (currentReel == null) {
            isPlayerBuffering = false
            exoPlayer.stop()
            return@LaunchedEffect
        }
        if (currentReel.id != lastRecordedViewId) {
            onViewRecorded(currentReel.id)
            lastRecordedViewId = currentReel.id
        }
        isPaused = false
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
            if (fetched != null) {
                resolvedUrls = resolvedUrls + (currentReel.id to fetched)
            } else {
                failedUrlIds = failedUrlIds + currentReel.id
            }
            fetched
        }
        if (url != null && (url.startsWith("file://") || InputSanitizer.isAllowedExternalHttpsUrl(url))) {
            isPlayerBuffering = true
            exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            isPlayerBuffering = false
            if (url != null) {
                failedUrlIds = failedUrlIds + currentReel.id
            }
            exoPlayer.stop()
        }

        val allowPreload = !wifiOnlyPreload || isWifiConnection(context)
        val nextReel = reels.getOrNull(pagerState.currentPage + 1)
        if (allowPreload && nextReel != null && resolvedUrls[nextReel.id] == null) {
            val nextUrl = repository.resolveReelPlayableUri(context, nextReel).getOrNull()
            if (nextUrl != null) {
                resolvedUrls = resolvedUrls + (nextReel.id to nextUrl)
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
                                isPaused = !isPaused
                                exoPlayer.playWhenReady = !isPaused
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
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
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

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 24.dp, top = 76.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = Teal,
                    shape = CircleShape,
                    border = BorderStroke(2.dp, Color.White),
                    modifier = Modifier
                        .size(48.dp)
                        .clickable {
                            if (isMine) {
                                onOpenCreatorPage()
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = resolvedOwnerHandle.removePrefix("@").take(1).uppercase().ifBlank { "I" },
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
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
                    icon = Icons.Filled.Visibility,
                    tint = Color.White,
                    label = ReelsEngagementPreferences.formatCompactCount(totalViews),
                    contentDescription = strings.reelsTotalViewsLabel,
                    modifier = Modifier.testTag("reels_views_indicator"),
                    onClick = { onShowViewsFeedback(totalViews) }
                )
                ReelActionButton(
                    icon = Icons.Filled.ChatBubbleOutline,
                    tint = Color.White,
                    label = ReelsEngagementPreferences.formatCompactCount(totalComments),
                    contentDescription = strings.commentsLabel,
                    modifier = Modifier.testTag("reels_comments_button"),
                    onClick = { onOpenComments(reel) }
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
                    icon = Icons.Filled.Download,
                    tint = Color.White,
                    label = strings.reelsDownloadBtn,
                    contentDescription = strings.reelsDownloadBtn,
                    modifier = Modifier.testTag("reels_download_button"),
                    onClick = { onDownloadReel(reel, resolvedUrls[reel.id]) }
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
                ReelActionButton(
                    icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    tint = Color.White,
                    label = if (isMuted) strings.muteLabel else strings.soundLabel,
                    contentDescription = if (isMuted) strings.muteLabel else strings.soundLabel,
                    modifier = Modifier.testTag("reels_mute_button"),
                    onClick = onToggleMute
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

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, end = 86.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = resolvedOwnerHandle,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    if (!isMine && reel.ownerUid.isNotBlank()) {
                        Surface(
                            color = if (isFollowingCreator) Color.White.copy(alpha = 0.2f) else Teal,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .clickable { onToggleFollow(reel.ownerUid) }
                                .testTag("reels_follow_button_${reel.id}")
                        ) {
                            Text(
                                text = if (isFollowingCreator) strings.reelsFollowingBtn else strings.reelsFollowBtn,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    val statusLabel = when (reel.status) {
                        "pending" -> strings.pendingLabel
                        "uploading" -> strings.uploadingProgressLabel
                        "rejected" -> strings.chatsRejectBtn
                        else -> strings.approvedLabel
                    }
                    Surface(
                        color = if (reel.status == "approved") Teal.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.18f),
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
                Text(
                    text = reel.caption.ifBlank { strings.originalAudioLabel },
                    color = Color.White,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(
                        text = "${strings.originalAudioLabel} • $totalViews ${strings.reelsViewsSuffix}",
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
