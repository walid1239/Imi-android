package com.walid.chat.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.ActiveChatTracker
import com.walid.chat.core.ChatDateUtils
import com.walid.chat.core.ChatOutboxManager
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalMessagePreferences
import com.walid.chat.core.LocationShareHelper
import com.walid.chat.core.OutboxSyncWorker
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
import com.walid.chat.ui.theme.Teal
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
    val outboxManager = remember { ChatOutboxManager.getInstance(context) }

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

    val allMessages = remember(serverMessages, olderMessages, outboxItems, hiddenMessageIds, chat.id, currentUid) {
        val serverCombined = (olderMessages + serverMessages)
            .filter { it.id !in hiddenMessageIds && (it.clientMessageId == null || it.clientMessageId !in hiddenMessageIds) }

        val serverClientIds = serverCombined.mapNotNull { it.clientMessageId }.toSet()

        // Do not render a queued item from another signed-in UID on a shared device.
        val pendingFromOutbox = visibleOutboxItemsForAccount(outboxItems, chat.id, currentUid)
            .filter { it.clientMessageId !in serverClientIds && it.clientMessageId !in hiddenMessageIds }
            .map { it.toChatMessage() }

        (serverCombined + pendingFromOutbox).distinctBy { it.clientMessageId ?: it.id }
    }

    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var lastTypingSentMs by remember { mutableLongStateOf(0L) }
    var mediaUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showAddMemberDialog by remember { mutableStateOf(false) }
    var activeVideoUrl by remember { mutableStateOf<String?>(null) }
    var activeVideoTitle by remember { mutableStateOf<String?>(null) }
    var pendingCallMode by remember { mutableStateOf<String?>(null) }

    var replyingTo by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessageForAction by remember { mutableStateOf<ChatMessage?>(null) }

    val lastSeenFormatter = remember { SimpleDateFormat("HH:mm", Locale.forLanguageTag("ar")) }
    val listState = rememberLazyListState()

    var playingAudioId by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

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
        allMessages.filter { !it.mediaPath.isNullOrBlank() && it.mediaPath !in mediaUrls }
            .forEach { msg ->
                val path = msg.mediaPath ?: return@forEach
                chatRepository.getMediaDownloadUrl(path).onSuccess { url ->
                    mediaUrls = mediaUrls + (path to url)
                }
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
            replyToSender = if (quote?.senderUid == currentUid) "أنت" else chat.title
        )

        OutboxSyncWorker.enqueueSync(context)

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
                errorMsg = "تعذر تحديد الموقع الحالي: تأكد من تفعيل خدمة الموقع على الهاتف ثم أعد المحاولة."
                sending = false
            } else {
                val payload = LocationShareHelper.formatLocationMessage(loc.latitude, loc.longitude)
                executeSendMessage(payload)
                sending = false
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) sendCurrentLocation()
        else errorMsg = "مطلوب إذن الموقع الجغرافي لمشاركة موقعك في المحادثة."
    }

    fun toggleAudioPlayback(msgId: String, downloadedUrl: String) {
        if (playingAudioId == msgId) {
            runCatching { mediaPlayer?.stop(); mediaPlayer?.release() }
            mediaPlayer = null
            playingAudioId = null
            return
        }
        if (!InputSanitizer.isAllowedExternalHttpsUrl(downloadedUrl)) {
            errorMsg = "رابط الرسالة الصوتية غير صالح."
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
                errorMsg = "تعذر تشغيل الرسالة الصوتية."
                true
            }
            mp.prepareAsync()
        }.onSuccess {
            mediaPlayer = mp
            playingAudioId = msgId
        }.onFailure {
            runCatching { mp.release() }
            playingAudioId = null
            errorMsg = "تعذر تشغيل الرسالة الصوتية."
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
            onBlockUser = { targetUid ->
                scope.launch {
                    socialRepository.blockUser(targetUid)
                        .onSuccess { onBack() }
                        .onFailure { err ->
                            errorMsg = ServerErrorMapper.toArabicMessage(err, "تعذر حظر المستخدم حالياً.")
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
                                        .onFailure { errorMsg = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً لتحميل الرسائل الأقدم.") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("تحميل رسائل أقدم", color = Blue, fontSize = 12.sp)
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
                    val showDateDivider = index == 0 ||
                        ChatDateUtils.getDateDividerLabel(currentMsgTime) != ChatDateUtils.getDateDividerLabel(prevMsgTime)

                    if (showDateDivider) {
                        ChatDateDivider(label = ChatDateUtils.getDateDividerLabel(currentMsgTime))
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
                                errorMsg = "لا يوجد تطبيق خرائط أو متصفح متاح لفتح الموقع."
                            }
                        },
                        onRetryFailed = {
                            outboxManager.retry(msg.id)
                            OutboxSyncWorker.enqueueSync(context)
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
                        .size(42.dp)
                        .testTag("chat_scroll_bottom_fab")
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "الانتقال لأسفل",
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
            recording = false,
            replyingTo = replyingTo,
            onCancelReply = { replyingTo = null },
            onAttachMedia = {
                errorMsg = "إرسال المرفقات غير متاح حالياً."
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
            onToggleVoiceRecord = {
                errorMsg = "إرسال التسجيلات الصوتية غير متاح حالياً."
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
                    errorMsg = "لا يوجد تطبيق هاتف متاح لإجراء الاتصال."
                }
                pendingCallMode = null
            },
            onDismiss = { pendingCallMode = null }
        )
    }

    if (showAddMemberDialog) {
        ChatAddMemberDialog(
            candidates = friends.filter { it.uid !in chat.participants },
            onAddMember = { friend ->
                scope.launch {
                    chatRepository.addGroupParticipants(chat.id, listOf(friend.uid))
                        .onFailure { err ->
                            errorMsg = ServerErrorMapper.toArabicMessage(err, "تعذر إضافة العضو للمجموعة.")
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
            title = activeVideoTitle ?: "تشغيل الفيديو",
            videoUrl = videoUrlToPlay,
            onDismiss = {
                activeVideoUrl = null
                activeVideoTitle = null
            }
        )
    }
}
