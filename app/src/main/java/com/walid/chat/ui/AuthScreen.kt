package com.walid.chat.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.util.Log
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthWebException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.walid.chat.BuildConfig
import com.walid.chat.R
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AuthCredentialsPreferences
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.ui.theme.Background
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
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
    onEnterLocalPreview: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current

    var busy by remember { mutableStateOf(false) }
    var message by remember(setupError) { mutableStateOf(setupError) }
    var showRecoveryActions by remember { mutableStateOf(false) }

    LaunchedEffect(auth) {
        if (auth == null || auth.currentUser != null || !setupError.isNullOrBlank()) return@LaunchedEffect
        if (!NetworkMonitor.isOnline(context)) return@LaunchedEffect
        val activity = context.findActivity() ?: return@LaunchedEffect
        val clientId = googleWebClientId(context)
        if (!isValidWebClientId(context, clientId)) return@LaunchedEffect

        try {
            val credentialManager = CredentialManager.create(activity)
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(true)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()
            val response = credentialManager.getCredential(activity, request)
            val cred = response.credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                busy = true
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val result = withTimeout(15_000L) {
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                }
                val user = result.user
                if (user != null && !user.isAnonymous) {
                    finalizeSignedInGoogleUser(
                        context = context,
                        user = user,
                        fallbackSenderName = strings.notifDefaultSenderName
                    )
                } else if (user?.isAnonymous == true) {
                    auth.signOut()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("Auth", "Silent auto sign-in skipped: ${e.message}")
        } finally {
            busy = false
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
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    shadowElevation = 4.dp,
                    modifier = Modifier.size(92.dp)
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
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("auth_brand_balloon")
                )

                Text(
                    text = strings.authSignInTab,
                    color = TextMuted,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("auth_screen_title")
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (auth == null) {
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
                                if (showRecoveryActions && statusText == strings.authGoogleNoAccount) {
                                    TextButton(
                                        onClick = {
                                            val opened = runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_ADD_ACCOUNT).apply {
                                                        putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google"))
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                )
                                            }.isSuccess
                                            if (!opened) {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_SYNC_SETTINGS).apply {
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.testTag("auth_add_google_account_button")
                                    ) {
                                        Text(
                                            text = strings.authAddGoogleAccountBtn,
                                            color = Blue,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            if (!NetworkMonitor.isOnline(context)) {
                                message = strings.mediaErrorOffline
                                return@OutlinedButton
                            }
                            val activity = context.findActivity()
                            if (activity == null) {
                                message = strings.authGoogleNoAccount
                                return@OutlinedButton
                            }
                            val clientId = googleWebClientId(context)
                            if (!isValidWebClientId(context, clientId)) {
                                message = strings.academyServerErrorFallback
                                return@OutlinedButton
                            }

                            busy = true
                            message = null
                            showRecoveryActions = false
                            scope.launch {
                                try {
                                    val credentialManager = CredentialManager.create(activity)
                                    val signInOption = GetSignInWithGoogleOption.Builder(
                                        serverClientId = clientId
                                    ).build()
                                    val request = GetCredentialRequest.Builder()
                                        .addCredentialOption(signInOption)
                                        .build()
                                    val response = credentialManager.getCredential(activity, request)
                                    val cred = response.credential
                                    if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                                        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                                        val result = withTimeout(15_000L) {
                                            auth.signInWithCredential(
                                                GoogleAuthProvider.getCredential(token, null)
                                            ).await()
                                        }
                                        val user = result.user ?: error(strings.academyServerErrorFallback)
                                        if (user.isAnonymous) {
                                            auth.signOut()
                                            error(strings.authSessionExpiredNotice)
                                        }
                                        finalizeSignedInGoogleUser(
                                            context = context,
                                            user = user,
                                            fallbackSenderName = strings.notifDefaultSenderName
                                        )
                                    } else {
                                        showRecoveryActions = true
                                        message = strings.authGoogleNoAccount
                                    }
                                } catch (_: TimeoutCancellationException) {
                                    showRecoveryActions = true
                                    message = strings.academyServerErrorFallback
                                } catch (e: GetCredentialCancellationException) {
                                    Log.w("Auth", "Google Sign-In cancelled or dismissed: ${e.message}", e)
                                    showRecoveryActions = false
                                    message = null
                                } catch (e: NoCredentialException) {
                                    Log.w("Auth", "No Google credentials found; falling back to browser Google OAuth: ${e.message}", e)
                                    showRecoveryActions = true
                                    val browserError = signInWithBrowserGoogleProvider(
                                        activity = activity,
                                        auth = auth,
                                        context = context,
                                        fallbackSenderName = strings.notifDefaultSenderName,
                                        anonymousRejectedMessage = strings.authSessionExpiredNotice,
                                        unavailableFallback = strings.authGoogleNoAccount,
                                        appLanguage = appLanguage
                                    )
                                    if (browserError != null) {
                                        message = browserError
                                    }
                                } catch (e: GetCredentialException) {
                                    Log.w("Auth", "Credential Manager error; falling back to browser Google OAuth: ${e.message}", e)
                                    showRecoveryActions = true
                                    val browserError = signInWithBrowserGoogleProvider(
                                        activity = activity,
                                        auth = auth,
                                        context = context,
                                        fallbackSenderName = strings.notifDefaultSenderName,
                                        anonymousRejectedMessage = strings.authSessionExpiredNotice,
                                        unavailableFallback = strings.academyServerErrorFallback,
                                        appLanguage = appLanguage
                                    )
                                    if (browserError != null) {
                                        message = browserError
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (error: Exception) {
                                    if (isAuthCancellation(error)) {
                                        Log.w("Auth", "Google Sign-In cancelled or dismissed: ${error.message}")
                                        showRecoveryActions = false
                                        message = null
                                    } else {
                                        Log.e("Auth", "Google Sign-In failed", error)
                                        showRecoveryActions = true
                                        message = ServerErrorMapper.toLocalizedMessage(error, appLanguage)
                                    }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = ImiSurface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("auth_google_sign_in_button")
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = Blue,
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    color = Blue,
                                    shape = CircleShape,
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "G",
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.sp
                                        )
                                    }
                                }
                                Text(
                                    text = strings.authWithGoogle,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun signInWithBrowserGoogleProvider(
    activity: Activity,
    auth: FirebaseAuth,
    context: Context,
    fallbackSenderName: String,
    anonymousRejectedMessage: String,
    unavailableFallback: String,
    appLanguage: AppLanguage
): String? {
    return try {
        val provider = OAuthProvider.newBuilder("google.com")
            .addCustomParameter("prompt", "select_account")
            .build()
        val result = (auth.pendingAuthResult ?: auth.startActivityForSignInWithProvider(activity, provider))
            .await()
        val user = result.user ?: return unavailableFallback
        if (user.isAnonymous) {
            auth.signOut()
            return anonymousRejectedMessage
        }
        finalizeSignedInGoogleUser(
            context = context,
            user = user,
            fallbackSenderName = fallbackSenderName
        )
        null
    } catch (e: CancellationException) {
        throw e
    } catch (error: Exception) {
        if (isAuthCancellation(error)) {
            Log.w("Auth", "Browser Google OAuth canceled by user: ${error.message}")
            null
        } else {
            Log.e("Auth", "Browser Google OAuth failed", error)
            ServerErrorMapper.toLocalizedMessage(error, appLanguage, fallback = unavailableFallback)
        }
    }
}

private fun isAuthCancellation(error: Throwable?): Boolean {
    if (error == null) return false
    val causes = generateSequence(error) { it.cause }.toList()
    return causes.any { cause ->
        cause is GetCredentialCancellationException ||
            cause is FirebaseAuthWebException ||
            cause.message?.contains("canceled by the user", ignoreCase = true) == true ||
            cause.message?.contains("cancelled", ignoreCase = true) == true ||
            cause.message?.contains("canceled", ignoreCase = true) == true
    }
}

private suspend fun finalizeSignedInGoogleUser(
    context: Context,
    user: FirebaseUser,
    fallbackSenderName: String
) {
    val userEmail = user.email.orEmpty()
    if (userEmail.isNotBlank()) {
        AuthCredentialsPreferences.save(context, userEmail, true)
    }
    val name = user.displayName?.takeIf { it.isNotBlank() }
        ?: userEmail.substringBefore("@").ifBlank { fallbackSenderName }.take(60)
    withContext(NonCancellable) {
        withTimeoutOrNull(2_500L) {
            runCatching {
                ensureUserProfileDocuments(
                    context = context,
                    user = user,
                    preferredName = name,
                    forceWriteProfile = false
                )
            }
        }
    }
}

private fun googleWebClientId(context: Context): String {
    val resourceId = context.resources.getIdentifier(
        "default_web_client_id",
        "string",
        context.packageName
    )
    return if (resourceId == 0) "" else runCatching {
        context.getString(resourceId)
    }.getOrDefault("")
}

private fun isValidWebClientId(context: Context, clientId: String): Boolean {
    if (clientId.isBlank() || clientId.startsWith("preview-dummy")) return false
    return context.resources.getIdentifier("google_app_id", "string", context.packageName) != 0
}

private suspend fun ensureUserProfileDocuments(
    context: Context,
    user: FirebaseUser,
    preferredName: String,
    forceWriteProfile: Boolean
) {
    withTimeoutOrNull(3_000L) {
        val db = com.walid.chat.core.FirestoreProvider.get(context)
        val now = FieldValue.serverTimestamp()
        val safeName = preferredName.trim().let { if (it.length < 2) "IMI User" else it.take(60) }
        val userRef = db.collection("users").document(user.uid)
        val publicRef = db.collection("publicProfiles").document(user.uid)
        if (forceWriteProfile) {
            val batch = db.batch()
            batch.set(
                userRef,
                mapOf(
                    "displayName" to safeName,
                    "city" to "",
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )
            batch.set(
                publicRef,
                mapOf(
                    "uid" to user.uid,
                    "displayName" to safeName,
                    "city" to "",
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )
            batch.commit().await()
        } else {
            val userDoc = runCatching { userRef.get().await() }
                .getOrElse { runCatching { userRef.get(Source.CACHE).await() }.getOrNull() }
            val publicDoc = runCatching { publicRef.get().await() }
                .getOrElse { runCatching { publicRef.get(Source.CACHE).await() }.getOrNull() }
            val batch = db.batch()
            var hasWrites = false
            if (userDoc == null || !userDoc.exists()) {
                batch.set(
                    userRef,
                    mapOf(
                        "displayName" to safeName,
                        "city" to "",
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                )
                hasWrites = true
            }
            if (publicDoc == null || !publicDoc.exists()) {
                val existingName = userDoc?.getString("displayName")?.trim()?.takeIf { it.length >= 2 } ?: safeName
                val existingCity = userDoc?.getString("city").orEmpty().take(80)
                batch.set(
                    publicRef,
                    mapOf(
                        "uid" to user.uid,
                        "displayName" to existingName,
                        "city" to existingCity,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                )
                hasWrites = true
            }
            if (hasWrites) batch.commit().await()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
