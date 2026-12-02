package com.walid.chat.ui

import android.net.Uri
import android.view.ViewGroup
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
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.Visibility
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.ReelComment
import com.walid.chat.core.ReelsCreatorPreferences
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.ReelItem
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.Teal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
internal fun ReelsScreen(repository: SocialAcademyRepository) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val currentUid = repository.currentUid().orEmpty()

    var loading by remember { mutableStateOf(true) }
    var uploading by remember { mutableStateOf(false) }
    var captionDraft by remember { mutableStateOf("") }
    var showUploadDialog by remember { mutableStateOf(false) }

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
    var commentsMap by remember { mutableStateOf<Map<String, List<ReelComment>>>(emptyMap()) }
    var likedIds by remember(currentUid) {
        mutableStateOf(ReelsEngagementPreferences.getLikedReelIds(context, currentUid))
    }
    var newCommentText by remember { mutableStateOf("") }
    var lastRecordedViewId by remember { mutableStateOf<String?>(null) }
    var showDoubleTapHeart by remember { mutableStateOf(false) }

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
    var resolvedUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resolvingUrlIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var failedUrlIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isPlayerBuffering by remember { mutableStateOf(false) }
    var playerErrorReelId by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableStateOf(0) }
    var isMuted by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var activeCommentsReel by remember { mutableStateOf<ReelItem?>(null) }

    var isAdmin by remember { mutableStateOf(false) }
    var moderatingId by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(pageCount = { reels.size })
    val currentActiveReelId by rememberUpdatedState(reels.getOrNull(pagerState.currentPage)?.id)

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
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
                .onSuccess { reels = it }
                .onFailure { err ->
                    error = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لتحميل مقاطع Reels.")
                }
            loading = false
        }
    }

    LaunchedEffect(reels, currentUid) {
        likedIds = ReelsEngagementPreferences.getLikedReelIds(context, currentUid)
        if (reels.isNotEmpty()) {
            viewsMap = reels.associate { it.id to ReelsEngagementPreferences.getExtraViews(context, it.id) }
            commentsMap = reels.associate { it.id to ReelsEngagementPreferences.getComments(context, it.id) }
        }
    }

    LaunchedEffect(repository) {
        val admin = repository.loadUserProfile().getOrNull()?.role == "admin"
        isAdmin = admin
        reload(adminOverride = admin)
    }

    LaunchedEffect(pagerState.currentPage, reels, retryTrigger) {
        val currentReel = reels.getOrNull(pagerState.currentPage)
        playerErrorReelId = null
        if (currentReel == null) {
            isPlayerBuffering = false
            exoPlayer.stop()
            return@LaunchedEffect
        }
        if (currentReel.id != lastRecordedViewId) {
            val updatedViews = ReelsEngagementPreferences.recordView(context, currentReel.id)
            viewsMap = viewsMap + (currentReel.id to updatedViews)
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
                repository.getStorageDownloadUrl(currentReel.mediaPath).getOrNull()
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
        if (url != null && InputSanitizer.isAllowedExternalHttpsUrl(url)) {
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

        val nextReel = reels.getOrNull(pagerState.currentPage + 1)
        if (nextReel != null && resolvedUrls[nextReel.id] == null) {
            val nextUrl = repository.getStorageDownloadUrl(nextReel.mediaPath).getOrNull()
            if (nextUrl != null) {
                resolvedUrls = resolvedUrls + (nextReel.id to nextUrl)
            }
        }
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
                                Text("إعادة المحاولة", color = Color.White)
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
                        if (!hasCreatorPage) {
                            Text(
                                text = "سيُطلب منك إنشاء صفحتك في Reels في الخطوة الأولى قبل النشر.",
                                color = Teal,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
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
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("reels_vertical_pager")
                ) { page ->
                    val reel = reels[page]
                    val isActivePage = pagerState.currentPage == page
                    val isMine = reel.ownerUid == currentUid
                    val isLiked = reel.id in likedIds
                    val likeCount = reel.likesCount + if (isLiked) 1 else 0
                    val totalViews = reel.viewsCount + (viewsMap[reel.id] ?: 0)
                    val reelComments = commentsMap[reel.id].orEmpty()
                    val totalComments = reel.commentsCount + reelComments.size
                    val resolvedOwnerHandle = remember(reel.ownerUid, creatorHandle) {
                        ReelsCreatorPreferences.getCreatorHandle(context, reel.ownerUid)
                            .ifBlank { "@${reel.ownerUid.take(8).ifBlank { "imi_user" }}" }
                    }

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
                                    onDoubleTap = {
                                        if (reel.id !in likedIds) {
                                            likedIds = ReelsEngagementPreferences.toggleLike(context, currentUid, reel.id)
                                        }
                                        showDoubleTapHeart = true
                                    }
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
                                        contentDescription = "متابعة التشغيل",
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

                        // Top & bottom gradient scrims for legible TikTok overlay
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

                        // TikTok-style side interaction rail
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 12.dp, bottom = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                color = Teal,
                                shape = CircleShape,
                                border = BorderStroke(2.dp, Color.White),
                                modifier = Modifier
                                    .size(48.dp)
                                    .clickable {
                                        if (isMine) {
                                            if (hasCreatorPage) {
                                                showMyPageDialog = true
                                            } else {
                                                openCreatorPageEditor(false, false)
                                            }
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
                                contentDescription = "إعجاب بالمقطع",
                                modifier = Modifier.testTag("reels_like_button"),
                                onClick = {
                                    likedIds = ReelsEngagementPreferences.toggleLike(context, currentUid, reel.id)
                                }
                            )
                            ReelActionButton(
                                icon = Icons.Filled.Visibility,
                                tint = Color.White,
                                label = ReelsEngagementPreferences.formatCompactCount(totalViews),
                                contentDescription = "عدد المشاهدات",
                                modifier = Modifier.testTag("reels_views_indicator"),
                                onClick = {
                                    feedbackError = false
                                    feedback = "سجّل هذا المقطع ${totalViews} مشاهدة"
                                }
                            )
                            ReelActionButton(
                                icon = Icons.Filled.ChatBubbleOutline,
                                tint = Color.White,
                                label = ReelsEngagementPreferences.formatCompactCount(totalComments),
                                contentDescription = "التعليقات",
                                modifier = Modifier.testTag("reels_comments_button"),
                                onClick = { activeCommentsReel = reel }
                            )
                            ReelActionButton(
                                icon = Icons.Filled.Share,
                                tint = Color.White,
                                label = strings.share,
                                contentDescription = strings.share,
                                modifier = Modifier.testTag("reels_share_button"),
                                onClick = {
                                    if (!SafeIntentHelper.sharePlainText(
                                            context = context,
                                            text = "شاهد هذا المقطع على تطبيق IMI: ${reel.caption.ifBlank { "فيديو إبداعي" }}",
                                            chooserTitle = "مشاركة المقطع"
                                        )
                                    ) {
                                        feedbackError = true
                                        feedback = "لا يوجد تطبيق مشاركة متاح على هذا الجهاز."
                                    }
                                }
                            )
                            ReelActionButton(
                                icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                tint = Color.White,
                                label = if (isMuted) strings.muteLabel else strings.soundLabel,
                                contentDescription = if (isMuted) strings.muteLabel else strings.soundLabel,
                                modifier = Modifier.testTag("reels_mute_button"),
                                onClick = { isMuted = !isMuted }
                            )
                            if (isMine) {
                                ReelActionButton(
                                    icon = Icons.Filled.DeleteOutline,
                                    tint = ErrorColor,
                                    label = strings.delete,
                                    contentDescription = "حذف المقطع",
                                    modifier = Modifier.testTag("reels_delete_button"),
                                    onClick = {
                                        scope.launch {
                                            repository.deleteOwnReel(reel.id)
                                                .onSuccess {
                                                    feedbackError = false
                                                    feedback = "تم حذف المقطع بنجاح."
                                                    reload()
                                                }
                                                .onFailure { err ->
                                                    feedbackError = true
                                                    feedback = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لحذف المقطع.")
                                                }
                                        }
                                    }
                                )
                            }
                        }

                        // TikTok-style bottom caption & status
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
                                val statusLabel = when (reel.status) {
                                    "pending" -> strings.pendingLabel
                                    "uploading" -> "جاري الرفع"
                                    "rejected" -> "مرفوض"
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
                                text = reel.caption.ifBlank { "مقطع فيديو قصير على مجتمع IMI" },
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
                                    text = "${strings.originalAudioLabel} • $totalViews مشاهدة",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp
                                )
                            }
                            if (isAdmin && reel.status == "pending") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        enabled = moderatingId != reel.id,
                                        onClick = {
                                            moderatingId = reel.id
                                            scope.launch {
                                                repository.reviewReel(reel.id, approved = true)
                                                    .onSuccess { reload() }
                                                    .onFailure { err ->
                                                        feedbackError = true
                                                        feedback = ServerErrorMapper.toArabicMessage(err, "تعذر اعتماد المقطع حالياً.")
                                                    }
                                                moderatingId = null
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = SuccessColor),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("اعتماد", fontSize = 12.sp)
                                    }
                                    Button(
                                        enabled = moderatingId != reel.id,
                                        onClick = {
                                            moderatingId = reel.id
                                            scope.launch {
                                                repository.reviewReel(reel.id, approved = false)
                                                    .onSuccess { reload() }
                                                    .onFailure { err ->
                                                        feedbackError = true
                                                        feedback = ServerErrorMapper.toArabicMessage(err, "تعذر رفض المقطع حالياً.")
                                                    }
                                                moderatingId = null
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("رفض", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top TikTok-style header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.50f),
                    shape = RoundedCornerShape(24.dp),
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
                        Icon(Icons.Filled.Add, contentDescription = "نشر مقطع جديد", tint = Teal, modifier = Modifier.size(18.dp))
                        Text("نشر", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.50f),
                    shape = RoundedCornerShape(24.dp),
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
                            contentDescription = "صفحتي في Reels",
                            tint = if (hasCreatorPage) Teal else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (hasCreatorPage) "صفحتي" else "إنشاء صفحة",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
            Text(
                text = strings.reelsForYou,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
            IconButton(
                onClick = { reload() },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("reels_refresh_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "تحديث Reels", tint = Color.White)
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
                    creatorPageError = "يرجى كتابة اسم صفحة لا يقل عن 3 أحرف."
                    return@CreateOrEditCreatorPageDialog
                }
                val cleanBio = creatorBioInput.trim().take(160)
                ReelsCreatorPreferences.saveCreatorPage(context, currentUid, normalized, cleanBio)
                hasCreatorPage = true
                creatorHandle = normalized
                creatorBio = cleanBio
                showCreatePageDialog = false
                feedbackError = false
                feedback = if (isEditingCreatorPage) {
                    "تم تحديث بيانات صفحتك ($normalized) بنجاح."
                } else {
                    "تم إنشاء صفحتك ($normalized) في Reels بنجاح."
                }
                if (openUploadAfterPageCreation) {
                    openUploadAfterPageCreation = false
                    showUploadDialog = true
                }
            }
        )
    }

    if (showMyPageDialog) {
        val myReels = reels.filter { it.ownerUid == currentUid }
        val myTotalViews = myReels.sumOf { it.viewsCount + (viewsMap[it.id] ?: 0) }
        val myTotalLikes = myReels.sumOf { it.likesCount + if (it.id in likedIds) 1 else 0 }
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
            }
        )
    }

    if (showUploadDialog) {
        ReelsUploadDialog(
            creatorHandle = creatorHandle,
            captionDraft = captionDraft,
            onCaptionChange = { captionDraft = it },
            uploading = uploading,
            onEditCreatorPage = {
                showUploadDialog = false
                openCreatorPageEditor(true, true)
            },
            onPickVideo = {
                showUploadDialog = false
                feedbackError = true
                feedback = "رفع مقاطع Reels غير متاح حالياً."
            },
            onDismiss = { showUploadDialog = false }
        )
    }

    activeCommentsReel?.let { reel ->
        val commentsForReel = commentsMap[reel.id].orEmpty()
        val totalViewsForReel = reel.viewsCount + (viewsMap[reel.id] ?: 0)
        ReelsCommentsDialog(
            reel = reel,
            comments = commentsForReel,
            totalViews = totalViewsForReel,
            commentDraft = newCommentText,
            onCommentDraftChange = { newCommentText = it },
            onSendComment = {
                val activeHandle = creatorHandle.ifBlank {
                    "@" + currentUid.take(6).ifBlank { "imi_user" }
                }
                val updated = ReelsEngagementPreferences.addComment(
                    context = context,
                    reelId = reel.id,
                    authorHandle = activeHandle,
                    authorUid = currentUid,
                    text = newCommentText
                )
                commentsMap = commentsMap + (reel.id to updated)
                newCommentText = ""
            },
            onDismiss = { activeCommentsReel = null }
        )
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
                    "جاري جلب الفيديو من السحابة..."
                } else {
                    "جاري تحميل الفيديو..."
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
                text = "تعذر تحميل الفيديو من السحابة",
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
                Text("إعادة المحاولة", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}
