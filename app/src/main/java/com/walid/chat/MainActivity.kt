package com.walid.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.FirebaseBootstrap
import com.walid.chat.core.ImiNotificationHelper
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LanguagePreferences
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.SessionCheckResult
import com.walid.chat.core.ThemePreferences
import com.walid.chat.ui.AuthScreen
import com.walid.chat.ui.IMIApp
import com.walid.chat.ui.LocalPreviewApp
import com.walid.chat.ui.theme.IMITheme
import com.walid.chat.webrtc.WebRtcCallViewModel

class MainActivity : ComponentActivity() {
    private var auth: FirebaseAuth? = null
    private var signedInUid by mutableStateOf<String?>(null)
    private var firebaseSetupError by mutableStateOf<String?>(null)
    private var authNotice by mutableStateOf<String?>(null)
    private var themeMode by mutableStateOf(AppThemeMode.LIGHT)
    private var selectedLanguageOverride by mutableStateOf<AppLanguage?>(null)
    private var authListener: FirebaseAuth.AuthStateListener? = null
    private var lastPushSyncedUid: String? = null
    private var pendingLaunchChatId by mutableStateOf<String?>(null)
    private var pendingLaunchCallId by mutableStateOf<String?>(null)
    private var localPreviewActive by mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled gracefully without blocking app */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        themeMode = ThemePreferences.read(this)
        selectedLanguageOverride = LanguagePreferences.readSelection(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val bootstrap = FirebaseBootstrap.initialize(applicationContext)
        firebaseSetupError = bootstrap.setupError
        val firebaseAuth = bootstrap.auth
        auth = firebaseAuth

        if (firebaseAuth != null) {
            fun syncSession(current: FirebaseAuth, isInitialCheck: Boolean) {
                when (val result = FirebaseBootstrap.evaluateSession(current, signOutUnverified = isInitialCheck)) {
                    is SessionCheckResult.Valid -> {
                        signedInUid = result.uid
                        authNotice = null
                        if (lastPushSyncedUid != result.uid) {
                            lastPushSyncedUid = result.uid
                            FirebaseBootstrap.syncPushTokenIfSignedIn(applicationContext)
                        }
                    }
                    SessionCheckResult.AnonymousRejected -> {
                        signedInUid = null
                        lastPushSyncedUid = null
                        authNotice = FirebaseBootstrap.ANONYMOUS_REJECTED_NOTICE
                    }
                    SessionCheckResult.EmailVerificationRequired -> {
                        signedInUid = null
                        lastPushSyncedUid = null
                        authNotice = FirebaseBootstrap.EMAIL_VERIFICATION_REQUIRED_NOTICE
                    }
                    SessionCheckResult.SignedOut -> {
                        signedInUid = null
                        lastPushSyncedUid = null
                    }
                }
            }

            syncSession(firebaseAuth, isInitialCheck = true)
            if (firebaseAuth.currentUser == null) {
                firebaseAuth.pendingAuthResult
                    ?.addOnSuccessListener {
                        syncSession(firebaseAuth, isInitialCheck = false)
                    }
                    ?.addOnFailureListener { err ->
                        authNotice = com.walid.chat.core.ServerErrorMapper.toLocalizedMessage(
                            error = err,
                            language = selectedLanguageOverride
                                ?: LanguagePreferences.resolveSystemLanguage(resources.configuration)
                        )
                    }
            }
            authListener = FirebaseAuth.AuthStateListener { current ->
                syncSession(current, isInitialCheck = false)
            }.also { firebaseAuth.addAuthStateListener(it) }
        }

        val updateTheme: (AppThemeMode) -> Unit = { nextMode ->
            themeMode = nextMode
            ThemePreferences.write(this, nextMode)
        }

        val updateLanguageSelection: (AppLanguage?) -> Unit = { nextSelection ->
            selectedLanguageOverride = nextSelection
            LanguagePreferences.writeSelection(this, nextSelection)
        }

        val callViewModel = ViewModelProvider(this)[WebRtcCallViewModel::class.java]
        handleNotificationIntent(intent)

        setContent {
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
                AppThemeMode.SYSTEM -> systemDark
            }
            val configuration = LocalConfiguration.current
            val activeLanguage = selectedLanguageOverride
                ?: LanguagePreferences.resolveSystemLanguage(configuration)
            val layoutDirection = if (activeLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            val currentStrings = ImiTranslations.get(activeLanguage)

            IMITheme(darkTheme = darkTheme) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides layoutDirection,
                    LocalAppLanguage provides activeLanguage,
                    LocalAppStrings provides currentStrings
                ) {
                    val activeUid = signedInUid
                    val localizedAuthNotice = when (authNotice) {
                        FirebaseBootstrap.ANONYMOUS_REJECTED_NOTICE -> currentStrings.authSessionExpiredNotice
                        FirebaseBootstrap.EMAIL_VERIFICATION_REQUIRED_NOTICE -> currentStrings.authEmailVerificationRequiredNotice
                        else -> authNotice
                    }
                    when {
                        localPreviewActive && BuildConfig.DEBUG -> {
                            callViewModel.clearSession()
                            LocalPreviewApp(
                                themeMode = themeMode,
                                onThemeChange = updateTheme,
                                selectedLanguage = selectedLanguageOverride,
                                onLanguageChange = updateLanguageSelection,
                                onExit = { localPreviewActive = false }
                            )
                        }
                        firebaseSetupError != null || auth == null -> {
                            callViewModel.clearSession()
                            AuthScreen(
                                auth = null,
                                setupError = firebaseSetupError,
                                onEnterLocalPreview = if (BuildConfig.DEBUG) {
                                    { localPreviewActive = true }
                                } else {
                                    null
                                }
                            )
                        }
                        activeUid == null -> {
                            callViewModel.clearSession()
                            AuthScreen(
                                auth = auth,
                                setupError = localizedAuthNotice,
                                onClearSetupError = { authNotice = null },
                                onSignedIn = { user ->
                                    when (val evaluated = com.walid.chat.core.SessionGuard.evaluate(user)) {
                                        is SessionCheckResult.Valid -> {
                                            signedInUid = evaluated.uid
                                            authNotice = null
                                            if (lastPushSyncedUid != evaluated.uid) {
                                                lastPushSyncedUid = evaluated.uid
                                                FirebaseBootstrap.syncPushTokenIfSignedIn(applicationContext)
                                            }
                                        }
                                        SessionCheckResult.AnonymousRejected -> {
                                            signedInUid = null
                                            authNotice = FirebaseBootstrap.ANONYMOUS_REJECTED_NOTICE
                                        }
                                        SessionCheckResult.EmailVerificationRequired -> {
                                            signedInUid = null
                                            authNotice = FirebaseBootstrap.EMAIL_VERIFICATION_REQUIRED_NOTICE
                                        }
                                        SessionCheckResult.SignedOut -> {
                                            signedInUid = null
                                        }
                                    }
                                }
                            )
                        }
                        else -> key(activeUid) {
                            val callController = callViewModel.getOrCreateController(activeUid)
                            IMIApp(
                                currentUid = activeUid,
                                callController = callController,
                                themeMode = themeMode,
                                onThemeChange = updateTheme,
                                selectedLanguage = selectedLanguageOverride,
                                onLanguageChange = updateLanguageSelection,
                                launchChatId = pendingLaunchChatId,
                                onLaunchChatConsumed = { pendingLaunchChatId = null },
                                launchCallId = pendingLaunchCallId,
                                onLaunchCallConsumed = { pendingLaunchCallId = null }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val chatId = intent?.getStringExtra(ImiNotificationHelper.EXTRA_CHAT_ID)?.trim()
        val callId = intent?.getStringExtra(ImiNotificationHelper.EXTRA_CALL_ID)?.trim()
        if (!chatId.isNullOrBlank()) {
            pendingLaunchChatId = chatId
        }
        if (!callId.isNullOrBlank()) {
            pendingLaunchCallId = callId
        }
    }

    override fun onDestroy() {
        authListener?.let { listener -> auth?.removeAuthStateListener(listener) }
        authListener = null
        super.onDestroy()
    }
}
