package com.walid.chat.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.ActiveChatTracker
import com.walid.chat.core.ChatDateUtils
import com.walid.chat.core.ChatOutboxManager
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.LocalMessagePreferences
import com.walid.chat.core.LocationShareHelper
import com.walid.chat.core.MediaKind
import com.walid.chat.core.MediaUploadManager
import com.walid.chat.core.MediaUploadUiState
import com.walid.chat.core.MediaValidationError
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.OutboxSyncWorker
import com.walid.chat.core.PickedMediaMetadata
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.ConversationSignals
import com.walid.chat.data.model.FriendItem
import com.walid.chat.data.repository.FirebaseChatRepository
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Background
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import com.walid.chat.webrtc.CallKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
internal fun ChatRoomScreen(
    chat: Chat,
    currentUid: String,
    chatRepository: FirebaseChatRepository,
    socialRepository: SocialAcademyRepository,
    friends: List<FriendItem>,
    onBack: () -> Unit,
    onStartWebRtcCall: ((conversationId: String, calleeUid: String, peerName: String, kind: CallKind) -> Unit)? = null
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val outboxManager = remember { ChatOutboxManager.getInstance(context) }
    val isOnline by remember(context) { NetworkMonitor.observeOnline(context) }
        .collectAsStateWithLifecycle(initialValue = true)

    val messagesState by remember(chat.id) { chatRepository.observeMessages(chat.id) }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val signals by remember(chat.id, chat.otherUid) {
        chatRepository.observeConversationSignals(chat.id, chat.otherUid)
    }.collectAsStateWithLifecycle(initialValue = ConversationSignals())
    val outboxItems by outboxManager.itemsFlow.collectAsStateWithLifecycle()

    var hiddenMessageIds by remember(chat.id, currentUid) {
        mutableStateOf(LocalMessagePreferences.getHiddenMessageIds(context, currentUid))
    }

    val serverMessages = messagesState.getOrDefault(emptyList())
    var olderMessages by remember(chat.id) { mutableStateOf<List<ChatMessage>>(emptyList()) }

    val allMessages = remember(serverMessages, olderMessages, outboxItems, hiddenMessageIds, chat.id) {
        val serverCombined = (olderMessages + serverMessages)
            .filter { it.id !in hiddenMessageIds && (it.clientMessageId == null || it.clientMessageId !in hiddenMessageIds) }

        val serverClientIds = serverCombined.mapNotNull { it.clientMessageId }.toSet()

        val pendingFromOutbox = outboxItems
            .filter {
                it.chatId == chat.id &&
                    it.senderUid == currentUid &&
                    it.clientMessageId !in serverClientIds &&
                    it.clientMessageId !in hiddenMessageIds
            }
            .map { it.toChatMessage() }

        (serverCombined + pendingFromOutbox).distinctBy { it.clientMessageId ?: it.id }
    }

    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var lastTypingSentMs by remember { mutableLongStateOf(0L) }
    var mediaUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showAddMemberDialog by remember { mutableStateOf(false) }
    var showGroupInfoDialog by remember { mutableStateOf(false) }
    var activeVideoUrl by remember { mutableStateOf<String?>(null) }
    var activeVideoTitle by remember { mutableStateOf<String?>(null) }
    var pendingCallMode by remember { mutableStateOf<String?>(null) }

    var pickedChatMedia by remember { mutableStateOf<PickedMediaMetadata?>(null) }
    var chatMediaUploadState by remember { mutableStateOf<MediaUploadUiState>(MediaUploadUiState.Idle) }
    var showMediaPreviewDialog by remember { mutableStateOf(false) }

    var replyingTo by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessageForAction by remember { mutableStateOf<ChatMessage?>(null) }

    val lastSeenFormatter = remember(language) { SimpleDateFormat("HH:mm", Locale.forLanguageTag(language.code)) }
    val listState = rememberLazyListState()

    var playingAudioId by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val chatMediaPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            chatMediaUploadState = MediaUploadUiState.Validating
            showMediaPreviewDialog = true
            val resolvedMime = context.contentResolver.getType(uri)?.lowercase(Locale.US).orEmpty()
            val guessedKind = if (resolvedMime.startsWith("video/") ||
                uri.toString().lowercase(Locale.US).let { u ->
                    u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mov") || u.endsWith(".3gp")
                }
            ) {
                MediaKind.VIDEO
            } else {
                MediaKind.IMAGE
            }
            MediaUploadManager.inspectUri(context, uri, guessedKind)
                .onSuccess { meta ->
                    pickedChatMedia = meta
                    val validationErr = MediaUploadManager.validateMetadata(
                        metadata = meta,
                        expectedKind = meta.kind,
                        isOnline = isOnline
                    )
                    chatMediaUploadState = if (validationErr != null) {
                        MediaUploadUiState.Error(
                            metadata = meta,
                            error = validationErr,
                            message = MediaUploadManager.errorMessage(validationErr, meta.kind, strings)
                        )
                    } else {
                        MediaUploadUiState.BlockedBySpark(meta, strings.sparkMediaBlockerBody)
                    }
                }
                .onFailure {
                    pickedChatMedia = null
                    chatMediaUploadState = MediaUploadUiState.Error(
                        metadata = null,
                        error = MediaValidationError.UNREADABLE_URI,
                        message = strings.mediaErrorUnreadable
                    )
                }
        }
    }

    DisposableEffect(chat.id) {
        ActiveChatTracker.setActiveChat(chat.id)
        onDispose {
            ActiveChatTracker.setActiveChat(null)
            runCatching {
                scope.launch { chatRepository.setTyping(chat.id, false) }
            }
            runCatching {
                scope.launch { chatRepository.updatePresence(chat.id, false) }
            }
            runCatching { mediaPlayer?.release() }
        }
    }

    LaunchedEffect(chat.id) {
        chatRepository.updatePresence(chat.id, true)
        while (true) {
            delay(35_000L)
            chatRepository.updatePresence(chat.id, true)
        }
    }

    LaunchedEffect(allMessages) {
        val lastIncoming = allMessages.lastOrNull { it.senderUid != currentUid }
        if (lastIncoming != null) {
            chatRepository.markMessageDelivered(chat.id, lastIncoming.id)
            chatRepository.markConversationRead(chat.id, lastIncoming.id)
        }
        val newHttpsPaths = allMessages
            .mapNotNull { it.mediaPath }
            .distinct()
            .filter { path -> path !in mediaUrls && InputSanitizer.isAllowedExternalHttpsUrl(path) }
        if (newHttpsPaths.isNotEmpty()) {
            mediaUrls = mediaUrls + newHttpsPaths.associateWith { it }
        }
    }

    LaunchedEffect(allMessages.size) {
        if (allMessages.isNotEmpty()) {
            val lastIndex = allMessages.size - 1
            val isNearBottom = listState.firstVisibleItemIndex >= (allMessages.size - 4).coerceAtLeast(0)
            if (isNearBottom) {
                listState.animateScrollToItem(lastIndex)
            }
        }
    }

    val isScrolledUp by remember {
        derivedStateOf {
            if (allMessages.isEmpty()) false
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible < allMessages.size - 2
            }
        }
    }

    fun executeSendMessage(textToSend: String) {
        val clean = textToSend.trim()
        if (clean.isEmpty()) return

        val quote = replyingTo
        replyingTo = null
        draft = ""

        val outboxItem = outboxManager.enqueue(
            chatId = chat.id,
            senderUid = currentUid,
            text = clean,
            replyToId = quote?.id,
            replyToText = quote?.text?.take(120),
            replyToSender = if (quote?.senderUid == currentUid) strings.notifMeName else chat.title
        )

        if (!NetworkMonitor.isOnline(context)) {
            OutboxSyncWorker.enqueueSync(context)
            return
        }

        scope.launch {
            chatRepository.setTyping(chat.id, false)
            val result = chatRepository.sendMessageWithClientTracking(
                chatId = chat.id,
                text = clean,
                clientMessageId = outboxItem.clientMessageId,
                replyToId = outboxItem.replyToId,
                replyToText = outboxItem.replyToText,
                replyToSender = outboxItem.replyToSender
            )
            if (result.isSuccess) {
                outboxManager.remove(outboxItem.clientMessageId)
            } else {
                outboxManager.markFailed(outboxItem.clientMessageId)
                OutboxSyncWorker.enqueueSync(context)
            }
        }
    }

    fun sendCurrentLocation() {
        if (sending) return
        sending = true
        errorMsg = null
        scope.launch {
            val loc = LocationShareHelper.getCurrentCoarseLocation(context)
            if (loc == null) {
                errorMsg = strings.chatRoomLocationUnavailable
                sending = false
            } else {
                val payload = LocationShareHelper.formatLocationMessage(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    label = strings.sendLocation
                )
                executeSendMessage(payload)
                sending = false
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) sendCurrentLocation()
        else errorMsg = strings.chatRoomLocationPermission
    }

    fun toggleAudioPlayback(msgId: String, downloadedUrl: String) {
        if (playingAudioId == msgId) {
            runCatching { mediaPlayer?.stop(); mediaPlayer?.release() }
            mediaPlayer = null
            playingAudioId = null
            return
        }
        if (!InputSanitizer.isAllowedExternalHttpsUrl(downloadedUrl)) {
            errorMsg = strings.mediaErrorUnreadable
            return
        }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        val mp = MediaPlayer()
        runCatching {
            mp.setDataSource(downloadedUrl)
            mp.setOnPreparedListener { it.start() }
            mp.setOnCompletionListener {
                playingAudioId = null
                runCatching { it.release() }
                mediaPlayer = null
            }
            mp.setOnErrorListener { player, _, _ ->
                playingAudioId = null
                runCatching { player.release() }
                mediaPlayer = null
                errorMsg = strings.mediaErrorUnreadable
                true
            }
            mp.prepareAsync()
        }.onSuccess {
            mediaPlayer = mp
            playingAudioId = msgId
        }.onFailure {
            runCatching { mp.release() }
            playingAudioId = null
            errorMsg = strings.mediaErrorUnreadable
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
    ) {
        ChatRoomTopBar(
            chat = chat,
            currentUid = currentUid,
            signals = signals,
            lastSeenFormatter = lastSeenFormatter,
            onBack = onBack,
            onAudioCall = {
                val peerUid = chat.otherUid
                if (onStartWebRtcCall != null && !peerUid.isNullOrBlank()) {
                    onStartWebRtcCall(chat.id, peerUid, chat.title, CallKind.AUDIO)
                } else {
                    pendingCallMode = "audio"
                }
            },
            onVideoCall = {
                val peerUid = chat.otherUid
                if (onStartWebRtcCall != null && !peerUid.isNullOrBlank()) {
                    onStartWebRtcCall(chat.id, peerUid, chat.title, CallKind.VIDEO)
                } else {
                    pendingCallMode = "video"
                }
            },
            onAddMember = { showAddMemberDialog = true },
            onOpenGroupInfo = { showGroupInfoDialog = true },
            onBlockUser = { targetUid ->
                scope.launch {
                    socialRepository.blockUser(targetUid)
                        .onSuccess { onBack() }
                        .onFailure { err ->
                            errorMsg = ServerErrorMapper.toLocalizedMessage(err, language, strings.offlineBanner)
                        }
                }
            }
        )

        ChatRoomStatusBanners(
            isOffline = messagesState.isFailure,
            errorMsg = errorMsg
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Teal.copy(alpha = 0.04f))
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (allMessages.isNotEmpty()) {
                    item {
                        TextButton(
                            onClick = {
                                val oldest = allMessages.first()
                                scope.launch {
                                    chatRepository.loadOlderMessages(chat.id, oldest)
                                        .onSuccess { older -> olderMessages = (older + olderMessages).distinctBy { it.id } }
                                        .onFailure {
                                            errorMsg = ServerErrorMapper.toLocalizedMessage(
                                                it,
                                                language,
                                                strings.offlineBanner
                                            )
                                        }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(strings.refreshBtn, color = Blue, fontSize = 12.sp)
                        }
                    }
                }

                itemsIndexed(allMessages, key = { _, it -> it.clientMessageId ?: it.id }) { index, msg ->
                    val isMine = msg.senderUid == currentUid
                    val msgTime = msg.createdAt?.toDate()?.time ?: Long.MAX_VALUE
                    val isRead = isMine && (signals.otherReadAtMillis ?: 0L) >= msgTime
                    val isDelivered = isMine && (signals.otherDeliveredAtMillis ?: 0L) >= msgTime
                    val downloadedUrl = msg.mediaPath?.let { mediaUrls[it] }
                    val locationPayload = remember(msg.text) { LocationShareHelper.parseLocationMessage(msg.text) }

                    val prevMsg = if (index > 0) allMessages[index - 1] else null
                    val currentMsgTime = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                    val prevMsgTime = prevMsg?.createdAt?.toDate()?.time ?: 0L
                    val currentDividerLabel = ChatDateUtils.getDateDividerLabel(currentMsgTime, strings)
                    val prevDividerLabel = ChatDateUtils.getDateDividerLabel(prevMsgTime, strings)
                    val showDateDivider = index == 0 || currentDividerLabel != prevDividerLabel

                    if (showDateDivider) {
                        ChatDateDivider(label = currentDividerLabel)
                    }

                    ChatMessageBubble(
                        msg = msg,
                        isMine = isMine,
                        isConsecutive = ChatDateUtils.isConsecutive(prevMsg, msg),
                        isRead = isRead,
                        isDelivered = isDelivered,
                        downloadedUrl = downloadedUrl,
                        locationPayload = locationPayload,
                        isPlayingAudio = playingAudioId == msg.id,
                        onLongClick = { selectedMessageForAction = msg },
                        onToggleAudio = { url -> toggleAudioPlayback(msg.id, url) },
                        onPlayVideo = { title, url ->
                            activeVideoTitle = title
                            activeVideoUrl = url
                        },
                        onOpenLocation = { mapsUrl ->
                            if (!SafeIntentHelper.openExternalHttpsUrl(context, mapsUrl)) {
                                errorMsg = strings.chatRoomLocationUnavailable
                            }
                        },
                        onRetryFailed = {
                            if (msg.senderUid == currentUid) {
                                outboxManager.retry(msg.id)
                                OutboxSyncWorker.enqueueSync(context)
                            }
                        }
                    )
                }
            }

            if (isScrolledUp) {
                FloatingActionButton(
                    onClick = {
                        scope.launch {
                            if (allMessages.isNotEmpty()) {
                                listState.animateScrollToItem(allMessages.size - 1)
                            }
                        }
                    },
                    containerColor = Teal,
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 12.dp)
                        .size(48.dp)
                        .testTag("chat_scroll_bottom_fab")
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = strings.nextBtn,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        ChatMessageComposer(
            chatTitle = chat.title,
            currentUid = currentUid,
            draft = draft,
            sending = sending,
            replyingTo = replyingTo,
            onCancelReply = { replyingTo = null },
            onAttachMedia = {
                chatMediaPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
            },
            onShareLocation = {
                if (!sending) {
                    val granted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) sendCurrentLocation()
                    else locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
            },
            onDraftChange = { value ->
                draft = value.take(1_000)
                val now = System.currentTimeMillis()
                if (now - lastTypingSentMs > 3_500L && value.isNotBlank()) {
                    lastTypingSentMs = now
                    scope.launch { chatRepository.setTyping(chat.id, true) }
                }
            },
            onSend = { executeSendMessage(draft) }
        )
    }

    if (showMediaPreviewDialog) {
        val currentMeta = pickedChatMedia
        val isValidating = chatMediaUploadState is MediaUploadUiState.Validating
        AlertDialog(
            onDismissRequest = { if (!isValidating) showMediaPreviewDialog = false },
            containerColor = ImiSurface,
            modifier = Modifier.testTag("chat_media_preview_dialog"),
            title = {
                Text(
                    text = strings.chatMediaPreviewTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(strings.chatMediaPreviewSubtitle, color = TextMuted, fontSize = 12.sp)
                    if (currentMeta != null) {
                        LocalMediaPreviewCard(
                            metadata = currentMeta,
                            strings = strings,
                            onClear = {
                                pickedChatMedia = null
                                chatMediaUploadState = MediaUploadUiState.Idle
                                showMediaPreviewDialog = false
                            }
                        )
                    }
                    MediaUploadStatusCard(
                        state = chatMediaUploadState,
                        strings = strings,
                        onRetry = if (!isValidating && chatMediaUploadState is MediaUploadUiState.Error) {
                            {
                                chatMediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }
                        } else null
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isValidating,
                    onClick = { showMediaPreviewDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(strings.close)
                }
            }
        )
    }

    selectedMessageForAction?.let { msg ->
        ChatMessageActionsDialog(
            msg = msg,
            onReply = {
                replyingTo = msg
                selectedMessageForAction = null
            },
            onCopy = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("imi_message", msg.text))
                selectedMessageForAction = null
            },
            onDeleteForMe = {
                LocalMessagePreferences.hideMessage(context, currentUid, msg.id)
                msg.clientMessageId?.let { cid ->
                    LocalMessagePreferences.hideMessage(context, currentUid, cid)
                }
                hiddenMessageIds = LocalMessagePreferences.getHiddenMessageIds(context, currentUid)
                selectedMessageForAction = null
            },
            onDismiss = { selectedMessageForAction = null }
        )
    }

    if (pendingCallMode != null) {
        val mode = pendingCallMode.orEmpty()
        val peerUid = chat.otherUid
        ChatCallOptionsDialog(
            contactTitle = chat.title,
            mode = mode,
            onStartWebRtcCall = if (onStartWebRtcCall != null && !peerUid.isNullOrBlank()) {
                {
                    pendingCallMode = null
                    onStartWebRtcCall(chat.id, peerUid, chat.title, CallKind.fromWire(mode))
                }
            } else null,
            onDialPhone = { rawPhone ->
                if (!SafeIntentHelper.dialPhoneNumber(context, rawPhone)) {
                    errorMsg = strings.offlineBanner
                }
                pendingCallMode = null
            },
            onDismiss = { pendingCallMode = null }
        )
    }

    if (showGroupInfoDialog && chat.type == "group") {
        ChatGroupInfoDialog(
            chat = chat,
            currentUid = currentUid,
            friends = friends,
            chatRepository = chatRepository,
            socialRepository = socialRepository,
            onRequestAddMember = {
                showGroupInfoDialog = false
                showAddMemberDialog = true
            },
            onLeftGroup = {
                showGroupInfoDialog = false
                onBack()
            },
            onDismiss = { showGroupInfoDialog = false }
        )
    }

    if (showAddMemberDialog) {
        ChatAddMemberDialog(
            candidates = friends.filter { it.uid !in chat.participants },
            onAddMember = { friend ->
                scope.launch {
                    chatRepository.addGroupParticipants(chat.id, listOf(friend.uid))
                        .onFailure { err ->
                            errorMsg = ServerErrorMapper.toLocalizedMessage(err, language, strings.offlineBanner)
                        }
                    showAddMemberDialog = false
                }
            },
            onDismiss = { showAddMemberDialog = false }
        )
    }

    val videoUrlToPlay = activeVideoUrl
    if (videoUrlToPlay != null) {
        ChatVideoPlayerDialog(
            title = activeVideoTitle ?: strings.videoAttachmentLabel,
            videoUrl = videoUrlToPlay,
            onDismiss = {
                activeVideoUrl = null
                activeVideoTitle = null
            }
        )
    }
}
