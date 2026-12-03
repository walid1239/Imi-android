package com.walid.chat

import android.Manifest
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.FirebaseBootstrap
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LanguagePreferences
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.SessionCheckResult
import com.walid.chat.core.ThemePreferences
import com.walid.chat.core.UserProfileCachePreferences
import com.walid.chat.core.OutboxSyncWorker
import com.walid.chat.ui.AuthScreen
import com.walid.chat.ui.IMIApp
import com.walid.chat.ui.theme.IMITheme
import com.walid.chat.webrtc.WebRtcCallViewModel

class MainActivity : ComponentActivity() {
    private var auth: FirebaseAuth? = null
    private var signedInUid by mutableStateOf<String?>(null)
    private var firebaseSetupError by mutableStateOf<String?>(null)
    private var authNotice by mutableStateOf<String?>(null)
    private var themeMode by mutableStateOf(AppThemeMode.LIGHT)
    private var appLanguage by mutableStateOf(AppLanguage.ARABIC)
    private var authListener: FirebaseAuth.AuthStateListener? = null
    private var pushSyncTriggeredForUid: String? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled gracefully without blocking app */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        themeMode = ThemePreferences.read(this)
        appLanguage = LanguagePreferences.read(this)

        val bootstrap = FirebaseBootstrap.initialize(applicationContext)
        firebaseSetupError = bootstrap.setupError
        val firebaseAuth = bootstrap.auth
        auth = firebaseAuth

        if (firebaseAuth != null) {
            fun syncSession(current: FirebaseAuth, isInitialCheck: Boolean) {
                when (val result = FirebaseBootstrap.evaluateSession(current, signOutUnverified = isInitialCheck)) {
                    is SessionCheckResult.Valid -> {
                        signedInUid?.takeIf { it != result.uid }?.let { previousUid ->
                            UserProfileCachePreferences.clear(applicationContext, previousUid)
                        }
                        signedInUid = result.uid
                        authNotice = null
                        if (pushSyncTriggeredForUid != result.uid) {
                            pushSyncTriggeredForUid = result.uid
                            FirebaseBootstrap.syncPushTokenIfSignedIn(applicationContext)
                            OutboxSyncWorker.enqueueSync(applicationContext)
                        }
                    }
                    SessionCheckResult.AnonymousRejected -> {
                        signedInUid = null
                        pushSyncTriggeredForUid = null
                        authNotice = FirebaseBootstrap.ANONYMOUS_REJECTED_NOTICE
                    }
                    SessionCheckResult.EmailVerificationRequired -> {
                        signedInUid = null
                        pushSyncTriggeredForUid = null
                        if (isInitialCheck) {
                            authNotice = FirebaseBootstrap.EMAIL_VERIFICATION_REQUIRED_NOTICE
                        }
                    }
                    SessionCheckResult.InvalidEmailDomain -> {
                        signedInUid = null
                        pushSyncTriggeredForUid = null
                        authNotice = FirebaseBootstrap.INVALID_EMAIL_DOMAIN_NOTICE
                    }
                    SessionCheckResult.SignedOut -> {
                        signedInUid?.let { previousUid ->
                            UserProfileCachePreferences.clear(applicationContext, previousUid)
                        }
                        signedInUid = null
                        pushSyncTriggeredForUid = null
                    }
                }
            }

            syncSession(firebaseAuth, isInitialCheck = true)
            authListener = FirebaseAuth.AuthStateListener { current ->
                syncSession(current, isInitialCheck = false)
            }.also { firebaseAuth.addAuthStateListener(it) }
        }

        val updateTheme: (AppThemeMode) -> Unit = { nextMode ->
            themeMode = nextMode
            ThemePreferences.write(this, nextMode)
        }

        val updateLanguage: (AppLanguage) -> Unit = { nextLanguage ->
            appLanguage = nextLanguage
            LanguagePreferences.write(this, nextLanguage)
        }

        val callViewModel = ViewModelProvider(this)[WebRtcCallViewModel::class.java]

        setContent {
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
                AppThemeMode.SYSTEM -> systemDark
            }
            val activeLanguage = appLanguage
            val layoutDirection = if (activeLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            val currentStrings = ImiTranslations.get(activeLanguage)

            IMITheme(darkTheme = darkTheme) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides layoutDirection,
                    LocalAppLanguage provides activeLanguage,
                    LocalAppStrings provides currentStrings
                ) {
                    val activeUid = signedInUid
                    when {
                        firebaseSetupError != null || auth == null -> {
                            callViewModel.clearSession()
                            AuthScreen(
                                auth = null,
                                setupError = firebaseSetupError,
                                themeMode = themeMode,
                                onThemeChange = updateTheme
                            )
                        }
                        activeUid == null -> {
                            callViewModel.clearSession()
                            AuthScreen(
                                auth = auth,
                                setupError = authNotice,
                                themeMode = themeMode,
                                onThemeChange = updateTheme
                            )
                        }
                        else -> key(activeUid) {
                            val callController = callViewModel.getOrCreateController(activeUid)
                            IMIApp(
                                currentUid = activeUid,
                                callController = callController,
                                themeMode = themeMode,
                                onThemeChange = updateTheme,
                                appLanguage = activeLanguage,
                                onLanguageChange = updateLanguage
                            )
                        }
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            window.decorView.post {
                val granted = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted && !isFinishing) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    override fun onDestroy() {
        authListener?.let { listener -> auth?.removeAuthStateListener(listener) }
        authListener = null
        super.onDestroy()
    }
}
