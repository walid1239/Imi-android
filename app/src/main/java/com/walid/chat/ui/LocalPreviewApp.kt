package com.walid.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.CallPreferences
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.VideoPreferences
import com.walid.chat.core.media.ReelsVideoCache
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.repository.AcademyRepositories
import com.walid.chat.data.repository.FirebaseChatRepository
import com.walid.chat.data.repository.FirebaseChatRepositoryFactory
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Background
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class LocalPreviewTab(val tagSuffix: String) {
    CHATS("chats"),
    REELS("reels"),
    ACADEMY("academy"),
    CALLS("calls"),
    SETTINGS("settings")
}

@Composable
internal fun LocalPreviewApp(
    themeMode: AppThemeMode,
    onThemeChange: (AppThemeMode) -> Unit,
    selectedLanguage: AppLanguage?,
    onLanguageChange: (AppLanguage?) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val isOnline by remember(context) { NetworkMonitor.observeOnline(context) }
        .collectAsStateWithLifecycle(initialValue = true)
    val offlineRepositories = remember { AcademyRepositories.localOfflinePreview() }
    val previewRepositories = remember(context) {
        val appContext = context.applicationContext
        val hasDefaultFirebase = FirebaseApp.getApps(appContext).any { it.name == FirebaseApp.DEFAULT_APP_NAME }
        if (hasDefaultFirebase) {
            FirebaseChatRepositoryFactory.create(appContext) to SocialAcademyRepository.create(appContext)
        } else {
            val previewAppName = "imi-local-preview"
            val previewApp = FirebaseApp.getApps(appContext).firstOrNull { it.name == previewAppName }
                ?: FirebaseApp.initializeApp(
                    appContext,
                    FirebaseOptions.Builder()
                        .setProjectId("demo-imi-local-preview")
                        .setApplicationId("1:135769436246:android:0000000000000000")
                        .setApiKey("AIzaSyPreviewOnlyNotForProduction")
                        .build(),
                    previewAppName
                )
            val previewAuth = FirebaseAuth.getInstance(previewApp)
            val previewFirestore = FirebaseFirestore.getInstance(previewApp).also { db ->
                runCatching { db.disableNetwork() }
            }
            val dao = ImiChatDatabase.getInstance(appContext).chatDao()
            FirebaseChatRepository(
                auth = previewAuth,
                firestore = previewFirestore,
                chatDao = dao,
                appContext = appContext
            ) to SocialAcademyRepository(
                auth = previewAuth,
                firestore = previewFirestore,
                appContext = appContext
            )
        }
    }
    val chatRepository = previewRepositories.first
    val socialRepository = previewRepositories.second
    var activeTab by rememberSaveable { mutableStateOf(LocalPreviewTab.CHATS) }

    BackHandler(onBack = onExit)

    val tabs = remember {
        listOf(
            LocalPreviewTab.CHATS,
            LocalPreviewTab.REELS,
            LocalPreviewTab.ACADEMY,
            LocalPreviewTab.CALLS,
            LocalPreviewTab.SETTINGS
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = Background,
            contentWindowInsets = WindowInsets.statusBars,
            topBar = {
                Surface(
                    color = ImiSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = onExit,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("local_preview_exit_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = strings.back,
                                    tint = TextPrimary
                                )
                            }
                            Text(
                                text = strings.localPreviewHeaderTitle,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        HorizontalDivider(color = DividerColor)
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = ImiSurface,
                        contentColor = TextPrimary,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        tabs.forEach { tab ->
                            val label = previewTabLabel(tab, strings)
                            NavigationBarItem(
                                selected = activeTab == tab,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = previewTabIcon(tab),
                                        contentDescription = label
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("local_preview_tab_${tab.tagSuffix}")
                            )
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
                        tabs.forEach { tab ->
                            val label = previewTabLabel(tab, strings)
                            NavigationRailItem(
                                selected = activeTab == tab,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = previewTabIcon(tab),
                                        contentDescription = label
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("local_preview_rail_${tab.tagSuffix}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (activeTab) {
                        LocalPreviewTab.CHATS -> {
                            Box(modifier = Modifier.fillMaxSize().testTag("local_preview_chats_screen")) {
                                ChatsScreen(
                                    chatRepository = chatRepository,
                                    socialRepository = socialRepository,
                                    currentUid = "preview_user",
                                    myPhone = "",
                                    onEditMyPhone = {},
                                    onOpenSettings = { activeTab = LocalPreviewTab.SETTINGS }
                                )
                            }
                        }

                        LocalPreviewTab.REELS -> {
                            Box(modifier = Modifier.fillMaxSize().testTag("local_preview_reels_screen")) {
                                ReelsScreen(repository = socialRepository)
                            }
                        }

                        LocalPreviewTab.ACADEMY -> {
                            AcademyScreen(
                                repositories = offlineRepositories,
                                currentUid = null,
                                isOnline = isOnline,
                                initialHomeSection = AcademyHomeSection.LESSONS,
                                onBack = onExit
                            )
                        }

                        LocalPreviewTab.CALLS -> {
                            Box(modifier = Modifier.fillMaxSize().testTag("local_preview_calls_screen")) {
                                CallsScreen(repository = socialRepository)
                            }
                        }

                        LocalPreviewTab.SETTINGS -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 600.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Surface(
                                        color = SurfaceRaised,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("local_preview_scope_card")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Info,
                                                contentDescription = null,
                                                tint = Teal,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Text(
                                                    text = strings.localPreviewScopeNote,
                                                    color = TextMuted,
                                                    fontSize = 12.sp,
                                                    lineHeight = 18.sp
                                                )
                                                Button(
                                                    onClick = onExit,
                                                    colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(48.dp)
                                                ) {
                                                    Text(
                                                        text = strings.authSignInTab,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    ThemeSettingsCard(
                                        themeMode = themeMode,
                                        onThemeChange = onThemeChange,
                                        strings = strings
                                    )

                                    LanguageSettingsCard(
                                        selectedLanguage = selectedLanguage,
                                        onLanguageChange = onLanguageChange,
                                        strings = strings
                                    )

                                    var callSettings by remember { mutableStateOf(CallPreferences.read(context)) }
                                    var videoSettings by remember { mutableStateOf(VideoPreferences.read(context)) }
                                    var cacheSizeBytes by remember { mutableStateOf(0L) }
                                    LaunchedEffect(Unit) {
                                        cacheSizeBytes = withContext(Dispatchers.IO) {
                                            ReelsVideoCache.getCacheSizeBytes(context)
                                        }
                                    }
                                    CallsSettingsSection(
                                        callSettings = callSettings,
                                        onUpdateCallSettings = {
                                            callSettings = it
                                            CallPreferences.save(context, it)
                                        }
                                    )
                                    VideoSettingsSection(
                                        videoSettings = videoSettings,
                                        cacheSizeBytes = cacheSizeBytes,
                                        onUpdateVideoSettings = {
                                            videoSettings = it
                                            VideoPreferences.save(context, it)
                                        },
                                        onClearVideoCache = {
                                            ReelsVideoCache.clearCache(context)
                                            cacheSizeBytes = ReelsVideoCache.getCacheSizeBytes(context)
                                        }
                                    )

                                    DeveloperPreviewCard()
                                    Spacer(modifier = Modifier.size(8.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun previewTabLabel(
    tab: LocalPreviewTab,
    strings: com.walid.chat.core.ImiStrings
): String = when (tab) {
    LocalPreviewTab.CHATS -> strings.navChats
    LocalPreviewTab.REELS -> strings.navReels
    LocalPreviewTab.ACADEMY -> strings.navAcademy
    LocalPreviewTab.CALLS -> strings.navCalls
    LocalPreviewTab.SETTINGS -> strings.navProfile
}

private fun previewTabIcon(tab: LocalPreviewTab): ImageVector = when (tab) {
    LocalPreviewTab.CHATS -> Icons.Filled.ChatBubble
    LocalPreviewTab.REELS -> Icons.Filled.PlayCircle
    LocalPreviewTab.ACADEMY -> Icons.Filled.School
    LocalPreviewTab.CALLS -> Icons.Filled.Call
    LocalPreviewTab.SETTINGS -> Icons.Filled.Person
}
