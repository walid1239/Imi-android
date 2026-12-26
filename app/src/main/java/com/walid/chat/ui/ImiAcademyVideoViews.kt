package com.walid.chat.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.ImiAcademyCatalog
import com.walid.chat.data.model.ImiReplayVideoRecord
import com.walid.chat.data.repository.AcademyUrlHelper
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
import com.walid.chat.data.repository.ImiAcademyLiveRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Vidéo tab displays exclusively owner-approved `live_replay` records.
 * Replays play inline inside the tapped card with an expandable fullscreen player.
 * NO upload button and NO manual URL input are permitted inside this tab.
 */
@Composable
internal fun AcademyVideoTabContent(
    catalog: ImiAcademyCatalog,
    replays: List<ImiReplayVideoRecord>,
    errorMessage: String?,
    onOpenTeacherPage: (String) -> Unit,
    onPlayReplay: (ImiReplayVideoRecord) -> Unit,
    liveRepo: ImiAcademyLiveRepository? = null
) {
    val language = LocalAppLanguage.current
    val ui = remember(language) { academyV2Strings(language) }

    var searchQuery by remember { mutableStateOf("") }
    var filterSubjectId by remember { mutableStateOf<String?>(null) }
    var filterLevelId by remember { mutableStateOf<String?>(null) }
    var filterTrackId by remember { mutableStateOf<String?>(null) }
    var filterOwnerUid by remember { mutableStateOf<String?>(null) }
    var activeReplayId by remember { mutableStateOf<String?>(null) }

    // Always enforce strict published live_replay filter
    val eligibleReplays = remember(replays) {
        ImiAcademyCatalogRepository.filterPublishedLiveReplays(replays)
    }

    val teachers = remember(eligibleReplays) {
        eligibleReplays
            .map { it.ownerUid to it.teacherName.ifBlank { it.ownerUid } }
            .distinctBy { it.first }
    }

    val tracksForSelectedLevel = remember(catalog, filterLevelId) {
        filterLevelId?.let { ImiAcademyCatalogRepository.tracksForLevel(catalog, it) }.orEmpty()
    }

    val filtered = remember(eligibleReplays, searchQuery, filterSubjectId, filterLevelId, filterTrackId, filterOwnerUid) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        eligibleReplays.filter { r ->
            (filterSubjectId == null || r.subjectId.equals(filterSubjectId, ignoreCase = true)) &&
                (filterLevelId == null || r.levelId.equals(filterLevelId, ignoreCase = true)) &&
                (filterTrackId == null || r.trackId.equals(filterTrackId, ignoreCase = true)) &&
                (filterOwnerUid == null || r.ownerUid == filterOwnerUid) &&
                (q.isEmpty() ||
                    r.title.lowercase(Locale.ROOT).contains(q) ||
                    r.teacherName.lowercase(Locale.ROOT).contains(q) ||
                    r.subjectId.lowercase(Locale.ROOT).contains(q) ||
                    r.levelId.lowercase(Locale.ROOT).contains(q))
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("academy_video_tab_content"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "video_note") {
            AcademyNoticeCard(message = ui.videoNoUploadNote, tint = Blue)
        }
        if (errorMessage != null) {
            item(key = "video_err") { AcademyErrorCard(message = errorMessage) }
        }
        item(key = "video_search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text(ui.videoSearchHint, fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_search_input")
            )
        }

        // Subject filters
        item(key = "video_subject_filters") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = filterSubjectId == null,
                    onClick = { filterSubjectId = null },
                    label = { Text(ui.videoFilterAll, fontSize = 12.sp) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
                catalog.subjects.forEach { subj ->
                    FilterChip(
                        selected = filterSubjectId == subj.id,
                        onClick = { filterSubjectId = if (filterSubjectId == subj.id) null else subj.id },
                        label = { Text(subj.id, fontSize = 12.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        // Level filters
        item(key = "video_level_filters") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = filterLevelId == null,
                    onClick = {
                        filterLevelId = null
                        filterTrackId = null
                    },
                    label = { Text(ui.videoFilterAll, fontSize = 11.sp) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
                catalog.levels.forEach { lvl ->
                    FilterChip(
                        selected = filterLevelId == lvl.id,
                        onClick = {
                            filterLevelId = if (filterLevelId == lvl.id) null else lvl.id
                            filterTrackId = null
                        },
                        label = { Text(lvl.id, fontSize = 11.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }
        }

        // Track filters (shown when level has > 1 track)
        if (tracksForSelectedLevel.size > 1) {
            item(key = "video_track_filters") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tracksForSelectedLevel.forEach { tr ->
                        FilterChip(
                            selected = filterTrackId == tr.id,
                            onClick = { filterTrackId = if (filterTrackId == tr.id) null else tr.id },
                            label = { Text(tr.id, fontSize = 11.sp) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
            }
        }

        // Teacher filter (when published replays come from multiple teachers)
        if (teachers.size > 1) {
            item(key = "video_teacher_filters") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = filterOwnerUid == null,
                        onClick = { filterOwnerUid = null },
                        label = { Text(ui.videoFilterAll, fontSize = 11.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                    teachers.forEach { (uid, name) ->
                        FilterChip(
                            selected = filterOwnerUid == uid,
                            onClick = { filterOwnerUid = if (filterOwnerUid == uid) null else uid },
                            label = { Text(name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "video_empty") {
                AcademyEmptyCard(
                    title = ui.videoEmpty,
                    subtitle = ui.videoNoUploadNote,
                    testTag = "academy_video_empty"
                )
            }
        } else {
            items(filtered, key = { it.id }) { replay ->
                ReplayVideoCard(
                    replay = replay,
                    ui = ui,
                    isPlayingInline = activeReplayId == replay.id,
                    liveRepo = liveRepo,
                    onTeacherClick = { onOpenTeacherPage(replay.ownerUid) },
                    onPlayClick = {
                        if (activeReplayId != replay.id) {
                            activeReplayId = replay.id
                            onPlayReplay(replay)
                        }
                    },
                    onStopInline = {
                        if (activeReplayId == replay.id) activeReplayId = null
                    }
                )
            }
        }
    }
}

@Composable
internal fun ReplayVideoCard(
    replay: ImiReplayVideoRecord,
    ui: AcademyV2Strings,
    onTeacherClick: () -> Unit,
    onPlayClick: () -> Unit,
    isPlayingInline: Boolean = false,
    liveRepo: ImiAcademyLiveRepository? = null,
    onStopInline: () -> Unit = {},
    trailingAction: (@Composable () -> Unit)? = null
) {
    val dateText = remember(replay.publishedAtMillis) {
        if (replay.publishedAtMillis > 0L) {
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(replay.publishedAtMillis))
        } else {
            ""
        }
    }

    val metaParts = remember(replay, ui, dateText) {
        buildList {
            if (replay.subjectId.isNotBlank()) add(replay.subjectId)
            if (replay.levelId.isNotBlank()) add(replay.levelId)
            if (replay.trackId.isNotBlank()) add(replay.trackId)
            if (replay.durationSec > 0) add("${replay.durationSec}${ui.videoDurationSecSuffix}")
            if (dateText.isNotBlank()) add(dateText)
        }.joinToString(" • ")
    }

    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (isPlayingInline) Teal.copy(alpha = 0.6f) else DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_replay_card_${replay.id}")
    ) {
        if (isPlayingInline) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InlineReplayPlayer(
                    replay = replay,
                    metaSubtitle = listOf(replay.teacherName, metaParts, "${replay.viewsCount} ${ui.liveViewersSuffix}")
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    ui = ui,
                    liveRepo = liveRepo,
                    onClose = onStopInline
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            replay.title,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = replay.teacherName.ifBlank { replay.ownerUid },
                            color = Blue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable(onClick = onTeacherClick)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (metaParts.isNotBlank()) {
                                Text(
                                    metaParts,
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.testTag("video_views_count_${replay.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Visibility,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${replay.viewsCount} ${ui.liveViewersSuffix}",
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    trailingAction?.invoke()
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onPlayClick)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 104.dp, height = 76.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Blue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!replay.thumbnailUrl.isNullOrBlank() && InputSanitizer.isAllowedExternalHttpsUrl(replay.thumbnailUrl)) {
                        AsyncImage(
                            model = replay.thumbnailUrl,
                            contentDescription = replay.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            Icons.Filled.VideoLibrary,
                            contentDescription = null,
                            tint = Blue.copy(alpha = 0.65f),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = ui.videoPlayBtn,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        replay.title,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = replay.teacherName.ifBlank { replay.ownerUid },
                        color = Blue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable(onClick = onTeacherClick)
                    )
                    if (metaParts.isNotBlank()) {
                        Text(metaParts, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.testTag("video_views_count_${replay.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Visibility,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${replay.viewsCount} ${ui.liveViewersSuffix}",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onPlayClick,
                            colors = ButtonDefaults.buttonColors(containerColor = Teal),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("video_play_btn_${replay.id}")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(ui.videoPlayBtn, color = Color.White, fontSize = 12.sp)
                        }
                        trailingAction?.invoke()
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun InlineReplayPlayer(
    replay: ImiReplayVideoRecord,
    metaSubtitle: String,
    ui: AcademyV2Strings,
    liveRepo: ImiAcademyLiveRepository?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val mediaUrl = replay.mediaUrl
    val isPlayable = remember(mediaUrl) { AcademyUrlHelper.isPlayableInAppMediaUrl(mediaUrl) }
    val isSparkChunkedReplay = remember(mediaUrl) { mediaUrl.trim().startsWith("imi://firestore/replays/") }

    var resolvedPlayableUrl by remember(mediaUrl) {
        mutableStateOf(if (isSparkChunkedReplay) null else mediaUrl)
    }
    var playbackError by remember(mediaUrl) { mutableStateOf<String?>(null) }
    var isFullscreen by remember(replay.id) { mutableStateOf(false) }

    val expandLabel = when (language.code) {
        "ar" -> "تكبير الفيديو"
        "fr" -> "Plein écran"
        else -> "Fullscreen"
    }
    val shrinkLabel = when (language.code) {
        "ar" -> "تصغير الفيديو"
        "fr" -> "Quitter le plein écran"
        else -> "Exit fullscreen"
    }

    if (isPlayable && isSparkChunkedReplay && resolvedPlayableUrl == null && playbackError == null) {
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
    val exoPlayer = remember(targetPlayable) {
        if (targetPlayable != null && isPlayable) {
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
        } else {
            null
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer?.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
            .testTag("video_inline_player_${replay.id}"),
        contentAlignment = Alignment.Center
    ) {
        when {
            !isPlayable || playbackError != null -> {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.LiveTv, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
                    Text(
                        text = playbackError ?: ui.openLinkError,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp
                    )
                }
            }

            exoPlayer == null -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), color = Teal, strokeWidth = 2.5.dp)
                    Text(ui.liveConnectingLabel, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                }
            }

            !isFullscreen -> {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                            controllerShowTimeoutMs = 3000
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShowPreviousButton(false)
                            setShowNextButton(false)
                            setShowShuffleButton(false)
                            setShowSubtitleButton(false)
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view ->
                        if (view.player !== exoPlayer) view.player = exoPlayer
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Top-end overlay controls (Expand / Fullscreen + Close)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black.copy(alpha = 0.55f)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (exoPlayer != null && playbackError == null) {
                IconButton(
                    onClick = { isFullscreen = true },
                    modifier = Modifier.testTag("video_fullscreen_btn_${replay.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Fullscreen,
                        contentDescription = expandLabel,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("video_inline_close_btn_${replay.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = ui.closeLabel,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }

    if (isFullscreen && exoPlayer != null) {
        Dialog(
            onDismissRequest = { isFullscreen = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            BackHandler { isFullscreen = false }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .testTag("video_fullscreen_overlay_${replay.id}")
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                            controllerShowTimeoutMs = 3000
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShowPreviousButton(false)
                            setShowNextButton(false)
                            setShowShuffleButton(false)
                            setShowSubtitleButton(false)
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view ->
                        if (view.player !== exoPlayer) view.player = exoPlayer
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = replay.title,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (metaSubtitle.isNotBlank()) {
                            Text(
                                text = metaSubtitle,
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = { isFullscreen = false },
                        modifier = Modifier.testTag("video_fullscreen_exit_btn_${replay.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FullscreenExit,
                            contentDescription = shrinkLabel,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}
