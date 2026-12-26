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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.paging.compose.collectAsLazyPagingItems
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
import com.walid.chat.core.audio.VoiceNoteRecorder
import com.walid.chat.core.crypto.ImiE2eeEngine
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
        .collectAsStateWithLifecycle(initialValue = null)
    val pagedRoomMessages = remember(chat.id) { chatRepository.pagedMessages(chat.id) }
        .collectAsLazyPagingItems()
    val signals by remember(chat.id, chat.otherUid) {
        chatRepository.observeConversationSignals(chat.id, chat.otherUid)
    }.collectAsStateWithLifecycle(initialValue = ConversationSignals())
    val outboxItems by outboxManager.itemsFlow.collectAsStateWithLifecycle()

    var hiddenMessageIds by remember(chat.id, currentUid) {
        mutableStateOf(LocalMessagePreferences.getHiddenMessageIds(context, currentUid))
    }

    // E2EE key pair & peer/group key state
    val isDirectChat = chat.type != "group"
    val isGroupChat = chat.type == "group"
    val activeGroupEpoch = chat.keyEpoch.coerceAtLeast(1)
    val myKeyPair = remember(currentUid) {
        ImiE2eeEngine.getOrCreateIdentityKeyPair(context, currentUid)
    }
    var peerPublicKeyB64 by remember(chat.id, currentUid) {
        mutableStateOf(ImiE2eeEngine.getPeerPublicKey(context, currentUid, chat.id))
    }
    var isSafetyVerified by remember(chat.id, currentUid) {
        mutableStateOf(ImiE2eeEngine.isSafetyVerified(context, currentUid, chat.id))
    }
    var showSecurityDialog by remember { mutableStateOf(false) }

    val groupEnvelopes by remember(chat.id, isGroupChat) {
        if (isGroupChat) {
            chatRepository.observeGroupKeyEnvelopes(chat.id)
        } else {
            kotlinx.coroutines.flow.flowOf(emptyList())
        }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var groupKeysRevision by remember(chat.id, currentUid) { mutableIntStateOf(0) }
    val activeGroupKey = remember(chat.id, currentUid, activeGroupEpoch, groupKeysRevision, isGroupChat) {
        if (isGroupChat) {
            ImiE2eeEngine.getGroupKey(context, currentUid, chat.id, activeGroupEpoch)
        } else {
            null
        }
    }

    val serverMessages = messagesState?.getOrDefault(emptyList()).orEmpty()
    var olderMessages by remember(chat.id) { mutableStateOf<List<ChatMessage>>(emptyList()) }

    // Combine Paging 3 cached Room messages + live Firestore snapshot messages, then ingest E2EE key exchanges & decrypt
    val rawMergedMessages = remember(
        pagedRoomMessages.itemSnapshotList.items,
        serverMessages,
        olderMessages,
        outboxItems,
        hiddenMessageIds,
        chat.id
    ) {
        val pagedSnapshot = pagedRoomMessages.itemSnapshotList.items
        val combinedCloud = mergeChatMessagesForDisplay(
            olderMessages = olderMessages,
            pagedSnapshot = pagedSnapshot,
            serverMessages = serverMessages
        ).filter {
            it.id !in hiddenMessageIds &&
                (it.clientMessageId == null || it.clientMessageId !in hiddenMessageIds)
        }

        val serverClientIds = combinedCloud.mapNotNull { it.clientMessageId }.toSet()
        val pendingFromOutbox = outboxItems
            .filter {
                it.chatId == chat.id &&
                    it.senderUid == currentUid &&
                    it.clientMessageId !in serverClientIds &&
                    it.clientMessageId !in hiddenMessageIds
            }
            .map { it.toChatMessage() }

        (combinedCloud + pendingFromOutbox).distinctBy { it.clientMessageId ?: it.id }
    }

    // Extract peer E2EE public keys & filter out raw key announcement packets from message bubbles
    LaunchedEffect(rawMergedMessages, chat.id, currentUid) {
        if (!isDirectChat) return@LaunchedEffect
        var latestPeerKey: String? = null
        rawMergedMessages.forEach { msg ->
            if (msg.senderUid != currentUid) {
                ImiE2eeEngine.parseKeyAnnouncement(msg.text)?.let { k ->
                    latestPeerKey = k
                }
            }
        }
        val validKey = latestPeerKey
        if (!validKey.isNullOrBlank() && validKey != peerPublicKeyB64) {
            ImiE2eeEngine.savePeerPublicKey(context, currentUid, chat.id, validKey)
            peerPublicKeyB64 = validKey
            isSafetyVerified = ImiE2eeEngine.isSafetyVerified(context, currentUid, chat.id)
        }
    }

    // Unwrap group E2EE epoch keys as they arrive in Firestore
    LaunchedEffect(groupEnvelopes, chat.id, currentUid, isGroupChat) {
        if (!isGroupChat || groupEnvelopes.isEmpty()) return@LaunchedEffect
        var changed = false
        groupEnvelopes.forEach { env ->
            val unwrapped = ImiE2eeEngine.unwrapGroupKeyFromMember(
                myPrivateKey = myKeyPair.privateKey,
                senderPubBase64 = env.senderPubKey,
                envelope = env.wrappedKey,
                chatId = chat.id
            )
            if (unwrapped != null) {
                ImiE2eeEngine.saveGroupKey(context, currentUid, chat.id, unwrapped.first, unwrapped.second)
                changed = true
            }
        }
        if (changed) {
            groupKeysRevision += 1
        }
    }

    val prevPeerPublicKeyB64 = remember(chat.id, currentUid, peerPublicKeyB64) {
        ImiE2eeEngine.getPreviousPeerPublicKey(context, currentUid, chat.id)
    }
    val peerKeyHistoryB64 = remember(chat.id, currentUid, peerPublicKeyB64) {
        ImiE2eeEngine.getPeerPublicKeyHistory(context, currentUid, chat.id)
    }
    var replayedMsgIds by remember(chat.id, currentUid) { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(rawMergedMessages, chat.id, currentUid) {
        if (!isDirectChat) return@LaunchedEffect
        val flagged = mutableSetOf<String>()
        rawMergedMessages.forEach { msg ->
            if (msg.senderUid != currentUid && ImiE2eeEngine.isEncryptedMessage(msg.text)) {
                val canonicalId = msg.clientMessageId?.takeIf { it.isNotBlank() } ?: msg.id
                if (ImiE2eeEngine.recordAndDetectCipherReplay(context, currentUid, chat.id, msg.text, canonicalId)) {
                    flagged += msg.id
                }
            }
        }
        if (flagged != replayedMsgIds) {
            replayedMsgIds = flagged
        }
    }

    fun decryptAnyPayload(payload: String): String {
        if (!ImiE2eeEngine.isEncryptedMessage(payload)) return payload
        if (ImiE2eeEngine.isGroupEncryptedMessage(payload)) {
            val epoch = ImiE2eeEngine.parseGroupMessageEpoch(payload)
            val groupKey = epoch?.let { ImiE2eeEngine.getGroupKey(context, currentUid, chat.id, it) }
            return if (epoch != null && groupKey != null) {
                ImiE2eeEngine.decryptGroupMessage(groupKey, chat.id, epoch, payload)
                    ?: strings.e2eeEncryptedPlaceholder
            } else {
                strings.e2eeEncryptedPlaceholder
            }
        }
        return ImiE2eeEngine.decryptMessage(
            myPrivateKey = myKeyPair.privateKey,
            payload = payload,
            peerPubBase64 = peerPublicKeyB64,
            previousPeerPubBase64 = prevPeerPublicKeyB64,
            contextId = chat.id,
            historicalPeerPubsBase64 = peerKeyHistoryB64
        ) ?: strings.e2eeEncryptedPlaceholder
    }

    val allMessages = remember(
        rawMergedMessages,
        myKeyPair,
        peerPublicKeyB64,
        prevPeerPublicKeyB64,
        peerKeyHistoryB64,
        replayedMsgIds,
        groupKeysRevision,
        strings.e2eeEncryptedPlaceholder
    ) {
        rawMergedMessages
            .filterNot {
                ImiE2eeEngine.isKeyAnnouncement(it.text) ||
                    ImiE2eeEngine.isGroupKeyEnvelope(it.text)
            }
            .map { msg ->
                val baseDecryptedText = decryptAnyPayload(msg.text)
                val decryptedText = if (msg.id in replayedMsgIds && !baseDecryptedText.startsWith("⚠️")) {
                    "⚠️ $baseDecryptedText"
                } else {
                    baseDecryptedText
                }
                val decryptedReply = msg.replyToText?.let { r -> decryptAnyPayload(r) }
                if (decryptedText != msg.text || decryptedReply != msg.replyToText) {
                    msg.copy(text = decryptedText, replyToText = decryptedReply)
                } else {
                    msg
                }
            }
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
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessageForAction by remember { mutableStateOf<ChatMessage?>(null) }

    // Voice note recording & preview state
    val voiceRecorder = remember(context) { VoiceNoteRecorder(context) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    var hasRecordedVoice by remember { mutableStateOf(false) }
    var isPlayingVoicePreview by remember { mutableStateOf(false) }

    val lastSeenFormatter = remember(language) { SimpleDateFormat("HH:mm", Locale.forLanguageTag(language.code)) }
    val listState = rememberLazyListState()

    var playingAudioId by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    LaunchedEffect(isRecordingVoice) {
        while (isRecordingVoice) {
            recordingSeconds = voiceRecorder.elapsedSeconds()
            delay(500L)
        }
    }

    fun startVoiceCapture() {
        voiceRecorder.startRecording()
            .onSuccess {
                isRecordingVoice = true
                hasRecordedVoice = false
                isPlayingVoicePreview = false
                recordingSeconds = 0
                errorMsg = null
            }
            .onFailure {
                isRecordingVoice = false
                errorMsg = strings.mediaErrorUnreadable
            }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceCapture()
        else errorMsg = strings.voicePermissionDenied
    }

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
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                withTimeoutOrNull(3_000L) {
                    runCatching { chatRepository.setTyping(chat.id, false) }
                    runCatching { chatRepository.updatePresence(chat.id, false) }
                }
            }
            runCatching { mediaPlayer?.release() }
            runCatching { voiceRecorder.release() }
        }
    }

    // Publish identity public key & bootstrap pairwise or group E2EE epoch key when online
    LaunchedEffect(chat.id, currentUid, isOnline, messagesState != null, isGroupChat, activeGroupEpoch, chat.participants) {
        if (!isOnline || messagesState?.isSuccess != true) return@LaunchedEffect
        val myPubB64 = ImiE2eeEngine.encodeBase64Url(myKeyPair.publicKey)
        runCatching { chatRepository.publishE2eePublicKey(myPubB64) }
        if (isGroupChat) {
            chatRepository.ensureGroupEpochKey(
                context = context,
                chatId = chat.id,
                participants = chat.participants,
                epoch = activeGroupEpoch
            ).onSuccess {
                groupKeysRevision += 1
            }
            return@LaunchedEffect
        }
        val myAnnouncement = ImiE2eeEngine.getKeyAnnouncementText(context, currentUid)
        val alreadyAnnounced = ImiE2eeEngine.hasAnnouncedKey(context, currentUid, chat.id, myAnnouncement) ||
            rawMergedMessages.any { it.senderUid == currentUid && it.text.trim() == myAnnouncement }
        if (alreadyAnnounced) {
            ImiE2eeEngine.markKeyAnnounced(context, currentUid, chat.id, myAnnouncement)
            return@LaunchedEffect
        }
        val res = chatRepository.sendMessageWithClientTracking(
            chatId = chat.id,
            text = myAnnouncement,
            clientMessageId = "e2ee_key_${currentUid.take(16)}_${chat.id.take(16)}"
        )
        if (res.isSuccess) {
            ImiE2eeEngine.markKeyAnnounced(context, currentUid, chat.id, myAnnouncement)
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
        val hasEncryptedHistory = rawMergedMessages.any {
            ImiE2eeEngine.isEncryptedMessage(it.text) ||
                ImiE2eeEngine.isKeyAnnouncement(it.text) ||
                ImiE2eeEngine.isGroupKeyEnvelope(it.text)
        }
        val canEncryptDirect = isDirectChat && !peerPublicKeyB64.isNullOrBlank()
        val canEncryptGroup = isGroupChat && activeGroupKey != null
        val canEncrypt = canEncryptDirect || canEncryptGroup
        if (hasEncryptedHistory && !canEncrypt) {
            errorMsg = strings.e2eeSendFailedError
            return
        }
        val wireChunks = if (canEncrypt) {
            val plaintextChunks = ImiE2eeEngine.splitPlaintextForE2ee(clean, 640)
            val encrypted = plaintextChunks.map { chunk ->
                runCatching {
                    val ct = if (canEncryptGroup) {
                        ImiE2eeEngine.encryptGroupMessage(
                            groupKey = activeGroupKey!!,
                            chatId = chat.id,
                            epoch = activeGroupEpoch,
                            plaintext = chunk
                        )
                    } else {
                        ImiE2eeEngine.encryptPairwise(
                            myPrivateKey = myKeyPair.privateKey,
                            peerPubBase64 = peerPublicKeyB64!!,
                            plaintext = chunk,
                            contextId = chat.id
                        )
                    }
                    require(ct.length <= 980) { "Encrypted payload exceeds limit" }
                    ct
                }
            }
            if (encrypted.any { it.isFailure }) {
                errorMsg = strings.e2eeSendFailedError
                return
            }
            encrypted.map { it.getOrThrow() }
        } else {
            listOf(clean)
        }

        val wireReplyText = quote?.text?.take(90)?.takeIf {
            it.isNotBlank() &&
                !ImiE2eeEngine.isEncryptedMessage(it) &&
                !ImiE2eeEngine.isKeyAnnouncement(it) &&
                !ImiE2eeEngine.isGroupKeyEnvelope(it)
        }?.let { plainQuote ->
            if (canEncrypt) {
                runCatching {
                    val encQuote = if (canEncryptGroup) {
                        ImiE2eeEngine.encryptGroupMessage(
                            groupKey = activeGroupKey!!,
                            chatId = chat.id,
                            epoch = activeGroupEpoch,
                            plaintext = plainQuote
                        )
                    } else {
                        ImiE2eeEngine.encryptPairwise(
                            myPrivateKey = myKeyPair.privateKey,
                            peerPubBase64 = peerPublicKeyB64!!,
                            plaintext = plainQuote,
                            contextId = chat.id
                        )
                    }
                    if (encQuote.length <= 480) encQuote else null
                }.getOrNull()
            } else {
                plainQuote
            }
        }

        replyingTo = null
        draft = ""
        errorMsg = null

        val queuedChunks = wireChunks.mapIndexed { index, wireText ->
            outboxManager.enqueue(
                chatId = chat.id,
                senderUid = currentUid,
                text = wireText,
                replyToId = if (index == 0) quote?.id else null,
                replyToText = if (index == 0) wireReplyText else null,
                replyToSender = if (index == 0 && quote != null) {
                    if (quote.senderUid == currentUid) strings.notifMeName else chat.title
                } else null
            )
        }

        if (!NetworkMonitor.isOnline(context)) {
            OutboxSyncWorker.enqueueSync(context)
            return
        }

        scope.launch {
            chatRepository.setTyping(chat.id, false)
            queuedChunks.forEach { outboxItem ->
                val result = chatRepository.sendMessageWithClientTracking(
                    chatId = chat.id,
                    text = outboxItem.text,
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
            e2eeReady = (isDirectChat && !peerPublicKeyB64.isNullOrBlank()) || (isGroupChat && activeGroupKey != null),
            e2eeVerified = isSafetyVerified,
            onOpenSecuritySheet = { showSecurityDialog = true },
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
            isOffline = messagesState?.isFailure == true,
            errorMsg = errorMsg
        )

        LaunchedEffect(listState.firstVisibleItemIndex, pagedRoomMessages.itemCount) {
            if (pagedRoomMessages.itemCount > 0 && listState.firstVisibleItemIndex <= 4) {
                // Touch Paging 3 items near boundary to trigger Room page fetches smoothly
                pagedRoomMessages[0]
            }
        }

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
            editingMessage = editingMessage,
            isRecordingVoice = isRecordingVoice,
            recordingSeconds = recordingSeconds,
            hasRecordedVoice = hasRecordedVoice,
            isPlayingVoicePreview = isPlayingVoicePreview,
            onToggleVoiceRecord = {
                if (isRecordingVoice) {
                    val file = voiceRecorder.stopRecording()
                    isRecordingVoice = false
                    hasRecordedVoice = file != null
                } else {
                    val granted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) startVoiceCapture()
                    else recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            onToggleVoicePreview = {
                voiceRecorder.togglePreviewPlayback {
                    isPlayingVoicePreview = false
                }.onSuccess { playing ->
                    isPlayingVoicePreview = playing
                }.onFailure {
                    isPlayingVoicePreview = false
                    errorMsg = strings.mediaErrorUnreadable
                }
            },
            onDiscardVoice = {
                voiceRecorder.discardRecording()
                isRecordingVoice = false
                hasRecordedVoice = false
                isPlayingVoicePreview = false
                recordingSeconds = 0
            },
            onSendVoice = {
                if (!sending) {
                    voiceRecorder.stopPreview()
                    isPlayingVoicePreview = false
                    val audioFile = voiceRecorder.detachRecordedFile()
                    if (audioFile == null) {
                        errorMsg = strings.mediaErrorUnreadable
                    } else {
                        val duration = recordingSeconds.coerceAtLeast(1)
                        val clientMsgId = java.util.UUID.randomUUID().toString().replace("-", "")
                        sending = true
                        isRecordingVoice = false
                        hasRecordedVoice = false
                        recordingSeconds = 0
                        scope.launch {
                            try {
                                chatRepository.sendVoiceNote(
                                    chatId = chat.id,
                                    file = audioFile,
                                    durationSeconds = duration,
                                    clientMessageId = clientMsgId
                                ).onSuccess {
                                    replyingTo = null
                                }.onFailure { err ->
                                    errorMsg = ServerErrorMapper.toLocalizedMessage(
                                        err,
                                        language,
                                        strings.offlineBanner
                                    )
                                }
                            } finally {
                                sending = false
                            }
                        }
                    }
                }
            },
            onCancelReply = { replyingTo = null },
            onCancelEdit = {
                editingMessage = null
                draft = ""
            },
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
                if (value.isBlank()) {
                    if (lastTypingSentMs > 0L) {
                        lastTypingSentMs = 0L
                        scope.launch { chatRepository.setTyping(chat.id, false) }
                    }
                } else if (now - lastTypingSentMs > 3_500L) {
                    lastTypingSentMs = now
                    scope.launch { chatRepository.setTyping(chat.id, true) }
                }
            },
            onSend = { executeSendMessage(draft) },
            onSaveEdit = {
                val target = editingMessage ?: return@ChatMessageComposer
                val newText = draft.trim()
                if (newText.isEmpty() || newText == target.text) {
                    editingMessage = null
                    draft = ""
                    return@ChatMessageComposer
                }
                val canEncryptDirect = isDirectChat && !peerPublicKeyB64.isNullOrBlank()
                val canEncryptGroup = isGroupChat && activeGroupKey != null
                val wasEncrypted = rawMergedMessages.any {
                    it.id == target.id && ImiE2eeEngine.isEncryptedMessage(it.text)
                }
                if (wasEncrypted && !canEncryptDirect && !canEncryptGroup) {
                    errorMsg = strings.e2eeSendFailedError
                    return@ChatMessageComposer
                }
                val wireText = if (canEncryptGroup) {
                    runCatching {
                        val encrypted = ImiE2eeEngine.encryptGroupMessage(
                            groupKey = activeGroupKey!!,
                            chatId = chat.id,
                            epoch = activeGroupEpoch,
                            plaintext = newText
                        )
                        require(encrypted.length <= 1000) { "Encrypted edit exceeds limit" }
                        encrypted
                    }.getOrElse {
                        errorMsg = strings.e2eeSendFailedError
                        return@ChatMessageComposer
                    }
                } else if (canEncryptDirect) {
                    runCatching {
                        val encrypted = ImiE2eeEngine.encryptPairwise(
                            myPrivateKey = myKeyPair.privateKey,
                            peerPubBase64 = peerPublicKeyB64!!,
                            plaintext = newText,
                            contextId = chat.id
                        )
                        require(encrypted.length <= 1000) { "Encrypted edit exceeds limit" }
                        encrypted
                    }.getOrElse {
                        errorMsg = strings.e2eeSendFailedError
                        return@ChatMessageComposer
                    }
                } else {
                    newText
                }
                sending = true
                scope.launch {
                    try {
                        chatRepository.editMessage(chat.id, target.id, wireText).onSuccess {
                            editingMessage = null
                            draft = ""
                        }.onFailure { err ->
                            errorMsg = ServerErrorMapper.toLocalizedMessage(
                                err,
                                language,
                                strings.offlineBanner
                            )
                        }
                    } finally {
                        sending = false
                    }
                }
            }
        )
    }

    if (showSecurityDialog) {
        val myPubB64 = ImiE2eeEngine.encodeBase64Url(myKeyPair.publicKey)
        val peerPub = peerPublicKeyB64
        val sharedFp = if (isGroupChat) {
            activeGroupKey?.let { keyBytes ->
                ImiE2eeEngine.formatSingleKeyCode(ImiE2eeEngine.encodeBase64Url(keyBytes)) +
                    " · Epoch #$activeGroupEpoch"
            }
        } else {
            peerPub?.let {
                runCatching {
                    ImiE2eeEngine.computeSafetyNumber(myKeyPair.publicKey, ImiE2eeEngine.decodeBase64Url(it))
                }.getOrNull()
            }
        }
        ChatE2eeSecurityDialog(
            myKeyCode = ImiE2eeEngine.formatSingleKeyCode(myPubB64),
            peerKeyCode = if (isGroupChat) null else peerPub?.let { ImiE2eeEngine.formatSingleKeyCode(it) },
            sharedSafetyNumber = sharedFp,
            isVerified = isSafetyVerified,
            onExchangeKeys = {
                scope.launch {
                    if (isGroupChat) {
                        chatRepository.ensureGroupEpochKey(
                            context = context,
                            chatId = chat.id,
                            participants = chat.participants,
                            epoch = activeGroupEpoch
                        ).onSuccess {
                            groupKeysRevision += 1
                        }
                    } else {
                        val announcement = ImiE2eeEngine.getKeyAnnouncementText(context, currentUid)
                        chatRepository.sendMessageWithClientTracking(
                            chatId = chat.id,
                            text = announcement,
                            clientMessageId = "e2ee_sync_${System.currentTimeMillis()}"
                        )
                    }
                }
                showSecurityDialog = false
            },
            onToggleVerified = { next ->
                ImiE2eeEngine.setSafetyVerified(context, currentUid, chat.id, next)
                isSafetyVerified = next
            },
            onDismiss = { showSecurityDialog = false }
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
            onEdit = if (msg.senderUid == currentUid && msg.type == "text") {
                {
                    editingMessage = msg
                    draft = msg.text
                    replyingTo = null
                    selectedMessageForAction = null
                }
            } else null,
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

internal fun mergeChatMessagesForDisplay(
    olderMessages: List<ChatMessage>,
    pagedSnapshot: List<ChatMessage>,
    serverMessages: List<ChatMessage>
): List<ChatMessage> {
    val latestServerByKey = serverMessages.associateBy { it.clientMessageId ?: it.id }
    val refreshedOlderAndPaged = (olderMessages + pagedSnapshot).map { msg ->
        val key = msg.clientMessageId ?: msg.id
        latestServerByKey[key] ?: msg
    }
    return (refreshedOlderAndPaged + serverMessages).distinctBy { it.clientMessageId ?: it.id }
}
