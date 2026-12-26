package com.walid.chat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.walid.chat.BuildConfig
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.CallPreferences
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.MediaKind
import com.walid.chat.core.MediaUploadManager
import com.walid.chat.core.MediaUploadUiState
import com.walid.chat.core.MediaValidationError
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.PickedMediaMetadata
import com.walid.chat.core.PrivacyAndNotificationSettings
import com.walid.chat.core.PrivacyPreferences
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.core.VideoPreferences
import com.walid.chat.core.media.ReelsVideoCache
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingsTab {
    ACCOUNT,
    APPEARANCE,
    PRIVACY,
    CALLS,
    VIDEO,
    NOTIFICATIONS,
    SECURITY
}

@Composable
internal fun ProfileNotificationsScreen(
    repository: SocialAcademyRepository,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeChange: (AppThemeMode) -> Unit = {},
    selectedLanguage: AppLanguage? = null,
    onLanguageChange: (AppLanguage?) -> Unit = {},
    onOpenAcademy: () -> Unit = {},
    myPhone: String = "",
    onEditMyPhone: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val uid = repository.currentUid().orEmpty()
    val email = repository.currentEmail().orEmpty()
    val isEmailVerified = repository.isCurrentEmailVerified()

    val notificationsState by remember(repository) { repository.observeNotifications() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val blockedState by remember(repository) { repository.observeBlockedUsers() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val notifications = notificationsState.getOrDefault(emptyList())
    val blockedUsers = blockedState.getOrDefault(emptyList())

    var activeTab by remember { mutableStateOf(SettingsTab.ACCOUNT) }
    var loadingProfile by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var resettingPassword by remember { mutableStateOf(false) }
    var displayName by remember(uid) { mutableStateOf("") }
    var username by remember(uid) { mutableStateOf("") }
    var city by remember(uid) { mutableStateOf("") }
    var bio by remember(uid) { mutableStateOf("") }
    var languagesText by remember(uid) { mutableStateOf("") }
    var photoPath by remember(uid) { mutableStateOf<String?>(null) }
    var avatarUrl by remember(uid) { mutableStateOf<String?>(null) }
    var profileReloadTick by remember(uid) { mutableStateOf(0) }
    var profileLoadFailed by remember(uid) { mutableStateOf(false) }
    var privacySettings by remember(uid) {
        mutableStateOf(PrivacyPreferences.read(context, uid))
    }
    var callSettings by remember {
        mutableStateOf(CallPreferences.read(context))
    }
    var videoSettings by remember {
        mutableStateOf(VideoPreferences.read(context))
    }
    var videoCacheBytes by remember { mutableStateOf(0L) }
    var showAvatarDialog by remember { mutableStateOf(false) }
    var avatarMediaState by remember { mutableStateOf<MediaUploadUiState>(MediaUploadUiState.Idle) }
    var userRole by remember(uid) { mutableStateOf("student") }
    var feedback by remember(uid) { mutableStateOf<String?>(null) }
    var isError by remember(uid) { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteConfirmText by remember { mutableStateOf("") }
    var deletingAccount by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var exportingData by remember { mutableStateOf(false) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }

    val exportDataLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val jsonPayload = pendingExportJson
        pendingExportJson = null
        if (uri != null && !jsonPayload.isNullOrBlank()) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(jsonPayload.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open output stream")
                    }
                }.onSuccess {
                    isError = false
                    feedback = strings.settingsExportDataSuccess
                }.onFailure { err ->
                    isError = true
                    feedback = ServerErrorMapper.toLocalizedMessage(err, language, strings.offlineBanner)
                }
            }
        }
    }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                avatarMediaState = MediaUploadUiState.Validating
                showAvatarDialog = true
                MediaUploadManager.inspectUri(context, uri, MediaKind.IMAGE)
                    .onSuccess { meta ->
                        val err = MediaUploadManager.validateMetadata(
                            metadata = meta,
                            expectedKind = MediaKind.IMAGE,
                            isOnline = NetworkMonitor.isOnline(context)
                        )
                        avatarMediaState = if (err != null) {
                            MediaUploadUiState.Error(
                                metadata = meta,
                                error = err,
                                message = MediaUploadManager.errorMessage(err, MediaKind.IMAGE, strings)
                            )
                        } else {
                            MediaUploadUiState.BlockedBySpark(meta, strings.sparkMediaBlockerBody)
                        }
                    }
                    .onFailure {
                        avatarMediaState = MediaUploadUiState.Error(
                            metadata = null,
                            error = MediaValidationError.UNREADABLE_URI,
                            message = strings.mediaErrorUnreadable
                        )
                    }
            }
        }
    }

    LaunchedEffect(repository, uid, profileReloadTick) {
        loadingProfile = true
        profileLoadFailed = false
        repository.loadUserProfile()
            .onSuccess { profile ->
                displayName = profile.displayName
                username = profile.username
                city = profile.city
                bio = profile.bio
                languagesText = profile.languages.joinToString(", ")
                photoPath = profile.photoPath
                userRole = profile.role
                privacySettings = PrivacyAndNotificationSettings(
                    showOnlineStatus = profile.showOnlineStatus,
                    showLastSeen = profile.showLastSeen,
                    showReadReceipts = profile.showReadReceipts,
                    phoneDiscoverable = profile.phoneDiscoverable,
                    pushMessagesEnabled = profile.pushMessagesEnabled,
                    pushCallsEnabled = profile.pushCallsEnabled
                )
                if (!profile.photoPath.isNullOrBlank()) {
                    repository.getStorageDownloadUrl(profile.photoPath)
                        .onSuccess { avatarUrl = it }
                } else {
                    avatarUrl = null
                }
            }
            .onFailure { err ->
                profileLoadFailed = true
                isError = true
                feedback = ServerErrorMapper.toLocalizedMessage(err, language, strings.academyServerErrorFallback)
            }
        loadingProfile = false
    }

    LaunchedEffect(activeTab) {
        if (activeTab == SettingsTab.VIDEO) {
            videoCacheBytes = withContext(Dispatchers.IO) {
                ReelsVideoCache.getCacheSizeBytes(context)
            }
        }
    }

    fun persistProfile(nextPrivacy: PrivacyAndNotificationSettings = privacySettings) {
        val cleanHandle = username.trim().removePrefix("@")
        if (cleanHandle.isNotEmpty() && !cleanHandle.matches(Regex("^[a-zA-Z0-9_]{3,24}$"))) {
            isError = true
            feedback = strings.profileUsernameInvalid
            return
        }
        if (displayName.trim().length < 2) {
            isError = true
            feedback = strings.authNeedDisplayName
            return
        }
        saving = true
        feedback = null
        PrivacyPreferences.save(context, uid, nextPrivacy)
        scope.launch {
            repository.saveProfileWithPrivacy(
                displayName = displayName,
                username = cleanHandle,
                city = city,
                bio = bio,
                languagesText = languagesText,
                privacy = nextPrivacy
            ).onSuccess { saved ->
                username = saved.username
                isError = false
                feedback = strings.profileSavedSuccess
            }.onFailure { err ->
                isError = true
                val rawMsg = err.message.orEmpty()
                feedback = if (rawMsg.contains("USERNAME_TAKEN", ignoreCase = true) ||
                    rawMsg.contains("محجوز", ignoreCase = true)
                ) {
                    strings.profileUsernameTaken
                } else {
                    ServerErrorMapper.toLocalizedMessage(err, language, strings.academyServerErrorFallback)
                }
            }
            saving = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Blue, Purple))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(strings.profileAndSettingsTitle, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(
                    onClick = { scope.launch { repository.signOut(context) } },
                    modifier = Modifier.testTag("profile_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = strings.signOutBtn, tint = ErrorColor)
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsTab.entries.forEach { tab ->
                    val label = when (tab) {
                        SettingsTab.ACCOUNT -> strings.settingsTabAccount
                        SettingsTab.APPEARANCE -> strings.settingsTabAppearance
                        SettingsTab.PRIVACY -> strings.settingsTabPrivacy
                        SettingsTab.CALLS -> strings.settingsTabCalls
                        SettingsTab.VIDEO -> strings.settingsTabVideo
                        SettingsTab.NOTIFICATIONS -> strings.settingsTabNotifications
                        SettingsTab.SECURITY -> strings.settingsTabSecurity
                    }
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(label, fontSize = 12.sp) },
                        modifier = Modifier.testTag("settings_tab_${tab.name.lowercase()}")
                    )
                }
            }
        }

        feedback?.let { msg ->
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isError) ErrorColor.copy(alpha = 0.4f) else SuccessColor.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_feedback_banner")
                ) {
                    Text(
                        text = msg,
                        color = if (isError) ErrorColor else SuccessColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        val cloudError = notificationsState.exceptionOrNull() ?: blockedState.exceptionOrNull()
        cloudError?.let { err ->
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_server_error_banner")
                ) {
                    Text(
                        text = ServerErrorMapper.toLocalizedMessage(err, language, strings.academyServerErrorFallback),
                        color = ErrorColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        when (activeTab) {
            SettingsTab.ACCOUNT -> {
                item {
                    AcademyPortalCard(strings = strings, onOpenAcademy = onOpenAcademy)
                }
                item {
                    val savedPhone = myPhone.ifBlank { PhoneDirectoryPreferences.getPhone(context, uid) }
                    val isPhoneCloudSynced = savedPhone.isNotBlank() &&
                        PhoneDirectoryPreferences.isPhoneCloudSynced(context, uid)
                    val isPhoneLocked = savedPhone.isNotBlank()
                    Surface(
                        color = ImiSurface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (!isPhoneLocked) Modifier.clickable(onClick = onEditMyPhone) else Modifier)
                            .testTag("settings_phone_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background((if (isPhoneLocked) Teal else Blue).copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPhoneLocked) Icons.Filled.Lock else Icons.Filled.Phone,
                                    contentDescription = null,
                                    tint = if (isPhoneLocked) Teal else Blue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(strings.phoneSettingsTitle, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    text = if (savedPhone.isNotBlank()) savedPhone else strings.noPhoneAddedYet,
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                                if (savedPhone.isNotBlank()) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = Teal.copy(alpha = 0.12f),
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, Teal.copy(alpha = 0.35f)),
                                            modifier = Modifier.testTag("settings_phone_locked_badge")
                                        ) {
                                            Text(
                                                text = strings.phoneBoundBadge,
                                                color = Teal,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        val badgeColor = if (isPhoneCloudSynced) SuccessColor else TextMuted
                                        Surface(
                                            color = badgeColor.copy(alpha = 0.12f),
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
                                            modifier = Modifier.testTag("settings_phone_sync_badge")
                                        ) {
                                            Text(
                                                text = if (isPhoneCloudSynced) strings.phoneSyncedCloudBadge else strings.phoneLocalOnlyBadge,
                                                color = badgeColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = strings.phoneBoundToEmailNotice,
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                            if (isPhoneLocked) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(DividerColor.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = strings.phoneBoundBadge,
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = onEditMyPhone,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(strings.add, color = Blue, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                if (profileLoadFailed) {
                    item {
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_load_error_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = feedback ?: strings.academyServerErrorFallback,
                                    color = ErrorColor,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { profileReloadTick += 1 },
                                    modifier = Modifier.testTag("profile_retry_load_button")
                                ) {
                                    Text(strings.retryBtn, color = Purple, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                item {
                    ProfileEditorCard(
                        uid = uid,
                        email = email,
                        userRole = userRole,
                        avatarUrl = avatarUrl,
                        loadingProfile = loadingProfile,
                        saving = saving,
                        displayName = displayName,
                        onDisplayNameChange = { displayName = it.take(60) },
                        username = username.removePrefix("@"),
                        onUsernameChange = { username = it.removePrefix("@").filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(24) },
                        city = city,
                        onCityChange = { city = it.take(80) },
                        bio = bio,
                        onBioChange = { bio = it.take(300) },
                        languagesText = languagesText,
                        onLanguagesTextChange = { languagesText = it.take(120) },
                        onOpenAvatarDialog = { showAvatarDialog = true },
                        onPickAvatar = {
                            avatarPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onCopyUid = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("IMI UID", uid))
                            isError = false
                            feedback = strings.profileUidCopied
                        },
                        onSave = { persistProfile() }
                    )
                }
            }

            SettingsTab.APPEARANCE -> {
                item {
                    LanguageSettingsCard(
                        selectedLanguage = selectedLanguage,
                        onLanguageChange = { nextLang ->
                            onLanguageChange(nextLang)
                            isError = false
                            feedback = strings.settingsLanguageAppliedMsg
                        },
                        strings = strings
                    )
                }
                item {
                    ThemeSettingsCard(
                        themeMode = themeMode,
                        onThemeChange = onThemeChange,
                        strings = strings
                    )
                }
            }

            SettingsTab.PRIVACY -> {
                item {
                    PrivacySettingsSection(
                        privacy = privacySettings,
                        saving = saving,
                        onUpdatePrivacy = { next ->
                            privacySettings = next
                            persistProfile(next)
                        }
                    )
                }
                item {
                    Text("${strings.blockedUsersHeader} (${blockedUsers.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                if (blockedUsers.isEmpty()) {
                    item {
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(strings.profileNoBlockedUsers, color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                } else {
                    items(blockedUsers, key = { it.uid }) { blocked ->
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(blocked.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                TextButton(onClick = { scope.launch { repository.unblockUser(blocked.uid) } }) {
                                    Text(strings.unblockBtn, color = Blue)
                                }
                            }
                        }
                    }
                }
            }

            SettingsTab.CALLS -> {
                item {
                    CallsSettingsSection(
                        callSettings = callSettings,
                        onUpdateCallSettings = { next ->
                            callSettings = next
                            CallPreferences.save(context, next)
                        }
                    )
                }
            }

            SettingsTab.VIDEO -> {
                item {
                    VideoSettingsSection(
                        videoSettings = videoSettings,
                        cacheSizeBytes = videoCacheBytes,
                        onUpdateVideoSettings = { next ->
                            videoSettings = next
                            VideoPreferences.save(context, next)
                        },
                        onClearVideoCache = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    ReelsVideoCache.clearCache(context)
                                }
                                videoCacheBytes = withContext(Dispatchers.IO) {
                                    ReelsVideoCache.getCacheSizeBytes(context)
                                }
                                isError = false
                                feedback = strings.videoCacheClearedMsg
                            }
                        }
                    )
                }
            }

            SettingsTab.NOTIFICATIONS -> {
                item {
                    NotificationPreferencesSection(
                        privacy = privacySettings,
                        saving = saving,
                        onUpdatePrivacy = { next ->
                            privacySettings = next
                            persistProfile(next)
                        }
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Notifications, contentDescription = null, tint = Blue)
                        Text("${strings.notificationsHeader} (${notifications.count { !it.read }})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
                if (notifications.isEmpty()) {
                    item {
                        Surface(
                            color = ImiSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(strings.noNotifications, color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                } else {
                    items(notifications, key = { it.id }) { item ->
                        Surface(
                            color = if (item.read) ImiSurface else SurfaceRaised,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (!item.read) {
                                        scope.launch { repository.markNotificationRead(item.id) }
                                    }
                                }
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (item.body.isNotBlank()) Text(item.body, color = TextMuted, fontSize = 12.sp)
                                if (!item.read) Text(strings.profileMarkAllReadBtn, color = Blue, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            SettingsTab.SECURITY -> {
                item {
                    SecuritySettingsSection(
                        email = email,
                        isEmailVerified = isEmailVerified,
                        showPasswordReset = repository.hasPasswordProvider(),
                        resettingPassword = resettingPassword,
                        exportingData = exportingData,
                        onExportAccountData = {
                            if (exportingData) return@SecuritySettingsSection
                            exportingData = true
                            scope.launch {
                                repository.exportAccountDataJson()
                                    .onSuccess { json ->
                                        pendingExportJson = json
                                        exportDataLauncher.launch("imi-account-${uid.take(8).ifBlank { "user" }}.json")
                                    }
                                    .onFailure { err ->
                                        isError = true
                                        feedback = ServerErrorMapper.toLocalizedMessage(
                                            err,
                                            language,
                                            strings.offlineBanner
                                        )
                                    }
                                exportingData = false
                            }
                        },
                        onSendPasswordReset = {
                            resettingPassword = true
                            scope.launch {
                                repository.sendPasswordResetForCurrentEmail()
                                    .onSuccess { sentEmail ->
                                        isError = false
                                        feedback = "${strings.settingsPasswordResetSent}: $sentEmail"
                                    }
                                    .onFailure { err ->
                                        isError = true
                                        feedback = ServerErrorMapper.toLocalizedMessage(
                                            err,
                                            language,
                                            strings.offlineBanner
                                        )
                                    }
                                resettingPassword = false
                            }
                        },
                        onSwitchAccount = { scope.launch { repository.signOut(context) } },
                        onSignOut = { scope.launch { repository.signOut(context) } },
                        onDeleteAccount = {
                            deleteConfirmText = ""
                            deleteError = null
                            showDeleteDialog = true
                        }
                    )
                }
            }
        }

        item {
            Text(
                text = "IMI ${BuildConfig.VERSION_NAME}",
                color = TextMuted,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showAvatarDialog) {
        val pickedMeta: PickedMediaMetadata? = when (val st = avatarMediaState) {
            is MediaUploadUiState.PreviewReady -> st.metadata
            is MediaUploadUiState.Uploading -> st.metadata
            is MediaUploadUiState.BlockedBySpark -> st.metadata
            is MediaUploadUiState.Error -> st.metadata
            is MediaUploadUiState.Success -> st.metadata
            else -> null
        }
        val isBusy = avatarMediaState is MediaUploadUiState.Uploading || avatarMediaState is MediaUploadUiState.Validating
        AlertDialog(
            onDismissRequest = { if (!isBusy) showAvatarDialog = false },
            containerColor = ImiSurface,
            modifier = Modifier.testTag("profile_avatar_preview_dialog"),
            title = { Text(strings.avatarPreviewTitle, color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(strings.avatarPreviewSubtitle, color = TextMuted, fontSize = 12.sp)
                    if (pickedMeta != null) {
                        LocalMediaPreviewCard(
                            metadata = pickedMeta,
                            strings = strings,
                            onClear = {
                                if (!isBusy) avatarMediaState = MediaUploadUiState.Idle
                            }
                        )
                    }
                    MediaUploadStatusCard(
                        state = avatarMediaState,
                        strings = strings,
                        onRetry = if (!isBusy && avatarMediaState is MediaUploadUiState.Error) {
                            { avatarPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        } else null
                    )
                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = {
                            avatarPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("profile_avatar_picker_trigger")
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = Purple)
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = if (pickedMeta == null) strings.pickImageFromGalleryBtn else strings.changeMediaBtn,
                            color = TextPrimary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !isBusy, onClick = { showAvatarDialog = false }) { Text(strings.close) }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { if (!deletingAccount) showDeleteDialog = false },
            title = { Text(strings.profileDeleteAccountTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.profileDeleteAccountDesc, color = TextMuted, fontSize = 12.sp)
                    OutlinedTextField(
                        value = deleteConfirmText,
                        onValueChange = { deleteConfirmText = it.take(16) },
                        label = { Text("DELETE") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    deleteError?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deletingAccount && deleteConfirmText.trim() == "DELETE",
                    onClick = {
                        deletingAccount = true
                        deleteError = null
                        scope.launch {
                            repository.deleteMyAccount(context, deleteConfirmText)
                                .onSuccess { showDeleteDialog = false }
                                .onFailure { err ->
                                    deleteError = ServerErrorMapper.toLocalizedMessage(
                                        err,
                                        language,
                                        strings.academyServerErrorFallback
                                    )
                                }
                            deletingAccount = false
                        }
                    }
                ) { Text(if (deletingAccount) strings.loadingLabel else strings.confirm, color = ErrorColor) }
            },
            dismissButton = {
                TextButton(enabled = !deletingAccount, onClick = { showDeleteDialog = false }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun ProfileEditorCard(
    uid: String,
    email: String,
    userRole: String,
    avatarUrl: String?,
    loadingProfile: Boolean,
    saving: Boolean,
    displayName: String,
    onDisplayNameChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    city: String,
    onCityChange: (String) -> Unit,
    bio: String,
    onBioChange: (String) -> Unit,
    languagesText: String,
    onLanguagesTextChange: (String) -> Unit,
    onOpenAvatarDialog: () -> Unit,
    onPickAvatar: () -> Unit,
    onCopyUid: () -> Unit,
    onSave: () -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Blue, Purple)
                            )
                        )
                        .clickable(onClick = onOpenAvatarDialog)
                        .testTag("profile_avatar_box"),
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarUrl != null) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = strings.avatarPreviewTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        val initials = displayName.ifBlank { email.substringBefore("@") }
                            .trim()
                            .take(1)
                            .uppercase()
                            .ifBlank { "I" }
                        Text(initials, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = displayName.ifBlank { email.substringBefore("@").ifBlank { "IMI" } },
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    if (username.isNotBlank()) {
                        Text("@${username.removePrefix("@")}", color = Teal, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    val roleLabel = when (userRole) {
                        "admin" -> strings.profileRoleAdmin
                        "teacher" -> strings.academyTeacherHeadlineDefault
                        else -> strings.profileRoleStudent
                    }
                    Surface(
                        color = Blue.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = roleLabel,
                            color = Blue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    if (email.isNotBlank()) Text(email, color = TextMuted, fontSize = 12.sp)
                    TextButton(
                        onClick = onCopyUid,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("profile_copy_uid_button")
                    ) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = null,
                            tint = Purple,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = strings.profileCopyUidBtn,
                            color = Purple,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Surface(
                    color = SurfaceRaised,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        onClick = onPickAvatar,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("profile_pick_avatar_button")
                    ) {
                        Icon(
                            Icons.Filled.PhotoCamera,
                            contentDescription = strings.pickImageFromGalleryBtn,
                            tint = TextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (loadingProfile) {
                CircularProgressIndicator(Modifier.size(24.dp), color = Blue)
            } else {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = onDisplayNameChange,
                    label = { Text(strings.displayNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile_name_input")
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    label = { Text(strings.profileUsernameLabel) },
                    placeholder = { Text(strings.profileUsernamePlaceholder) },
                    prefix = { Text("@") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile_username_input")
                )
                OutlinedTextField(
                    value = city,
                    onValueChange = onCityChange,
                    label = { Text(strings.cityLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile_city_input")
                )
                OutlinedTextField(
                    value = bio,
                    onValueChange = onBioChange,
                    label = { Text(strings.bioLabel) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("profile_bio_input")
                )
                OutlinedTextField(
                    value = languagesText,
                    onValueChange = onLanguagesTextChange,
                    label = { Text(strings.languagesListLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile_languages_input")
                )
                Button(
                    enabled = !saving && displayName.trim().length >= 2,
                    onClick = onSave,
                    colors = ButtonDefaults.buttonColors(containerColor = Blue),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_save_button")
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text(strings.saveProfileCloudBtn, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
