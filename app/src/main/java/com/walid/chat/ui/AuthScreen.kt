package com.walid.chat.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWebException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.walid.chat.BuildConfig
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AuthCredentialsPreferences
import com.walid.chat.core.AuthLinkingHelper
import com.walid.chat.core.FirestoreProvider
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.PendingAccountLink
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.Phase1AuthStrings
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.core.SessionCheckResult
import com.walid.chat.core.SessionGuard
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AuthScreen(
    auth: FirebaseAuth?,
    setupError: String? = null,
    initialPendingVerificationEmail: String? = null,
    appLanguage: AppLanguage = LocalAppLanguage.current,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    onClearSetupError: (() -> Unit)? = null,
    onLanguageChange: ((AppLanguage?) -> Unit)? = null,
    onSignedIn: ((FirebaseUser) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val phase1Strings = remember(appLanguage) { Phase1AuthStrings.get(appLanguage) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var isRegisterMode by rememberSaveable { mutableStateOf(false) }
    var displayNameInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf(AuthCredentialsPreferences.getEmail(context)) }
    var passwordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var rememberEmail by remember { mutableStateOf(AuthCredentialsPreferences.isRemembered(context)) }

    var pendingVerificationEmail by rememberSaveable(initialPendingVerificationEmail) {
        mutableStateOf(initialPendingVerificationEmail?.takeIf { it.isNotBlank() })
    }
    var resendCooldownSeconds by remember { mutableStateOf(0) }

    LaunchedEffect(resendCooldownSeconds) {
        if (resendCooldownSeconds > 0) {
            delay(1_000L)
            resendCooldownSeconds -= 1
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, auth, pendingVerificationEmail) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingVerificationEmail != null && auth != null) {
                val pendingUser = auth.currentUser
                if (pendingUser != null && !pendingUser.isAnonymous) {
                    scope.launch {
                        val reloaded = runCatching {
                            withTimeout(8_000L) { pendingUser.reload().await() }
                            true
                        }.getOrDefault(false)
                        if (reloaded && SessionGuard.evaluate(pendingUser) is SessionCheckResult.Valid) {
                            runCatching { pendingUser.getIdToken(true).await() }
                            finalizeSignedInUserStatus(
                                context = context,
                                user = pendingUser,
                                fallbackSenderName = strings.notifDefaultSenderName
                            )
                            onSignedIn?.invoke(pendingUser)
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var busy by remember { mutableStateOf(false) }
    var manualSignInInFlight by remember { mutableStateOf(false) }
    // BUG-005: Always surface setupError even when auth == null.
    var message by remember(auth, setupError) { mutableStateOf(setupError) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var showRecoveryActions by remember { mutableStateOf(false) }
    var showResendVerificationAction by remember(setupError, strings.authEmailVerificationRequiredNotice) {
        mutableStateOf(setupError == strings.authEmailVerificationRequiredNotice)
    }
    var showCreateAccountSuggestion by remember { mutableStateOf(false) }
    // Security: Pending account-link credential is kept strictly in memory (never persisted or saved in Bundle).
    var pendingLinkCredential by remember { mutableStateOf<AuthCredential?>(null) }
    var pendingLinkInfo by remember { mutableStateOf<PendingAccountLink?>(null) }

    fun capturePendingLink(credential: AuthCredential, providerId: String, collisionEmail: String?) {
        val cleanEmail = collisionEmail?.trim()?.takeIf { it.isNotBlank() }
        val info = PendingAccountLink(
            providerId = providerId,
            providerDisplayName = AuthLinkingHelper.providerLabel(providerId),
            email = cleanEmail
        )
        pendingLinkCredential = credential
        pendingLinkInfo = info
        if (cleanEmail != null && emailInput.isBlank()) {
            emailInput = cleanEmail
        }
        infoMessage = AuthLinkingHelper.linkPromptMessage(appLanguage, info)
        message = null
    }

    fun clearPendingLink() {
        pendingLinkCredential = null
        pendingLinkInfo = null
    }

    suspend fun applyPendingLinkAfterReauth(user: FirebaseUser) {
        val cred = pendingLinkCredential
        val info = pendingLinkInfo
        if (cred != null && info != null) {
            clearPendingLink()
            val providers = buildList {
                add(user.providerId)
                user.providerData.forEach { add(it.providerId) }
            }
            if (AuthLinkingHelper.canSafelyLink(user.email, info.email, providers, info.providerId)) {
                val linked = runCatching {
                    withTimeout(15_000L) {
                        user.linkWithCredential(cred).await()
                    }
                }
                if (linked.isSuccess) {
                    infoMessage = AuthLinkingHelper.linkSuccessMessage(appLanguage, info.providerDisplayName)
                } else {
                    Log.w("Auth", "Post-reauth credential linking failed for ${info.providerId}", linked.exceptionOrNull())
                    infoMessage = AuthLinkingHelper.linkFailedMessage(appLanguage, info.providerDisplayName)
                }
            }
        }
    }

    LaunchedEffect(auth) {
        if (auth == null || auth.currentUser != null || !setupError.isNullOrBlank()) return@LaunchedEffect

        val pendingTask = auth.pendingAuthResult
        if (pendingTask != null) {
            busy = true
            try {
                val pendingResult = withTimeout(15_000L) { pendingTask.await() }
                val user = pendingResult.user
                if (user != null && SessionGuard.evaluate(user) is SessionCheckResult.Valid) {
                    finalizeSignedInUserStatus(
                        context = context,
                        user = user,
                        fallbackSenderName = strings.notifDefaultSenderName
                    )
                    onSignedIn?.invoke(user)
                    return@LaunchedEffect
                } else if (user != null) {
                    val eval = SessionGuard.evaluate(user)
                    auth.signOut()
                    if (eval is SessionCheckResult.EmailVerificationRequired) {
                        showResendVerificationAction = true
                        message = strings.authEmailVerificationRequiredNotice
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                if (!isAuthCancellation(error)) {
                    message = ServerErrorMapper.toLocalizedMessage(error, appLanguage)
                }
            } finally {
                if (!manualSignInInFlight) busy = false
            }
        }
    }


    fun submitEmailAuth() {
        if (busy) return
        focusManager.clearFocus()
        keyboardController?.hide()
        onClearSetupError?.invoke()
        showRecoveryActions = false
        showResendVerificationAction = false
        showCreateAccountSuggestion = false
        infoMessage = null

        val cleanEmail = normalizeAuthEmail(emailInput)
        val cleanName = displayNameInput.trim()

        if (!InputSanitizer.isValidEmail(cleanEmail)) {
            message = strings.authGmailOnlyError
            return
        }
        if (isRegisterMode && cleanName.length < 2) {
            message = strings.authNeedDisplayName
            return
        }
        if (isRegisterMode) {
            if (!Phase1AuthStrings.isStrongEnoughForSignup(passwordInput)) {
                message = phase1Strings.passwordTooWeakError
                return
            }
            if (passwordInput != confirmPasswordInput) {
                message = phase1Strings.passwordMismatchError
                return
            }
        } else if (passwordInput.length < 6) {
            message = strings.authInvalidEmailOrPassword
            return
        }
        if (auth == null) {
            message = setupError ?: strings.authReleaseUnconfiguredNotice
            return
        }
        if (!NetworkMonitor.isOnline(context)) {
            message = strings.mediaErrorOffline
            return
        }

        manualSignInInFlight = true
        busy = true
        message = null
        scope.launch {
            try {
                runCatching { auth.setLanguageCode(appLanguage.code) }
                if (isRegisterMode) {
                    // BUG-001/002/003/004: Create account -> displayName -> sendEmailVerification ONLY.
                    // Never check phoneDirectory, never delete the user, never save phone before email verification.
                    val result = withTimeout(20_000L) {
                        auth.createUserWithEmailAndPassword(cleanEmail, passwordInput).await()
                    }
                    val user = result.user ?: error(strings.academyServerErrorFallback)
                    runCatching {
                        user.updateProfile(
                            UserProfileChangeRequest.Builder()
                                .setDisplayName(cleanName.take(60))
                                .build()
                        ).await()
                    }
                    withTimeout(15_000L) {
                        user.sendEmailVerification().await()
                    }
                    onClearSetupError?.invoke()
                    AuthCredentialsPreferences.save(context, cleanEmail, rememberEmail)
                    confirmPasswordInput = ""
                    pendingVerificationEmail = cleanEmail
                    resendCooldownSeconds = 60
                    showResendVerificationAction = false
                    infoMessage = strings.authVerificationSentNotice
                } else {
                    val result = withTimeout(20_000L) {
                        auth.signInWithEmailAndPassword(cleanEmail, passwordInput).await()
                    }
                    val user = result.user ?: error(strings.academyServerErrorFallback)
                    runCatching {
                        withTimeout(10_000L) {
                            user.reload().await()
                        }
                    }
                    val freshUser = auth.currentUser ?: user
                    when (SessionGuard.evaluate(freshUser)) {
                        is SessionCheckResult.Valid -> {
                            applyPendingLinkAfterReauth(freshUser)
                            runCatching { freshUser.getIdToken(true).await() }
                            AuthCredentialsPreferences.save(context, cleanEmail, rememberEmail)
                            finalizeSignedInUserStatus(
                                context = context,
                                user = freshUser,
                                fallbackSenderName = strings.notifDefaultSenderName
                            )
                            onSignedIn?.invoke(freshUser)
                        }
                        SessionCheckResult.EmailVerificationRequired -> {
                            onClearSetupError?.invoke()
                            pendingVerificationEmail = freshUser.email?.ifBlank { cleanEmail } ?: cleanEmail
                            infoMessage = null
                            message = strings.authEmailVerificationRequiredNotice
                        }
                        else -> {
                            withContext(NonCancellable) {
                                auth.signOut()
                            }
                            onClearSetupError?.invoke()
                            message = strings.authSessionExpiredNotice
                        }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                message = strings.academyServerErrorFallback
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                val isInvalidLogin = isInvalidLoginCredentialError(error)
                val isEmailAlreadyInUse = error is com.google.firebase.auth.FirebaseAuthUserCollisionException ||
                    (error is com.google.firebase.auth.FirebaseAuthException &&
                        error.errorCode == "ERROR_EMAIL_ALREADY_IN_USE")
                if (isInvalidLogin) {
                    val code = (error as? com.google.firebase.auth.FirebaseAuthException)?.errorCode ?: "invalid"
                    Log.w("Auth", "Email credentials rejected: $code")
                    if (!isRegisterMode) {
                        showCreateAccountSuggestion = true
                        showRecoveryActions = true
                    }
                } else if (isEmailAlreadyInUse) {
                    Log.w("Auth", "Email already registered: ERROR_EMAIL_ALREADY_IN_USE")
                    showRecoveryActions = true
                    if (isRegisterMode && InputSanitizer.isValidEmail(cleanEmail) && passwordInput.length >= 6) {
                        capturePendingLink(
                            credential = EmailAuthProvider.getCredential(cleanEmail, passwordInput),
                            providerId = AuthLinkingHelper.PROVIDER_PASSWORD,
                            collisionEmail = cleanEmail
                        )
                        return@launch
                    }
                } else {
                    Log.e("Auth", "Email auth failed", error)
                }
                onClearSetupError?.invoke()
                message = ServerErrorMapper.toLocalizedMessage(
                    error = error,
                    language = appLanguage,
                    fallback = strings.academyServerErrorFallback
                )
            } finally {
                manualSignInInFlight = false
                busy = false
            }
        }
    }

    fun refreshVerificationStatus() {
        if (auth == null || busy) return
        if (!NetworkMonitor.isOnline(context)) {
            message = strings.mediaErrorOffline
            return
        }
        val activeUser = auth.currentUser
        if (activeUser == null) {
            pendingVerificationEmail = null
            message = strings.authSessionExpiredNotice
            return
        }
        manualSignInInFlight = true
        busy = true
        message = null
        infoMessage = null
        scope.launch {
            try {
                withTimeout(12_000L) { activeUser.reload().await() }
                val freshUser = auth.currentUser ?: activeUser
                if (SessionGuard.evaluate(freshUser) is SessionCheckResult.Valid) {
                    runCatching { withTimeout(12_000L) { freshUser.getIdToken(true).await() } }
                    val email = freshUser.email.orEmpty()
                    if (email.isNotBlank()) {
                        AuthCredentialsPreferences.save(context, email, rememberEmail)
                    }
                    finalizeSignedInUserStatus(
                        context = context,
                        user = freshUser,
                        fallbackSenderName = strings.notifDefaultSenderName
                    )
                    pendingVerificationEmail = null
                    onSignedIn?.invoke(freshUser)
                } else {
                    message = phase1Strings.verifyEmailStillPending
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                message = ServerErrorMapper.toLocalizedMessage(error, appLanguage)
            } finally {
                manualSignInInFlight = false
                busy = false
            }
        }
    }

    fun resendGmailVerification() {
        if (auth == null || busy || resendCooldownSeconds > 0) return
        if (!NetworkMonitor.isOnline(context)) {
            message = strings.mediaErrorOffline
            return
        }

        manualSignInInFlight = true
        busy = true
        message = null
        infoMessage = null
        scope.launch {
            try {
                runCatching { auth.setLanguageCode(appLanguage.code) }
                val activeUser = auth.currentUser ?: run {
                    val cleanEmail = normalizeAuthEmail(emailInput)
                    if (!InputSanitizer.isValidEmail(cleanEmail) || passwordInput.length < 6) {
                        message = strings.authInvalidEmailOrPassword
                        return@launch
                    }
                    withTimeout(20_000L) {
                        auth.signInWithEmailAndPassword(cleanEmail, passwordInput).await()
                    }.user ?: error(strings.academyServerErrorFallback)
                }
                runCatching { activeUser.reload().await() }
                val freshUser = auth.currentUser ?: activeUser
                if (SessionGuard.evaluate(freshUser) is SessionCheckResult.Valid) {
                    runCatching { withTimeout(12_000L) { freshUser.getIdToken(true).await() } }
                    val cleanEmail = freshUser.email.orEmpty()
                    if (cleanEmail.isNotBlank()) {
                        AuthCredentialsPreferences.save(context, cleanEmail, rememberEmail)
                    }
                    finalizeSignedInUserStatus(
                        context = context,
                        user = freshUser,
                        fallbackSenderName = strings.notifDefaultSenderName
                    )
                    pendingVerificationEmail = null
                    onSignedIn?.invoke(freshUser)
                } else {
                    withTimeout(15_000L) {
                        freshUser.sendEmailVerification().await()
                    }
                    onClearSetupError?.invoke()
                    pendingVerificationEmail = freshUser.email?.ifBlank { emailInput.trim() } ?: emailInput.trim()
                    resendCooldownSeconds = 60
                    showResendVerificationAction = false
                    infoMessage = strings.authVerificationSentNotice
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                if (isInvalidLoginCredentialError(error)) {
                    val code = (error as? FirebaseAuthException)?.errorCode ?: "invalid"
                    Log.w("Auth", "Resend verification credentials rejected: $code")
                    showCreateAccountSuggestion = true
                    showRecoveryActions = true
                } else {
                    Log.e("Auth", "Resend verification failed", error)
                }
                onClearSetupError?.invoke()
                message = ServerErrorMapper.toLocalizedMessage(error, appLanguage)
            } finally {
                manualSignInInFlight = false
                busy = false
            }
        }
    }

    fun sendPasswordReset() {
        if (busy) return
        focusManager.clearFocus()
        keyboardController?.hide()
        onClearSetupError?.invoke()
        showRecoveryActions = false
        showResendVerificationAction = false
        infoMessage = null

        val cleanEmail = normalizeAuthEmail(emailInput)
        if (!InputSanitizer.isValidEmail(cleanEmail)) {
            message = strings.authGmailOnlyError
            return
        }
        if (auth == null) {
            message = strings.authReleaseUnconfiguredNotice
            return
        }
        if (!NetworkMonitor.isOnline(context)) {
            message = strings.mediaErrorOffline
            return
        }

        manualSignInInFlight = true
        busy = true
        message = null
        scope.launch {
            try {
                runCatching { auth.setLanguageCode(appLanguage.code) }
                withTimeout(15_000L) {
                    auth.sendPasswordResetEmail(cleanEmail).await()
                }
                infoMessage = "${strings.authResetSentPrefix} $cleanEmail"
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                Log.e("Auth", "Password reset failed", error)
                message = ServerErrorMapper.toLocalizedMessage(error, appLanguage)
            } finally {
                manualSignInInFlight = false
                busy = false
            }
        }
    }

    val designCopy = remember(appLanguage) { AuthDesignStrings.get(appLanguage) }
    var socialBusyProvider by remember { mutableStateOf<String?>(null) }

    fun submitGoogleAuth() {
        if (busy) return
        focusManager.clearFocus()
        keyboardController?.hide()
        onClearSetupError?.invoke()
        showRecoveryActions = false
        showResendVerificationAction = false
        showCreateAccountSuggestion = false
        infoMessage = null
        message = null

        if (auth == null) {
            message = setupError ?: strings.authReleaseUnconfiguredNotice
            return
        }
        if (!NetworkMonitor.isOnline(context)) {
            message = strings.mediaErrorOffline
            return
        }
        val activity = context.findActivity()
        if (activity == null) {
            message = strings.academyServerErrorFallback
            return
        }
        val webClientIdRes = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        val webClientId = if (webClientIdRes != 0) context.getString(webClientIdRes).trim() else ""
        if (!isValidWebClientId(context, webClientId)) {
            message = designCopy.googleConfigMissing
            return
        }

        manualSignInInFlight = true
        busy = true
        socialBusyProvider = "google"
        scope.launch {
            var attemptedGoogleCred: AuthCredential? = null
            try {
                val credentialManager = CredentialManager.create(activity)
                val googleOption = GetSignInWithGoogleOption.Builder(webClientId).build()
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleOption)
                    .build()
                val response = credentialManager.getCredential(
                    context = activity,
                    request = request
                )
                val credential = response.credential
                val googleIdToken = when (credential) {
                    is CustomCredential -> {
                        if (credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                            GoogleIdTokenCredential.createFrom(credential.data).idToken
                        } else {
                            ""
                        }
                    }
                    else -> ""
                }
                if (googleIdToken.isBlank()) {
                    message = designCopy.googleConfigMissing
                    return@launch
                }
                val firebaseCred = GoogleAuthProvider.getCredential(googleIdToken, null)
                attemptedGoogleCred = firebaseCred
                val authResult = withTimeout(20_000L) {
                    auth.signInWithCredential(firebaseCred).await()
                }
                val user = authResult.user ?: error(strings.academyServerErrorFallback)
                if (SessionGuard.evaluate(user) is SessionCheckResult.Valid) {
                    applyPendingLinkAfterReauth(user)
                    runCatching { user.getIdToken(true).await() }
                    finalizeSignedInUserStatus(
                        context = context,
                        user = user,
                        fallbackSenderName = strings.notifDefaultSenderName
                    )
                    onSignedIn?.invoke(user)
                } else {
                    withContext(NonCancellable) { auth.signOut() }
                    message = strings.authSessionExpiredNotice
                }
            } catch (_: GetCredentialCancellationException) {
                // User cancelled Google picker — no error banner needed.
            } catch (_: NoCredentialException) {
                message = designCopy.noGoogleAccountFound
            } catch (_: TimeoutCancellationException) {
                message = strings.academyServerErrorFallback
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                if (isAuthCancellation(error)) return@launch
                val authErrCode = (error as? FirebaseAuthException)?.errorCode.orEmpty()
                if (error is FirebaseAuthUserCollisionException ||
                    AuthLinkingHelper.isCollisionErrorCode(authErrCode)
                ) {
                    val collisionEmail = (error as? FirebaseAuthUserCollisionException)?.email
                    if (attemptedGoogleCred != null) {
                        capturePendingLink(
                            credential = attemptedGoogleCred,
                            providerId = AuthLinkingHelper.PROVIDER_GOOGLE,
                            collisionEmail = collisionEmail
                        )
                    } else {
                        message = designCopy.accountExistsDifferentProvider
                    }
                } else if (authErrCode == "ERROR_OPERATION_NOT_ALLOWED") {
                    message = designCopy.googleConfigMissing
                } else {
                    Log.e("Auth", "Google sign-in failed", error)
                    message = ServerErrorMapper.toLocalizedMessage(
                        error = error,
                        language = appLanguage,
                        fallback = strings.academyServerErrorFallback
                    )
                }
            } finally {
                socialBusyProvider = null
                manualSignInInFlight = false
                busy = false
            }
        }
    }

    val fieldShape = RoundedCornerShape(16.dp)
    val sheetShape = RoundedCornerShape(28.dp)
    val ctaBrush = remember {
        Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF3D6BFF),
                Color(0xFF6C3DFF),
                Color(0xFF9333EA)
            )
        )
    }
    val exitVerificationToMode: (Boolean) -> Unit = { register ->
        if (!busy) {
            if (pendingVerificationEmail != null) {
                runCatching { auth?.signOut() }
                pendingVerificationEmail = null
                resendCooldownSeconds = 0
            }
            isRegisterMode = register
            message = null
            infoMessage = null
            showResendVerificationAction = false
            showRecoveryActions = false
            showCreateAccountSuggestion = false
            onClearSetupError?.invoke()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceRaised)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AuthWaveHeader(
                appName = strings.appName,
                surfaceColor = SurfaceRaised,
                appLanguage = appLanguage,
                tagline = "",
                onLanguageChange = onLanguageChange
            )

            Surface(
                color = ImiSurface,
                shape = sheetShape,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, DividerColor.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .padding(horizontal = 16.dp)
                    .padding(top = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Segmented mode toggle is ALWAYS visible so Sign-In never disappears
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val signInActive = !isRegisterMode && pendingVerificationEmail == null
                            val registerActive = isRegisterMode && pendingVerificationEmail == null
                            Surface(
                                color = if (signInActive) Blue else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !busy) { exitVerificationToMode(false) }
                                    .testTag("auth_sign_in_tab")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(
                                        text = strings.authSignInTab,
                                        color = if (signInActive) Color.White else TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (signInActive) FontWeight.Bold else FontWeight.SemiBold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            Surface(
                                color = if (registerActive) Blue else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !busy) { exitVerificationToMode(true) }
                                    .testTag("auth_register_tab")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(
                                        text = strings.authRegisterTab,
                                        color = if (registerActive) Color.White else TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (registerActive) FontWeight.Bold else FontWeight.SemiBold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    // Header title & subtitle with smooth crossfade
                    AnimatedContent(
                        targetState = Triple(pendingVerificationEmail != null, isRegisterMode, appLanguage),
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "auth_header_copy"
                    ) { (isVerifying, register, _) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = when {
                                    isVerifying -> phase1Strings.verifyEmailTitle
                                    register -> designCopy.registerTitle
                                    else -> designCopy.welcomeBackTitle
                                },
                                color = TextPrimary,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.testTag("auth_screen_title")
                            )
                            if (!isVerifying) {
                                Text(
                                    text = if (register) designCopy.registerSubtitle else designCopy.welcomeBackSubtitle,
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 19.sp
                                )
                            }
                        }
                    }

                    // Positive info banner
                    infoMessage?.let { positiveText ->
                        Surface(
                            color = Teal.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Teal.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = positiveText,
                                    color = Teal,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.testTag("auth_info_message")
                                )
                                if (pendingLinkInfo != null) {
                                    TextButton(
                                        onClick = {
                                            clearPendingLink()
                                            infoMessage = null
                                        },
                                        enabled = !busy,
                                        modifier = Modifier.testTag("auth_cancel_link_button")
                                    ) {
                                        Text(
                                            text = AuthLinkingHelper.cancelLinkLabel(appLanguage),
                                            color = Blue,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Error banner with contextual recovery actions
                    message?.let { statusText ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = statusText,
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.testTag("auth_status_message")
                                )
                                if (showResendVerificationAction || showCreateAccountSuggestion || showRecoveryActions) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        if (showResendVerificationAction) {
                                            TextButton(
                                                onClick = { resendGmailVerification() },
                                                enabled = !busy,
                                                modifier = Modifier.testTag("auth_resend_verification_button")
                                            ) {
                                                Text(strings.authResendVerificationBtn, color = Blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        if (showCreateAccountSuggestion && !isRegisterMode) {
                                            TextButton(
                                                onClick = { exitVerificationToMode(true) },
                                                enabled = !busy,
                                                modifier = Modifier.testTag("auth_switch_to_register_button")
                                            ) {
                                                Text(strings.authRegisterTab, color = Blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        if (showRecoveryActions && isRegisterMode) {
                                            TextButton(
                                                onClick = { exitVerificationToMode(false) },
                                                enabled = !busy,
                                                modifier = Modifier.testTag("auth_switch_to_sign_in_button")
                                            ) {
                                                Text(strings.authSignInTab, color = Blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        if (showRecoveryActions) {
                                            TextButton(
                                                onClick = { sendPasswordReset() },
                                                enabled = !busy,
                                                modifier = Modifier.testTag("auth_error_forgot_password_button")
                                            ) {
                                                Text(strings.authForgotPassword, color = Blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (pendingVerificationEmail != null) {
                        Surface(
                            color = SurfaceRaised,
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_email_verification_panel")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Email,
                                    contentDescription = phase1Strings.verifyEmailTitle,
                                    tint = Blue,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = pendingVerificationEmail.orEmpty(),
                                    color = Blue,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = phase1Strings.verifyEmailBody,
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = { refreshVerificationStatus() },
                                    enabled = !busy,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                    contentPadding = PaddingValues(0.dp),
                                    shape = fieldShape,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .clip(fieldShape)
                                        .background(ctaBrush)
                                        .testTag("auth_verify_refresh_button")
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                                    } else {
                                        Text(phase1Strings.verifyEmailCheckBtn, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                }
                                TextButton(
                                    onClick = { resendGmailVerification() },
                                    enabled = !busy && resendCooldownSeconds == 0,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("auth_verify_resend_button")
                                ) {
                                    val resendLabel = if (resendCooldownSeconds > 0) {
                                        String.format(Locale.US, phase1Strings.verifyEmailResendCooldownFormat, resendCooldownSeconds)
                                    } else {
                                        strings.authResendVerificationBtn
                                    }
                                    Text(
                                        text = resendLabel,
                                        color = if (resendCooldownSeconds > 0) TextMuted else Blue,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )
                                }
                                TextButton(
                                    onClick = { exitVerificationToMode(false) },
                                    enabled = !busy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("auth_verify_signout_button")
                                ) {
                                    Text(phase1Strings.verifyEmailSignOutBtn, color = TextMuted, fontSize = 13.sp)
                                }
                            }
                        }
                    } else {
                        // Quick One-Tap Social Sign-In Cards at the top of the card
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = designCopy.quickSignInLabel,
                                color = TextMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                            OutlinedButton(
                                onClick = { submitGoogleAuth() },
                                enabled = !busy,
                                shape = fieldShape,
                                border = BorderStroke(1.dp, DividerColor),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = SurfaceRaised.copy(alpha = 0.7f),
                                    contentColor = TextPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("auth_google_button")
                            ) {
                                if (socialBusyProvider == "google") {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Blue, strokeWidth = 2.dp)
                                } else {
                                    GoogleBrandMark()
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = designCopy.continueWithGoogle,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }

                        // Divider: "أو عبر البريد الإلكتروني"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), color = DividerColor)
                            Text(
                                text = designCopy.orContinueWith,
                                color = TextMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), color = DividerColor)
                        }

                        val fieldColors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Blue,
                            unfocusedBorderColor = DividerColor,
                            focusedContainerColor = ImiSurface,
                            unfocusedContainerColor = SurfaceRaised.copy(alpha = 0.55f)
                        )

                        AnimatedVisibility(visible = isRegisterMode) {
                            OutlinedTextField(
                                value = displayNameInput,
                                onValueChange = {
                                    displayNameInput = it.take(60)
                                    message = null
                                },
                                label = { Text(strings.authDisplayNameHint) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Person, contentDescription = null, tint = TextMuted)
                                },
                                singleLine = true,
                                enabled = !busy,
                                shape = fieldShape,
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_display_name_input")
                            )
                        }

                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = {
                                emailInput = it.take(120)
                                message = null
                            },
                            label = { Text(strings.authGmailHint) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Email, contentDescription = null, tint = TextMuted)
                            },
                            singleLine = true,
                            enabled = !busy,
                            shape = fieldShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_email_input")
                        )

                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = {
                                passwordInput = it.take(128)
                                message = null
                            },
                            label = { Text(strings.authPasswordHint) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = TextMuted)
                            },
                            singleLine = true,
                            enabled = !busy,
                            shape = fieldShape,
                            colors = fieldColors,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = strings.authPasswordHint,
                                        tint = TextMuted
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                                imeAction = if (isRegisterMode) ImeAction.Next else ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) },
                                onDone = { submitEmailAuth() }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_password_input")
                        )

                        AnimatedVisibility(visible = isRegisterMode) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val strongPass = Phase1AuthStrings.isStrongEnoughForSignup(passwordInput)
                                Text(
                                    text = designCopy.passwordRuleHint,
                                    color = if (passwordInput.isEmpty()) TextMuted else if (strongPass) Teal else MaterialTheme.colorScheme.error,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                OutlinedTextField(
                                    value = confirmPasswordInput,
                                    onValueChange = {
                                        confirmPasswordInput = it.take(128)
                                        message = null
                                    },
                                    label = { Text(phase1Strings.confirmPasswordLabel) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = TextMuted)
                                    },
                                    singleLine = true,
                                    enabled = !busy,
                                    shape = fieldShape,
                                    colors = fieldColors,
                                    visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                                            Icon(
                                                imageVector = if (showConfirmPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                contentDescription = phase1Strings.confirmPasswordLabel,
                                                tint = TextMuted
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        autoCorrectEnabled = false,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { submitEmailAuth() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("auth_confirm_password_input")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Checkbox(
                                    checked = rememberEmail,
                                    onCheckedChange = { rememberEmail = it },
                                    enabled = !busy,
                                    modifier = Modifier.testTag("auth_remember_checkbox")
                                )
                                Text(strings.authRememberEmail, color = TextMuted, fontSize = 12.sp)
                            }
                            if (!isRegisterMode) {
                                TextButton(
                                    onClick = { sendPasswordReset() },
                                    enabled = !busy,
                                    modifier = Modifier.testTag("auth_forgot_password_button")
                                ) {
                                    Text(strings.authForgotPassword, color = Blue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        // Primary gradient submit CTA
                        Button(
                            onClick = { submitEmailAuth() },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent
                            ),
                            contentPadding = PaddingValues(0.dp),
                            shape = fieldShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .shadow(elevation = 6.dp, shape = fieldShape, ambientColor = Purple.copy(alpha = 0.35f))
                                .clip(fieldShape)
                                .background(if (busy) Brush.horizontalGradient(listOf(Blue.copy(alpha = 0.65f), Purple.copy(alpha = 0.65f))) else ctaBrush)
                                .testTag("auth_submit_button")
                        ) {
                            if (busy && socialBusyProvider == null) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                            } else {
                                Text(
                                    text = if (isRegisterMode) strings.authSubmitRegister else strings.authSubmitSignIn,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }

                        // Bottom mode switch prompt
                        TextButton(
                            onClick = { exitVerificationToMode(!isRegisterMode) },
                            enabled = !busy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("auth_bottom_switch_mode_button")
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isRegisterMode) designCopy.haveAccountPrefix else designCopy.noAccountPrefix,
                                    color = TextMuted,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = if (isRegisterMode) strings.authSignInTab else strings.authRegisterTab,
                                    color = Blue,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private fun isAuthCancellation(error: Throwable?): Boolean {
    if (error == null) return false
    val causes = generateSequence(error) { it.cause }.toList()
    return causes.any { cause ->
        val webCanceled = cause is FirebaseAuthWebException &&
            (cause.errorCode == "ERROR_WEB_CONTEXT_CANCELED" ||
                cause.message?.contains("canceled by the user", ignoreCase = true) == true)
        cause is GetCredentialCancellationException ||
            webCanceled ||
            cause.message?.contains("canceled by the user", ignoreCase = true) == true ||
            cause.message?.contains("user canceled", ignoreCase = true) == true ||
            cause.message?.contains("user cancelled", ignoreCase = true) == true
    }
}

internal enum class CloudProfileSyncState {
    COMPLETED,
    NEEDS_PHONE_ONBOARDING,
    UNAVAILABLE
}

internal suspend fun finalizeSignedInUser(
    context: Context,
    user: FirebaseUser,
    fallbackSenderName: String
): Boolean = finalizeSignedInUserStatus(context, user, fallbackSenderName) == CloudProfileSyncState.COMPLETED

internal data class CloudProfileSyncResult(
    val state: CloudProfileSyncState,
    val diagnosticCode: String? = null
)

internal suspend fun finalizeSignedInUserStatus(
    context: Context,
    user: FirebaseUser,
    fallbackSenderName: String,
    forceTokenRefresh: Boolean = false
): CloudProfileSyncState = finalizeSignedInUserWithDetail(
    context = context,
    user = user,
    fallbackSenderName = fallbackSenderName,
    forceTokenRefresh = forceTokenRefresh
).state

internal suspend fun finalizeSignedInUserWithDetail(
    context: Context,
    user: FirebaseUser,
    fallbackSenderName: String,
    forceTokenRefresh: Boolean = false
): CloudProfileSyncResult {
    val userEmail = user.email.orEmpty()
    if (userEmail.isNotBlank() && AuthCredentialsPreferences.isRemembered(context)) {
        AuthCredentialsPreferences.save(context, userEmail, true)
    }
    val verifiedPhone = PhoneDirectoryPreferences.normalizeToE164(user.phoneNumber.orEmpty())
        .ifBlank { PhoneDirectoryPreferences.getPhone(context, user.uid) }
    if (verifiedPhone.isNotBlank()) {
        PhoneDirectoryPreferences.savePhone(context, user.uid, verifiedPhone)
    }
    val localPromptCompleted = PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, user.uid)
    val name = user.displayName?.takeIf { it.isNotBlank() }
        ?: userEmail.substringBefore("@").takeIf { it.isNotBlank() }
        ?: verifiedPhone.takeIf { it.isNotBlank() }
        ?: fallbackSenderName
    return withContext(NonCancellable) {
        var lastCode: String? = null
        val result = withTimeoutOrNull(15_000L) {
            runCatching {
                ensureUserProfileDocumentsWithDetail(
                    context = context,
                    user = user,
                    preferredName = name.take(60),
                    verifiedPhone = verifiedPhone,
                    forceTokenRefresh = forceTokenRefresh
                )
            }.onFailure { err ->
                lastCode = extractSyncDiagnosticCode(err)
                Log.w("Auth", "Account state sync failed for uid=${user.uid}: $lastCode: ${err.message}")
            }.getOrNull()
        }
        result ?: run {
            val fallbackState = resolveFallbackProfileSyncState(
                localPromptCompleted = localPromptCompleted,
                hasVerifiedPhone = verifiedPhone.isNotBlank()
            )
            CloudProfileSyncResult(
                state = fallbackState,
                diagnosticCode = if (fallbackState == CloudProfileSyncState.UNAVAILABLE) lastCode ?: "TIMEOUT" else null
            )
        }
    }
}

internal fun extractSyncDiagnosticCode(error: Throwable?): String {
    if (error == null) return "UNKNOWN"
    val fsErr = generateSequence(error) { it.cause }
        .filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>()
        .firstOrNull()
    if (fsErr != null) {
        return fsErr.code.name
    }
    val authErr = generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseAuthException>()
        .firstOrNull()
    if (authErr != null && authErr.errorCode.isNotBlank()) {
        return authErr.errorCode
    }
    return error.javaClass.simpleName.uppercase(Locale.ROOT).take(24).ifBlank { "ERROR" }
}

internal fun resolveFallbackProfileSyncState(
    localPromptCompleted: Boolean,
    hasVerifiedPhone: Boolean,
    cachedDocHasCompletedState: Boolean = false
): CloudProfileSyncState = if (localPromptCompleted || hasVerifiedPhone || cachedDocHasCompletedState) {
    CloudProfileSyncState.COMPLETED
} else {
    CloudProfileSyncState.UNAVAILABLE
}

internal suspend fun persistPhoneToSparkFirestore(
    context: Context,
    uid: String,
    normalizedPhone: String?,
    promptCompletedOnly: Boolean = false
): Boolean = persistPhoneToSparkFirestoreResult(
    context = context,
    uid = uid,
    normalizedPhone = normalizedPhone,
    promptCompletedOnly = promptCompletedOnly
).isSuccess

internal suspend fun persistPhoneToSparkFirestoreResult(
    context: Context,
    uid: String,
    normalizedPhone: String?,
    promptCompletedOnly: Boolean = false
): Result<Unit> {
    if (uid.isBlank()) {
        return Result.failure(IllegalStateException("Session expired"))
    }
    return withContext(NonCancellable) {
        withTimeoutOrNull(10_000L) {
            try {
                val db = FirestoreProvider.get(context)
                val now = FieldValue.serverTimestamp()
                val userRef = db.collection("users").document(uid)
                val cleanPhone = normalizedPhone?.let { PhoneDirectoryPreferences.normalizeToE164(it) }.orEmpty()
                val phoneHash = if (!promptCompletedOnly && cleanPhone.isNotBlank()) {
                    PhoneDirectoryPreferences.sha256Hex(cleanPhone)
                } else {
                    ""
                }
                if (!promptCompletedOnly && phoneHash.isBlank()) {
                    return@withTimeoutOrNull Result.failure(
                        IllegalArgumentException("صيغة رقم الهاتف غير صالحة")
                    )
                }

                // BUG-002/007: Never read third-party phoneDirectory documents from the client
                // and never treat PERMISSION_DENIED as "phone already taken".
                val existingUser = userRef.get(Source.SERVER).await()
                val existingRemoteHash = existingUser.getString("phoneHash")?.trim().orEmpty()
                if (phoneHash.isNotBlank() && existingRemoteHash.isNotBlank() && existingRemoteHash != phoneHash) {
                    return@withTimeoutOrNull Result.failure(
                        IllegalStateException("لا يمكن تغيير رقم الهاتف بعد ربطه بالحساب.")
                    )
                }

                val batch = db.batch()
                val userUpdate = linkedMapOf<String, Any>(
                    "phonePromptCompleted" to true,
                    "updatedAt" to now
                )
                if (phoneHash.isNotBlank()) {
                    userUpdate["phoneHash"] = phoneHash
                }
                if (!existingUser.exists()) {
                    userUpdate["displayName"] = "IMI User"
                    userUpdate["city"] = ""
                }
                batch.set(userRef, userUpdate, SetOptions.merge())
                batch.commit().await()
                if (phoneHash.isNotBlank()) {
                    PhoneDirectoryPreferences.markPhoneCloudSynced(context, uid, true)
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        } ?: Result.failure(java.net.SocketTimeoutException("Timed out saving phone number"))
    }
}

private fun isValidWebClientId(context: Context, clientId: String): Boolean {
    if (clientId.isBlank() || clientId.startsWith("preview-dummy")) return false
    return context.resources.getIdentifier("google_app_id", "string", context.packageName) != 0
}

private val sha256HexRegex = Regex("^[a-f0-9]{64}$")

private suspend fun ensureUserProfileDocumentsWithDetail(
    context: Context,
    user: FirebaseUser,
    preferredName: String,
    verifiedPhone: String,
    forceTokenRefresh: Boolean = false
): CloudProfileSyncResult {
    val db = FirestoreProvider.get(context)
    val now = FieldValue.serverTimestamp()
    val safeName = preferredName.trim().let { if (it.length < 2) "IMI User" else it.take(60) }
    val userRef = db.collection("users").document(user.uid)
    val publicRef = db.collection("publicProfiles").document(user.uid)

    val phoneHash = verifiedPhone.takeIf { it.isNotBlank() }
        ?.let { PhoneDirectoryPreferences.sha256Hex(it).lowercase(Locale.ROOT) }
        ?.takeIf { sha256HexRegex.matches(it) }
        .orEmpty()

    if (forceTokenRefresh) {
        runCatching { user.getIdToken(true).await() }
    }

    // Server users/{uid} is authoritative, with one ID-token refresh + enableNetwork() retry
    // and an official Firestore REST v1 HTTPS/1.1 fallback when gRPC reports UNAVAILABLE.
    var userExists = false
    var remoteCompleted = false
    var remoteHash = ""
    var remoteLegacyPhone = ""
    var remoteDisplayName = ""
    var remoteCity = ""
    var usedRestFallback = false

    val serverUserDoc = try {
        userRef.get(Source.SERVER).await()
    } catch (firstErr: Exception) {
        val code = (firstErr as? com.google.firebase.firestore.FirebaseFirestoreException)?.code
        var diagnosticCode = extractSyncDiagnosticCode(firstErr)
        val shouldRetrySdk = !forceTokenRefresh && code in setOf(
            com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAUTHENTICATED,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
        )
        val retried = if (shouldRetrySdk) {
            if (code == com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE) {
                withTimeoutOrNull(3_000L) { runCatching { db.enableNetwork().await() } }
            }
            runCatching { user.getIdToken(true).await() }
            runCatching { userRef.get(Source.SERVER).await() }.onFailure { retryErr ->
                diagnosticCode = extractSyncDiagnosticCode(retryErr)
                Log.w("Auth", "Retry users/${user.uid} server read failed: $diagnosticCode: ${retryErr.message}")
            }.getOrNull()
        } else {
            Log.w("Auth", "users/${user.uid} server read failed ($diagnosticCode): ${firstErr.message}")
            null
        }
        if (retried != null) {
            retried
        } else {
            // If gRPC is unavailable (common on emulators / restrictive NAT), try official HTTPS/1.1 REST v1 API.
            val restResult = if (diagnosticCode == "UNAVAILABLE" || diagnosticCode == "DEADLINE_EXCEEDED") {
                com.walid.chat.core.FirestoreRestAccountClient.fetchUserDocument(context, user)
            } else {
                null
            }
            when (restResult) {
                is com.walid.chat.core.RestUserDocResult.Exists -> {
                    usedRestFallback = true
                    userExists = true
                    remoteCompleted = restResult.phonePromptCompleted
                    remoteHash = restResult.phoneHash
                    remoteLegacyPhone = restResult.legacyPhone
                    remoteDisplayName = restResult.displayName
                    remoteCity = restResult.city
                    null
                }
                com.walid.chat.core.RestUserDocResult.NotFound -> {
                    usedRestFallback = true
                    userExists = false
                    null
                }
                else -> {
                    if (restResult is com.walid.chat.core.RestUserDocResult.Failed) {
                        diagnosticCode = restResult.diagnosticCode
                    }
                    val cachedUserDoc = runCatching { userRef.get(Source.CACHE).await() }.getOrNull()
                    val cachedCompleted = cachedUserDoc != null && cachedUserDoc.exists() && (
                        cachedUserDoc.getBoolean("phonePromptCompleted") == true ||
                            !cachedUserDoc.getString("phoneHash").isNullOrBlank() ||
                            !cachedUserDoc.getString("phone").isNullOrBlank()
                        )
                    val fallbackState = resolveFallbackProfileSyncState(
                        localPromptCompleted = PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, user.uid),
                        hasVerifiedPhone = verifiedPhone.isNotBlank(),
                        cachedDocHasCompletedState = cachedCompleted
                    )
                    return CloudProfileSyncResult(
                        state = fallbackState,
                        diagnosticCode = if (fallbackState == CloudProfileSyncState.UNAVAILABLE) "READ_$diagnosticCode" else null
                    )
                }
            }
        }
    }

    if (serverUserDoc != null) {
        userExists = serverUserDoc.exists()
        if (userExists) {
            remoteCompleted = serverUserDoc.getBoolean("phonePromptCompleted") == true
            remoteHash = serverUserDoc.getString("phoneHash").orEmpty()
            remoteLegacyPhone = serverUserDoc.getString("phone").orEmpty()
            remoteDisplayName = serverUserDoc.getString("displayName").orEmpty()
            remoteCity = serverUserDoc.getString("city").orEmpty()
        }
    }

    var phonePromptDone = false
    val stringWriteFields = linkedMapOf<String, String>()
    val boolWriteFields = linkedMapOf<String, Boolean>()
    var needsUserWrite = false

    if (!userExists) {
        stringWriteFields["displayName"] = safeName
        stringWriteFields["city"] = ""
        if (phoneHash.isNotBlank()) {
            stringWriteFields["phoneHash"] = phoneHash
            boolWriteFields["phonePromptCompleted"] = true
            boolWriteFields["phoneDiscoverable"] = true
            phonePromptDone = true
        }
        needsUserWrite = true
    } else {
        if (remoteCompleted || remoteHash.isNotBlank() || remoteLegacyPhone.isNotBlank()) {
            PhoneDirectoryPreferences.markPhonePromptCompleted(context, user.uid)
            phonePromptDone = true
        }
        if (remoteHash.isNotBlank()) {
            PhoneDirectoryPreferences.markPhoneCloudSynced(context, user.uid, true)
        }
        if (phoneHash.isNotBlank() && (remoteHash.isBlank() || !remoteCompleted)) {
            boolWriteFields["phonePromptCompleted"] = true
            if (remoteHash.isBlank()) {
                stringWriteFields["phoneHash"] = phoneHash
            }
            needsUserWrite = true
            phonePromptDone = true
        }
    }

    // Write users/{uid} independently so a publicProfiles mismatch never blocks account state.
    if (needsUserWrite) {
        val userWriteResult = if (usedRestFallback) {
            com.walid.chat.core.FirestoreRestAccountClient.commitUserDocument(
                context = context,
                user = user,
                stringFields = stringWriteFields,
                boolFields = boolWriteFields
            )
        } else {
            val payload = linkedMapOf<String, Any>("updatedAt" to now)
            payload.putAll(stringWriteFields)
            payload.putAll(boolWriteFields)
            val sdkResult = runCatching { userRef.set(payload, SetOptions.merge()).await() }
            if (sdkResult.isFailure && extractSyncDiagnosticCode(sdkResult.exceptionOrNull()) == "UNAVAILABLE") {
                com.walid.chat.core.FirestoreRestAccountClient.commitUserDocument(
                    context = context,
                    user = user,
                    stringFields = stringWriteFields,
                    boolFields = boolWriteFields
                )
            } else {
                sdkResult.map { Unit }
            }
        }
        if (userWriteResult.isFailure) {
            val writeCode = extractSyncDiagnosticCode(userWriteResult.exceptionOrNull())
            Log.w(
                "Auth",
                "Failed writing users/${user.uid}: $writeCode: ${userWriteResult.exceptionOrNull()?.message}"
            )
            val fallbackState = resolveFallbackProfileSyncState(
                localPromptCompleted = PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, user.uid),
                hasVerifiedPhone = verifiedPhone.isNotBlank(),
                cachedDocHasCompletedState = phonePromptDone
            )
            return CloudProfileSyncResult(
                state = fallbackState,
                diagnosticCode = if (fallbackState == CloudProfileSyncState.UNAVAILABLE) "WRITE_$writeCode" else null
            )
        }
    }

    // Only create publicProfiles/{uid} when the server confirmed it does not exist yet (skip if REST fallback active).
    if (!usedRestFallback) {
        val publicDocResult = runCatching { publicRef.get(Source.SERVER).await() }
        val publicDoc = publicDocResult.getOrNull()
        if (publicDoc != null && !publicDoc.exists()) {
            val existingName = remoteDisplayName.trim().takeIf { it.length >= 2 } ?: safeName
            val existingCity = remoteCity.take(80)
            val searchTokens = com.walid.chat.core.ProfileSearchMatcher.buildSearchTokens(existingName, "")
            runCatching {
                publicRef.set(
                    mapOf(
                        "uid" to user.uid,
                        "displayName" to existingName,
                        "city" to existingCity,
                        "searchTokens" to searchTokens,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                ).await()
            }.onFailure { err ->
                Log.w("Auth", "Non-fatal publicProfiles/${user.uid} create failed: ${err.message}")
            }
        } else if (publicDocResult.isFailure) {
            Log.w("Auth", "Non-fatal publicProfiles/${user.uid} read failed: ${publicDocResult.exceptionOrNull()?.message}")
        }
    }

    return CloudProfileSyncResult(
        state = if (phonePromptDone) {
            CloudProfileSyncState.COMPLETED
        } else {
            CloudProfileSyncState.NEEDS_PHONE_ONBOARDING
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private val INVALID_LOGIN_ERROR_CODES = setOf(
    "ERROR_INVALID_CREDENTIAL",
    "ERROR_INVALID_LOGIN_CREDENTIALS",
    "INVALID_LOGIN_CREDENTIALS",
    "ERROR_USER_NOT_FOUND"
)

private fun normalizeAuthEmail(raw: String): String =
    raw.filterNot { ch ->
        ch == '\u200B' || ch == '\u200C' || ch == '\u200D' ||
            ch == '\u200E' || ch == '\u200F' || ch == '\uFEFF'
    }.trim().lowercase(Locale.ROOT)

private fun isInvalidLoginCredentialError(error: Exception): Boolean =
    error is FirebaseAuthInvalidCredentialsException ||
        (error is FirebaseAuthException && error.errorCode in INVALID_LOGIN_ERROR_CODES)

