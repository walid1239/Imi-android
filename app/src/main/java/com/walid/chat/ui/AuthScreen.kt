package com.walid.chat.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.walid.chat.BuildConfig
import com.walid.chat.R
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AuthCredentialsPreferences
import com.walid.chat.core.FirestoreProvider
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.ui.theme.Background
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun AuthScreen(
    auth: FirebaseAuth?,
    setupError: String? = null,
    appLanguage: AppLanguage = LocalAppLanguage.current,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    onClearSetupError: (() -> Unit)? = null,
    onSignedIn: ((FirebaseUser) -> Unit)? = null,
    onEnterLocalPreview: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current

    var isRegisterMode by remember { mutableStateOf(false) }
    var displayNameInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf(AuthCredentialsPreferences.getEmail(context)) }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var rememberEmail by remember { mutableStateOf(AuthCredentialsPreferences.isRemembered(context)) }

    var busy by remember { mutableStateOf(false) }
    var message by remember(setupError) { mutableStateOf(setupError.takeIf { auth != null }) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var showCreateAccountSuggestion by remember { mutableStateOf(false) }

    fun submitEmailAuth() {
        if (busy) return
        if (auth == null) { message = strings.authReleaseUnconfiguredNotice; return }
        onClearSetupError?.invoke()
        showCreateAccountSuggestion = false
        infoMessage = null

        val cleanEmail = emailInput.trim().lowercase()
        val cleanName = displayNameInput.trim()

        if (!InputSanitizer.isValidEmail(cleanEmail)) {
            message = strings.authGmailOnlyError
            return
        }
        if (passwordInput.length < 6) {
            message = strings.authInvalidEmailOrPassword
            return
        }
        if (isRegisterMode && cleanName.length < 2) {
            message = strings.authNeedDisplayName
            return
        }
        if (!NetworkMonitor.isOnline(context)) {
            message = strings.mediaErrorOffline
            return
        }

        busy = true
        message = null
        scope.launch {
            try {
                runCatching { auth.setLanguageCode(appLanguage.code) }
                val result = withTimeout(20_000L) {
                    if (isRegisterMode) auth.createUserWithEmailAndPassword(cleanEmail, passwordInput).await()
                    else auth.signInWithEmailAndPassword(cleanEmail, passwordInput).await()
                }
                val user = result.user ?: error(strings.academyServerErrorFallback)
                withContext(NonCancellable) {
                    if (isRegisterMode) withTimeoutOrNull(5000L) {
                        runCatching { user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(cleanName.take(60)).build()).await() }
                    }
                    AuthCredentialsPreferences.save(context, cleanEmail, rememberEmail)
                }
                onSignedIn?.invoke(user)
            } catch (_: TimeoutCancellationException) {
                message = strings.academyServerErrorFallback
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                if (error is FirebaseAuthInvalidCredentialsException) {
                    Log.w("Auth", "Email credentials rejected: ${error.errorCode}")
                    if (!isRegisterMode) {
                        showCreateAccountSuggestion = true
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
                busy = false
            }
        }
    }

    fun sendPasswordReset() {
        if (busy) return
        if (auth == null) { message = strings.authReleaseUnconfiguredNotice; return }
        onClearSetupError?.invoke()
        infoMessage = null

        val cleanEmail = emailInput.trim()
        if (!InputSanitizer.isValidEmail(cleanEmail)) {
            message = strings.authGmailOnlyError
            return
        }
        if (!NetworkMonitor.isOnline(context)) {
            message = strings.mediaErrorOffline
            return
        }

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
                busy = false
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Blue.copy(alpha = 0.14f),
                        Background,
                        Purple.copy(alpha = 0.08f)
                    )
                )
            )
            .safeDrawingPadding()
    ) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .padding(top = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    shadowElevation = 4.dp,
                    modifier = Modifier.size(88.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.imi_launcher_logo_1795691721103),
                        contentDescription = strings.appName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(24.dp))
                    )
                }

                Text(
                    text = strings.appName,
                    color = TextPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("auth_brand_balloon")
                )

                Text(
                    text = if (isRegisterMode) strings.authRegisterTab else strings.authSignInTab,
                    color = TextMuted,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("auth_screen_title")
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (auth == null && onEnterLocalPreview != null) {
                    val unconfiguredText = if (isDebugBuild) {
                        strings.authDebugUnconfiguredNotice
                    } else {
                        strings.authReleaseUnconfiguredNotice
                    }
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_unconfigured_notice")
                    ) {
                        Text(
                            text = unconfiguredText,
                            color = TextMuted,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                    if (onEnterLocalPreview != null) {
                        Button(
                            onClick = onEnterLocalPreview,
                            colors = ButtonDefaults.buttonColors(containerColor = Blue),
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("auth_enter_local_preview_button")
                        ) {
                            Text(
                                text = strings.localPreviewExploreBtn,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    infoMessage?.let { positiveText ->
                        Surface(
                            color = Teal.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Teal.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = positiveText,
                                color = Teal,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(14.dp)
                                    .testTag("auth_info_message")
                            )
                        }
                    }

                    message?.let { statusText ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                                if (showCreateAccountSuggestion && !isRegisterMode) {
                                    TextButton(
                                        onClick = {
                                            isRegisterMode = true
                                            showCreateAccountSuggestion = false
                                            message = null
                                            infoMessage = null
                                            onClearSetupError?.invoke()
                                        },
                                        enabled = !busy,
                                        modifier = Modifier.testTag("auth_switch_to_register_button")
                                    ) {
                                        Text(
                                            text = strings.authRegisterTab,
                                            color = Blue,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        color = ImiSurface,
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TabRow(
                                selectedTabIndex = if (isRegisterMode) 1 else 0,
                                containerColor = SurfaceRaised
                            ) {
                                Tab(
                                    selected = !isRegisterMode,
                                    onClick = {
                                        if (!busy) {
                                            isRegisterMode = false
                                            message = null
                                            infoMessage = null
                                            onClearSetupError?.invoke()
                                        }
                                    },
                                    modifier = Modifier.testTag("auth_sign_in_tab"),
                                    text = {
                                        Text(
                                            text = strings.authSignInTab,
                                            fontWeight = if (!isRegisterMode) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                )
                                Tab(
                                    selected = isRegisterMode,
                                    onClick = {
                                        if (!busy) {
                                            isRegisterMode = true
                                            message = null
                                            infoMessage = null
                                            onClearSetupError?.invoke()
                                        }
                                    },
                                    modifier = Modifier.testTag("auth_register_tab"),
                                    text = {
                                        Text(
                                            text = strings.authRegisterTab,
                                            fontWeight = if (isRegisterMode) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                )
                            }

                            AnimatedVisibility(visible = isRegisterMode) {
                                OutlinedTextField(
                                    value = displayNameInput,
                                    onValueChange = {
                                        displayNameInput = it.take(60)
                                        message = null
                                    },
                                    label = { Text(strings.authDisplayNameHint) },
                                    singleLine = true,
                                    enabled = !busy,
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
                                singleLine = true,
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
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
                                singleLine = true,
                                enabled = !busy,
                                visualTransformation = if (showPassword) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            imageVector = if (showPassword) {
                                                Icons.Filled.VisibilityOff
                                            } else {
                                                Icons.Filled.Visibility
                                            },
                                            contentDescription = strings.authPasswordHint,
                                            tint = TextMuted
                                        )
                                    }
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_password_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = rememberEmail,
                                        onCheckedChange = { rememberEmail = it },
                                        enabled = !busy,
                                        modifier = Modifier.testTag("auth_remember_checkbox")
                                    )
                                    Text(
                                        text = strings.authRememberEmail,
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                                if (!isRegisterMode) {
                                    TextButton(
                                        onClick = { sendPasswordReset() },
                                        enabled = !busy,
                                        modifier = Modifier.testTag("auth_forgot_password_button")
                                    ) {
                                        Text(
                                            text = strings.authForgotPassword,
                                            color = Blue,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = { submitEmailAuth() },
                                enabled = !busy,
                                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("auth_submit_button")
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        color = Color.White,
                                        strokeWidth = 2.5.dp
                                    )
                                } else {
                                    Text(
                                        text = if (isRegisterMode) strings.authSubmitRegister else strings.authSubmitSignIn,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }
                    }

                }
            }
        }
    }
}

internal suspend fun finalizeSignedInUser(
    context: Context,
    user: FirebaseUser,
    fallbackSenderName: String
): Boolean {
    val userEmail = user.email.orEmpty()
    if (userEmail.isNotBlank()) {
        if (AuthCredentialsPreferences.isRemembered(context)) AuthCredentialsPreferences.save(context, userEmail, true)
    }
    val name = user.displayName?.takeIf { it.isNotBlank() }
        ?: userEmail.substringBefore("@").takeIf { it.isNotBlank() }
        ?: fallbackSenderName
    return withContext(NonCancellable) {
        withTimeoutOrNull(4_500L) {
            runCatching {
                ensureUserProfileDocuments(
                    context = context,
                    user = user,
                    preferredName = name.take(60),
                )
            }.getOrDefault(false)
        } ?: false
    }
}

private suspend fun ensureUserProfileDocuments(
    context: Context,
    user: FirebaseUser,
    preferredName: String,
): Boolean {
    return withTimeoutOrNull(4_000L) {
        val db = FirestoreProvider.get(context)
        val now = FieldValue.serverTimestamp()
        val safeName = preferredName.trim().let { if (it.length < 2) "IMI User" else it.take(60) }
        val userRef = db.collection("users").document(user.uid)
        val publicRef = db.collection("publicProfiles").document(user.uid)

        val userDoc = runCatching { userRef.get().await() }
            .getOrElse { runCatching { userRef.get(Source.CACHE).await() }.getOrNull() }
        val publicDoc = runCatching { publicRef.get().await() }
            .getOrElse { runCatching { publicRef.get(Source.CACHE).await() }.getOrNull() }

        val batch = db.batch()
        var hasWrites = false
        var phonePromptDone = PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, user.uid)

        if (userDoc == null || !userDoc.exists()) {
            val userPayload = linkedMapOf<String, Any>(
                "displayName" to safeName,
                "city" to "",
                "updatedAt" to now
            )
            batch.set(userRef, userPayload, SetOptions.merge())
            hasWrites = true
        } else {
            val remoteCompleted = userDoc.getBoolean("phonePromptCompleted") == true
            val remoteHash = userDoc.getString("phoneHash").orEmpty()
            if (remoteCompleted || remoteHash.isNotBlank()) {
                PhoneDirectoryPreferences.markPhonePromptCompleted(context, user.uid)
                phonePromptDone = true
            }
        }

        if (publicDoc == null || !publicDoc.exists()) {
            val existingName = userDoc?.getString("displayName")?.trim()?.takeIf { it.length >= 2 } ?: safeName
            val existingCity = userDoc?.getString("city").orEmpty().take(80)
            val searchTokens = com.walid.chat.core.ProfileSearchMatcher.buildSearchTokens(existingName, "")
            batch.set(
                publicRef,
                mapOf(
                    "uid" to user.uid,
                    "displayName" to existingName,
                    "city" to existingCity,
                    "searchTokens" to searchTokens,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )
            hasWrites = true
        }


        if (hasWrites) batch.commit().await()
        phonePromptDone
    } ?: PhoneDirectoryPreferences.hasCompletedPhonePrompt(context, user.uid)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
