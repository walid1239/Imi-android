package com.walid.chat.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.R
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.ImiDestination
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.data.repository.DirectConversationId
import com.walid.chat.data.repository.FirebaseChatRepositoryFactory
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Background
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import com.walid.chat.webrtc.CallDisclosurePreferences
import com.walid.chat.webrtc.CallKind
import com.walid.chat.webrtc.CallPhase
import com.walid.chat.webrtc.WebRtcCallController
import kotlinx.coroutines.launch

private data class PendingOutgoingCall(
    val conversationId: String,
    val calleeUid: String,
    val peerName: String,
    val kind: CallKind
)

@Composable
internal fun IMIApp(
    currentUid: String,
    callController: WebRtcCallController? = null,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeChange: (AppThemeMode) -> Unit = {},
    selectedLanguage: AppLanguage? = null,
    onLanguageChange: (AppLanguage?) -> Unit = {},
    launchChatId: String? = null,
    onLaunchChatConsumed: () -> Unit = {},
    launchCallId: String? = null,
    onLaunchCallConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val chatRepository = remember(context) { FirebaseChatRepositoryFactory.create(context) }
    val socialRepository = remember(context) { SocialAcademyRepository.create(context) }
    val ownsLocalController = callController == null
    val activeCallController = callController ?: remember(context, currentUid) { WebRtcCallController(context) }
    val callState by activeCallController.state.collectAsStateWithLifecycle()
    val isOnline by remember(context) { NetworkMonitor.observeOnline(context) }
        .collectAsStateWithLifecycle(initialValue = true)

    LaunchedEffect(isOnline, currentUid) {
        if (isOnline && currentUid.isNotBlank()) {
            com.walid.chat.core.OutboxSyncWorker.enqueueSync(context)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activeCallController, currentUid) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> activeCallController.startListeningForIncoming(currentUid)
                Lifecycle.Event.ON_STOP -> activeCallController.stopListeningForIncoming()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            activeCallController.startListeningForIncoming(currentUid)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activeCallController.stopListeningForIncoming()
        }
    }

    if (ownsLocalController) {
        DisposableEffect(activeCallController) {
            onDispose { activeCallController.release() }
        }
    }

    var pendingCallRequest by remember { mutableStateOf<PendingOutgoingCall?>(null) }
    var pendingFirstCallDisclosure by remember { mutableStateOf<PendingOutgoingCall?>(null) }
    var callPermissionDialogMessage by remember { mutableStateOf<String?>(null) }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val pending = pendingCallRequest
        pendingCallRequest = null
        if (pending == null) return@rememberLauncherForActivityResult
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val camGranted = pending.kind != CallKind.VIDEO ||
            grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (micGranted && camGranted) {
            activeCallController.startOutgoingCall(
                conversationId = pending.conversationId,
                calleeUid = pending.calleeUid,
                peerName = pending.peerName,
                kind = pending.kind
            )
        } else {
            callPermissionDialogMessage = strings.webrtcPermissionNeeded
        }
    }

    val proceedWithPermissionAndCall: (PendingOutgoingCall) -> Unit = { request ->
        val needed = if (request.kind == CallKind.VIDEO) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
        val allGranted = needed.all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            activeCallController.startOutgoingCall(
                conversationId = request.conversationId,
                calleeUid = request.calleeUid,
                peerName = request.peerName,
                kind = request.kind
            )
        } else {
            pendingCallRequest = request
            callPermissionLauncher.launch(needed)
        }
    }

    val startProtectedWebRtcCall: (String, String, String, CallKind) -> Unit =
        { conversationId, calleeUid, peerName, kind ->
            val request = PendingOutgoingCall(conversationId, calleeUid, peerName, kind)
            if (CallDisclosurePreferences.hasAcknowledgedFirstCallNotice(context, currentUid)) {
                proceedWithPermissionAndCall(request)
            } else {
                pendingFirstCallDisclosure = request
            }
        }

    var selected by rememberSaveable { mutableStateOf(ImiDestination.CHATS) }
    var myPhone by remember(currentUid) {
        val local = PhoneDirectoryPreferences.getPhone(context, currentUid)
        val authPhone = runCatching {
            PhoneDirectoryPreferences.normalizeToE164(
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.phoneNumber.orEmpty()
            )
        }.getOrDefault("")
        mutableStateOf(local.ifBlank { authPhone })
    }
    var showPhoneOnboarding by remember(currentUid) {
        mutableStateOf(false)
    }
    var isFirstPrompt by remember(currentUid) {
        mutableStateOf(!PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, currentUid))
    }
    var profileSyncState by remember(currentUid) {
        mutableStateOf<CloudProfileSyncState?>(null)
    }
    var profileSyncErrorCode by remember(currentUid) {
        mutableStateOf<String?>(null)
    }
    var profileRetryNonce by remember(currentUid) {
        mutableStateOf(0)
    }
    var profileSyncRetrying by remember(currentUid) {
        mutableStateOf(false)
    }

    LaunchedEffect(currentUid, isOnline, profileRetryNonce) {
        val isManualRetry = profileRetryNonce > 0
        if (isManualRetry) profileSyncRetrying = true
        try {
            val currentUser = runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser }.getOrNull()
            val authPhone = PhoneDirectoryPreferences.normalizeToE164(currentUser?.phoneNumber.orEmpty())
            if (authPhone.isNotBlank() && myPhone.isBlank()) {
                PhoneDirectoryPreferences.savePhone(context, currentUid, authPhone)
                myPhone = authPhone
            }
            var syncResult = if (currentUser != null && currentUser.uid == currentUid) {
                finalizeSignedInUserWithDetail(
                    context = context,
                    user = currentUser,
                    fallbackSenderName = strings.notifDefaultSenderName,
                    forceTokenRefresh = isManualRetry
                )
            } else {
                CloudProfileSyncResult(CloudProfileSyncState.UNAVAILABLE, "NO_AUTH_USER")
            }
            if (isOnline && syncResult.state == CloudProfileSyncState.UNAVAILABLE && currentUser != null && currentUser.uid == currentUid) {
                kotlinx.coroutines.delay(1_500L)
                syncResult = finalizeSignedInUserWithDetail(
                    context = context,
                    user = currentUser,
                    fallbackSenderName = strings.notifDefaultSenderName,
                    forceTokenRefresh = true
                )
            }
            profileSyncState = syncResult.state
            profileSyncErrorCode = syncResult.diagnosticCode
            val updatedLocal = PhoneDirectoryPreferences.getPhone(context, currentUid)
            if (updatedLocal.isNotBlank()) {
                myPhone = updatedLocal
            }
            // BUG-006: Show phone onboarding ONLY when the server confirmed it is needed.
            val shouldShow = syncResult.state == CloudProfileSyncState.NEEDS_PHONE_ONBOARDING &&
                myPhone.isBlank() &&
                authPhone.isBlank()
            if (shouldShow) {
                isFirstPrompt = true
                showPhoneOnboarding = true
            } else if (syncResult.state == CloudProfileSyncState.COMPLETED) {
                isFirstPrompt = false
            }
        } finally {
            profileSyncRetrying = false
        }
    }

    LaunchedEffect(launchCallId) {
        val cid = launchCallId
        if (!cid.isNullOrBlank()) {
            activeCallController.openIncomingCallById(cid)
            onLaunchCallConsumed()
        }
    }

    LaunchedEffect(launchChatId) {
        val cid = launchChatId
        if (!cid.isNullOrBlank()) {
            selected = ImiDestination.CHATS
        }
    }

    BackHandler(enabled = selected != ImiDestination.CHATS) {
        selected = ImiDestination.CHATS
    }

    val mainNavDestinations = remember {
        listOf(
            ImiDestination.CHATS,
            ImiDestination.REELS,
            ImiDestination.ACADEMY,
            ImiDestination.CALLS,
            ImiDestination.PROFILE
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = Background,
            contentWindowInsets = WindowInsets.statusBars,
            bottomBar = {
                if (!useRail) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = DividerColor.copy(alpha = 0.6f))
                        NavigationBar(
                            containerColor = ImiSurface,
                            contentColor = TextPrimary,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            val navColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Blue,
                                selectedTextColor = Blue,
                                indicatorColor = Blue.copy(alpha = 0.16f),
                                unselectedIconColor = TextMuted,
                                unselectedTextColor = TextMuted
                            )
                            mainNavDestinations.forEach { destination ->
                                val labelText = destinationLabel(destination, strings)
                                NavigationBarItem(
                                    selected = selected == destination,
                                    onClick = { selected = destination },
                                    colors = navColors,
                                    icon = {
                                        Icon(
                                            imageVector = destinationIcon(destination),
                                            contentDescription = labelText
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = labelText,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${destination.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = ImiSurface,
                        contentColor = TextPrimary,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        val railColors = NavigationRailItemDefaults.colors(
                            selectedIconColor = Blue,
                            selectedTextColor = Blue,
                            indicatorColor = Blue.copy(alpha = 0.16f),
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted
                        )
                        mainNavDestinations.forEach { destination ->
                            val labelText = destinationLabel(destination, strings)
                            NavigationRailItem(
                                selected = selected == destination,
                                onClick = { selected = destination },
                                colors = railColors,
                                icon = {
                                    Icon(
                                        imageVector = destinationIcon(destination),
                                        contentDescription = labelText
                                    )
                                },
                                label = {
                                    Text(
                                        text = labelText,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("rail_${destination.name.lowercase()}")
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                    if (callState.phase != CallPhase.IDLE && callState.isMinimized) {
                        MinimizedCallBanner(
                            state = callState,
                            onExpand = { activeCallController.expandCall() },
                            onToggleMic = { activeCallController.toggleMic() },
                            onEndCall = { activeCallController.endCurrentCall() }
                        )
                    }
                    if (!isOnline) {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_banner")
                        ) {
                            Text(
                                text = strings.offlineBanner,
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    } else if (profileSyncState == CloudProfileSyncState.UNAVAILABLE) {
                        val phase1Strings = com.walid.chat.core.Phase1AuthStrings.get(com.walid.chat.core.LocalAppLanguage.current)
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_sync_retry_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (!profileSyncErrorCode.isNullOrBlank()) {
                                        "${phase1Strings.profileLoadErrorMessage} [$profileSyncErrorCode]"
                                    } else {
                                        phase1Strings.profileLoadErrorMessage
                                    },
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { if (!profileSyncRetrying) profileRetryNonce += 1 },
                                    enabled = !profileSyncRetrying,
                                    modifier = Modifier.testTag("profile_sync_retry_button")
                                ) {
                                    Text(
                                        text = if (profileSyncRetrying) "…" else phase1Strings.retryBtn,
                                        color = Blue,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (selected) {
                            ImiDestination.CHATS -> ChatsScreen(
                                chatRepository = chatRepository,
                                socialRepository = socialRepository,
                                currentUid = currentUid,
                                myPhone = myPhone,
                                onEditMyPhone = {
                                    if (myPhone.isBlank()) {
                                        isFirstPrompt = false
                                        showPhoneOnboarding = true
                                    }
                                },
                                onStartWebRtcCall = startProtectedWebRtcCall,
                                launchChatId = launchChatId,
                                onLaunchChatConsumed = onLaunchChatConsumed
                            )
                            ImiDestination.STATUS -> StatusScreen(repository = socialRepository)
                            ImiDestination.REELS -> ReelsScreen(repository = socialRepository)
                            ImiDestination.ACADEMY -> AcademyScreen(
                                repository = socialRepository
                            )
                            ImiDestination.CALLS -> CallsScreen(
                                repository = socialRepository,
                                onStartWebRtcFriendCall = { calleeUid, peerName, kind ->
                                    scope.launch {
                                        val conversationId = chatRepository
                                            .createDirectConversation(calleeUid)
                                            .getOrElse { DirectConversationId.forUsers(currentUid, calleeUid) }
                                        startProtectedWebRtcCall(conversationId, calleeUid, peerName, kind)
                                    }
                                }
                            )
                            ImiDestination.PROFILE -> ProfileNotificationsScreen(
                                repository = socialRepository,
                                themeMode = themeMode,
                                onThemeChange = onThemeChange,
                                selectedLanguage = selectedLanguage,
                                onLanguageChange = onLanguageChange,
                                onOpenAcademy = { selected = ImiDestination.ACADEMY },
                                myPhone = myPhone,
                                onEditMyPhone = {
                                    if (myPhone.isBlank()) {
                                        isFirstPrompt = false
                                        showPhoneOnboarding = true
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPhoneOnboarding) {
        val currentAuthUser = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
        val userEmail = currentAuthUser?.email.orEmpty()
        PhoneOnboardingDialog(
            initialPhone = myPhone,
            userEmail = userEmail,
            isFirstTimePrompt = isFirstPrompt,
            onSavePhone = { normalized ->
                // BUG-007: Sync via server HMAC API first for atomic uniqueness before saving locally.
                val existing = socialRepository.loadUserProfile().getOrNull()
                if (existing != null) {
                    val privacy = com.walid.chat.core.PrivacyPreferences.read(context, currentUid)
                    val syncRes = socialRepository.saveProfileWithPrivacy(
                        displayName = existing.displayName,
                        username = existing.username,
                        city = existing.city,
                        bio = existing.bio,
                        languagesText = existing.languages.joinToString(", "),
                        privacy = privacy,
                        preserveExistingUsernameIfEmpty = true,
                        explicitPhoneE164 = normalized
                    )
                    if (syncRes.isFailure) {
                        val err = syncRes.exceptionOrNull()
                        val isHardConflict = err is com.walid.chat.data.repository.ImiApiException &&
                            err.statusCode in setOf(400, 403, 409, 412, 429)
                        if (isHardConflict || err is IllegalStateException) {
                            return@PhoneOnboardingDialog Result.failure(err)
                        }
                        return@PhoneOnboardingDialog Result.failure(
                            err ?: IllegalStateException(strings.phoneAvailabilityCheckError)
                        )
                    }
                } else {
                    val firestoreResult = persistPhoneToSparkFirestoreResult(
                        context = context,
                        uid = currentUid,
                        normalizedPhone = normalized,
                        promptCompletedOnly = false
                    )
                    if (firestoreResult.isFailure) {
                        return@PhoneOnboardingDialog firestoreResult
                    }
                }
                PhoneDirectoryPreferences.savePhoneWithEmail(context, currentUid, userEmail, normalized)
                PhoneDirectoryPreferences.markPhoneCloudSynced(context, currentUid, true)
                myPhone = normalized
                profileSyncState = CloudProfileSyncState.COMPLETED
                showPhoneOnboarding = false
                isFirstPrompt = false
                Result.success(Unit)
            },
            onSkip = {
                if (!isFirstPrompt) {
                    PhoneDirectoryPreferences.markPhonePromptCompleted(context, currentUid)
                    showPhoneOnboarding = false
                    scope.launch {
                        persistPhoneToSparkFirestore(
                            context = context,
                            uid = currentUid,
                            normalizedPhone = null,
                            promptCompletedOnly = true
                        )
                    }
                }
            },
            onSignOut = {
                scope.launch {
                    runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().signOut() }
                    showPhoneOnboarding = false
                }
            }
        )
    }

    callPermissionDialogMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { callPermissionDialogMessage = null },
            title = { Text(strings.callsHeader) },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = {
                    callPermissionDialogMessage = null
                    runCatching {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }
                }) {
                    Text(strings.confirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { callPermissionDialogMessage = null }) {
                    Text(strings.okBtn)
                }
            }
        )
    }

    pendingFirstCallDisclosure?.let { pendingCall ->
        FirstCallDisclosureDialog(
            onConfirmContinue = {
                CallDisclosurePreferences.markFirstCallNoticeAcknowledged(context, currentUid)
                pendingFirstCallDisclosure = null
                proceedWithPermissionAndCall(pendingCall)
            },
            onDismiss = {
                pendingFirstCallDisclosure = null
            }
        )
    }

    if (callState.phase != CallPhase.IDLE && !callState.isMinimized) {
        WebRtcCallOverlay(
            state = callState,
            onAcceptIncoming = { activeCallController.acceptIncomingCall() },
            onRejectIncoming = { activeCallController.rejectIncomingCall() },
            onToggleMic = { activeCallController.toggleMic() },
            onToggleCamera = { activeCallController.toggleCamera() },
            onSwitchCamera = { activeCallController.switchCamera() },
            onToggleSpeaker = { activeCallController.toggleSpeakerphone() },
            onCycleAudioRoute = { activeCallController.cycleAudioRoute() },
            onMinimize = { activeCallController.minimizeCall() },
            onToggleControls = { activeCallController.toggleControlsVisibility() },
            onCallAgain = { activeCallController.callAgain() },
            onEndCall = { activeCallController.endCurrentCall() },
            onDismissEnded = { activeCallController.dismissErrorOrEnded() }
        )
    }
}

private fun destinationLabel(destination: ImiDestination, strings: ImiStrings): String = when (destination) {
    ImiDestination.CHATS -> strings.navChats
    ImiDestination.STATUS -> strings.navStatus
    ImiDestination.REELS -> strings.navReels
    ImiDestination.CALLS -> strings.navCalls
    ImiDestination.PROFILE -> strings.navProfile
    ImiDestination.ACADEMY -> strings.navAcademy
}

private fun destinationIcon(destination: ImiDestination) = when (destination) {
    ImiDestination.CHATS -> Icons.Filled.ChatBubble
    ImiDestination.STATUS -> Icons.Filled.Circle
    ImiDestination.REELS -> Icons.Filled.PlayCircle
    ImiDestination.ACADEMY -> Icons.Filled.School
    ImiDestination.CALLS -> Icons.Filled.Call
    ImiDestination.PROFILE -> Icons.Filled.Person
}
