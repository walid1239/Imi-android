package com.walid.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.Chat
import com.walid.chat.data.repository.FirebaseChatRepository
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Background
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import com.walid.chat.webrtc.CallKind

private enum class ChatFilter {
    ALL,
    UNREAD,
    GROUPS
}

@Composable
internal fun ChatsScreen(
    chatRepository: FirebaseChatRepository,
    socialRepository: SocialAcademyRepository,
    currentUid: String,
    myPhone: String = "",
    onEditMyPhone: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onStartWebRtcCall: ((conversationId: String, calleeUid: String, peerName: String, kind: CallKind) -> Unit)? = null,
    launchChatId: String? = null,
    onLaunchChatConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val resolvedPhone = remember(myPhone, currentUid) {
        myPhone.ifBlank { PhoneDirectoryPreferences.getPhone(context, currentUid) }
    }

    val chatsState by remember(chatRepository) { chatRepository.observeChats() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val friendsState by remember(socialRepository) { socialRepository.observeFriends() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val requestsState by remember(socialRepository) { socialRepository.observeFriendRequests() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val chats = chatsState.getOrDefault(emptyList())
    val friends = friendsState.getOrDefault(emptyList())
    val requests = requestsState.getOrDefault(emptyList())
    val incomingRequests = requests.filter { it.toUid == currentUid }

    var selectedChat by remember { mutableStateOf<Chat?>(null) }
    var activeFilter by remember { mutableStateOf(ChatFilter.ALL) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showFriendsDialog by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var avatarUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    BackHandler(enabled = showSearchDialog || showFriendsDialog || showGroupDialog) {
        showSearchDialog = false
        showFriendsDialog = false
        showGroupDialog = false
    }

    LaunchedEffect(chats) {
        val missingHttpsPaths = chats
            .mapNotNull { it.otherPhotoPath }
            .distinct()
            .filter { path -> path !in avatarUrls && InputSanitizer.isAllowedExternalHttpsUrl(path) }
        if (missingHttpsPaths.isNotEmpty()) {
            avatarUrls = avatarUrls + missingHttpsPaths.associateWith { it }
        }
    }

    LaunchedEffect(launchChatId, chats) {
        val cid = launchChatId
        if (!cid.isNullOrBlank()) {
            val matchingChat = chats.firstOrNull { it.id == cid }
            if (matchingChat != null) {
                selectedChat = matchingChat
                onLaunchChatConsumed()
            } else if (chatsState.isSuccess) {
                selectedChat = Chat(
                    id = cid,
                    title = strings.notifDefaultSenderName,
                    lastMessage = "",
                    timestamp = "",
                    type = "direct",
                    participants = listOf(currentUid)
                )
                onLaunchChatConsumed()
            }
        }
    }

    val active = selectedChat
    if (active != null) {
        ChatRoomScreen(
            chat = active,
            currentUid = currentUid,
            chatRepository = chatRepository,
            socialRepository = socialRepository,
            friends = friends,
            onBack = { selectedChat = null },
            onStartWebRtcCall = onStartWebRtcCall
        )
        return
    }

    val displayedChats = remember(chats, activeFilter) {
        when (activeFilter) {
            ChatFilter.ALL -> chats
            ChatFilter.UNREAD -> chats.filter { it.unreadCount > 0 }
            ChatFilter.GROUPS -> chats.filter { it.type == "group" }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Background)
                        .padding(top = 12.dp, bottom = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "IMI",
                            color = TextPrimary,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.testTag("chats_brand_title")
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showFriendsDialog = true },
                                modifier = Modifier.testTag("chats_friends_button")
                            ) {
                                Box {
                                    Icon(Icons.Filled.People, contentDescription = strings.friendsAndRequests, tint = TextPrimary)
                                    if (incomingRequests.isNotEmpty()) {
                                        Badge(modifier = Modifier.align(Alignment.TopEnd)) {
                                            Text("${incomingRequests.size}")
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = { showGroupDialog = true },
                                modifier = Modifier.testTag("chats_new_group_button")
                            ) {
                                Icon(Icons.Filled.GroupAdd, contentDescription = strings.newGroup, tint = TextPrimary)
                            }
                            IconButton(
                                onClick = { showSearchDialog = true },
                                modifier = Modifier.testTag("chats_search_users_button")
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = strings.search, tint = TextPrimary)
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    ChatsStatusesStrip(socialRepository = socialRepository)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChatFilter.entries.forEach { filter ->
                            val label = when (filter) {
                                ChatFilter.ALL -> strings.allChats
                                ChatFilter.UNREAD -> strings.unreadChats
                                ChatFilter.GROUPS -> strings.groupsOnly
                            }
                            val selected = activeFilter == filter
                            FilterChip(
                                selected = selected,
                                onClick = { activeFilter = filter },
                                shape = RoundedCornerShape(999.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ImiSurface,
                                    labelColor = TextMuted,
                                    selectedContainerColor = Purple.copy(alpha = 0.14f),
                                    selectedLabelColor = Purple
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = DividerColor,
                                    selectedBorderColor = Color.Transparent
                                ),
                                label = {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier.testTag("chats_filter_${filter.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            val cloudError = chatsState.exceptionOrNull()
                ?: friendsState.exceptionOrNull()
                ?: requestsState.exceptionOrNull()
            cloudError?.let { err ->
                item {
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("chats_server_error_banner")
                    ) {
                        Text(
                            text = ServerErrorMapper.toLocalizedMessage(err, language, strings.offlineBanner),
                            color = ErrorColor,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            if (displayedChats.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp, vertical = 42.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EmptyChatsIllustration()
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (activeFilter == ChatFilter.ALL) strings.noChatsTitle else strings.chatsFilterEmpty,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = strings.noChatsDesc,
                            color = TextMuted,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = { showSearchDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF5647DC),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("chats_empty_start_button")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(strings.startChatOrAddFriend, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                items(displayedChats, key = { it.id }) { chat ->
                    WhatsAppChatRow(
                        chat = chat,
                        currentUid = currentUid,
                        avatarUrl = chat.otherPhotoPath?.let { avatarUrls[it] },
                        strings = strings,
                        onClick = { selectedChat = chat }
                    )
                    HorizontalDivider(
                        color = DividerColor.copy(alpha = 0.5f),
                        modifier = Modifier.padding(start = 78.dp, end = 16.dp)
                    )
                }
            }

            item { Spacer(Modifier.height(84.dp)) }
        }

        FloatingActionButton(
            onClick = { showSearchDialog = true },
            shape = RoundedCornerShape(16.dp),
            containerColor = Color(0xFF5647DC),
            contentColor = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("chats_new_chat_fab")
        ) {
            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = strings.startConversation)
        }
    }

    if (showSearchDialog) {
        SearchUsersAndContactsDialog(
            myPhone = resolvedPhone,
            chatRepository = chatRepository,
            socialRepository = socialRepository,
            friends = friends,
            incomingRequests = incomingRequests,
            outgoingRequests = requests.filter { it.fromUid == currentUid },
            onEditMyPhone = {
                showSearchDialog = false
                onEditMyPhone()
            },
            onChatReady = { chat ->
                showSearchDialog = false
                selectedChat = chat
            },
            onDismiss = { showSearchDialog = false }
        )
    }

    if (showFriendsDialog) {
        FriendsAndRequestsDialog(
            friends = friends.map { it.profile },
            incoming = incomingRequests,
            outgoing = requests.filter { it.fromUid == currentUid },
            chatRepository = chatRepository,
            socialRepository = socialRepository,
            onOpenChat = { chat ->
                showFriendsDialog = false
                selectedChat = chat
            },
            onDismiss = { showFriendsDialog = false }
        )
    }

    if (showGroupDialog) {
        CreateGroupDialog(
            friends = friends.map { it.profile },
            chatRepository = chatRepository,
            onGroupCreated = { chat ->
                showGroupDialog = false
                selectedChat = chat
            },
            onDismiss = { showGroupDialog = false }
        )
    }
}

@Composable
private fun EmptyChatsIllustration() {
    Canvas(modifier = Modifier.size(148.dp, 120.dp)) {
        val w = size.width
        val h = size.height

        // Subtle lavender glow circle behind bubbles
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFDDD6FE).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(w * 0.52f, h * 0.52f),
                radius = w * 0.45f
            ),
            radius = w * 0.45f,
            center = Offset(w * 0.52f, h * 0.52f)
        )

        // Back-right bubble
        val backBubbleColor = Brush.linearGradient(
            colors = listOf(Color(0xFFC4B5FD), Color(0xFF93C5FD)),
            start = Offset(w * 0.42f, h * 0.34f),
            end = Offset(w * 0.88f, h * 0.82f)
        )
        drawRoundRect(
            brush = backBubbleColor,
            topLeft = Offset(w * 0.44f, h * 0.38f),
            size = Size(w * 0.42f, h * 0.36f),
            cornerRadius = CornerRadius(24f, 24f)
        )
        val backTail = Path().apply {
            moveTo(w * 0.72f, h * 0.73f)
            lineTo(w * 0.82f, h * 0.84f)
            lineTo(w * 0.80f, h * 0.72f)
            close()
        }
        drawPath(backTail, color = Color(0xFF93C5FD))

        // Front-left bubble
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFF5F3FF), Color(0xFFE0E7FF)),
                start = Offset(w * 0.14f, h * 0.24f),
                end = Offset(w * 0.66f, h * 0.68f)
            ),
            topLeft = Offset(w * 0.16f, h * 0.24f),
            size = Size(w * 0.50f, h * 0.42f),
            cornerRadius = CornerRadius(28f, 28f)
        )
        drawRoundRect(
            color = Color(0xFF8B5CF6).copy(alpha = 0.28f),
            topLeft = Offset(w * 0.16f, h * 0.24f),
            size = Size(w * 0.50f, h * 0.42f),
            cornerRadius = CornerRadius(28f, 28f),
            style = Stroke(width = 2.5f)
        )
        val frontTail = Path().apply {
            moveTo(w * 0.26f, h * 0.65f)
            lineTo(w * 0.22f, h * 0.78f)
            lineTo(w * 0.36f, h * 0.65f)
            close()
        }
        drawPath(frontTail, color = Color(0xFFEAE6FF))

        // Typing dots inside front bubble
        val dotY = h * 0.45f
        listOf(0.32f, 0.41f, 0.50f).forEachIndexed { idx, xFrac ->
            drawCircle(
                color = Color(0xFF7C3AED).copy(alpha = 0.48f + idx * 0.16f),
                radius = 5.5f,
                center = Offset(w * xFrac, dotY)
            )
        }

        // Floating heart badge at top-left
        val heartCenter = Offset(w * 0.20f, h * 0.22f)
        drawCircle(color = Color(0xFF7C3AED), radius = 15f, center = heartCenter)
        val heart = Path().apply {
            val cx = heartCenter.x
            val cy = heartCenter.y + 1.5f
            moveTo(cx, cy + 5.5f)
            cubicTo(cx - 7.5f, cy, cx - 7.5f, cy - 6.5f, cx, cy - 2.5f)
            cubicTo(cx + 7.5f, cy - 6.5f, cx + 7.5f, cy, cx, cy + 5.5f)
            close()
        }
        drawPath(heart, color = Color.White)

        // Small four-point sparkle stars
        fun drawSparkle(cx: Float, cy: Float, r: Float, color: Color) {
            val p = Path().apply {
                moveTo(cx, cy - r)
                quadraticTo(cx, cy, cx + r, cy)
                quadraticTo(cx, cy, cx, cy + r)
                quadraticTo(cx, cy, cx - r, cy)
                quadraticTo(cx, cy, cx, cy - r)
                close()
            }
            drawPath(p, color = color)
        }
        drawSparkle(w * 0.78f, h * 0.22f, 11f, Color(0xFFA78BFA))
        drawSparkle(w * 0.88f, h * 0.34f, 6.5f, Color(0xFFC4B5FD))
    }
}

@Composable
private fun WhatsAppChatRow(
    chat: Chat,
    currentUid: String,
    avatarUrl: String?,
    strings: ImiStrings,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val resolvedTitle = chat.title.ifBlank {
        if (chat.type == "group") strings.chatsGroupBadge else strings.navChats
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("chat_item_${chat.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = if (chat.type == "group") Purple.copy(alpha = 0.22f) else Blue.copy(alpha = 0.18f),
            shape = CircleShape,
            border = BorderStroke(1.dp, (if (chat.type == "group") Purple else Blue).copy(alpha = 0.35f)),
            modifier = Modifier.size(52.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (avatarUrl != null) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = resolvedTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                } else if (chat.type == "group") {
                    Icon(Icons.Filled.Group, contentDescription = null, tint = Purple, modifier = Modifier.size(26.dp))
                } else {
                    Text(
                        text = resolvedTitle.take(1).uppercase(),
                        color = Blue,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp
                    )
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (chat.type == "group") "$resolvedTitle (${strings.chatsGroupBadge})" else resolvedTitle,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (chat.timestamp.isNotBlank()) {
                    Text(
                        text = chat.timestamp,
                        color = if (chat.unreadCount > 0) Blue else TextMuted,
                        fontSize = 11.sp,
                        fontWeight = if (chat.unreadCount > 0) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val resolvedLastMessage = remember(chat.id, chat.lastMessage, currentUid, strings.e2eeEncryptedPlaceholder) {
                        when {
                            chat.lastMessage.isBlank() -> strings.startConversation
                            com.walid.chat.core.crypto.ImiE2eeEngine.isKeyAnnouncement(chat.lastMessage) ->
                                "🔐 ${strings.e2eeBadgeActive}"
                            com.walid.chat.core.crypto.ImiE2eeEngine.isEncryptedMessage(chat.lastMessage) ->
                                com.walid.chat.core.crypto.ImiE2eeEngine.decryptChatTextOrFallback(
                                    context = context,
                                    uid = currentUid,
                                    rawText = chat.lastMessage,
                                    encryptedPlaceholder = "🔒 ${strings.e2eeEncryptedPlaceholder}",
                                    chatId = chat.id
                                )
                            else -> chat.lastMessage
                        }
                    }
                    Text(
                        text = resolvedLastMessage,
                        color = TextMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (chat.unreadCount > 0) {
                    Surface(
                        color = Teal,
                        shape = CircleShape,
                        modifier = Modifier.size(22.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = chat.unreadCount.coerceAtMost(99).toString(),
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
