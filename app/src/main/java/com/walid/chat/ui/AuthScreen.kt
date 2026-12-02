package com.walid.chat.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.walid.chat.BuildConfig
import com.walid.chat.R
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.AuthCredentialsPreferences
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.NetworkMonitor
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.ui.theme.Background
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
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
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeChange: (AppThemeMode) -> Unit = {},
    isDebugBuild: Boolean = BuildConfig.DEBUG
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var registering by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(AuthCredentialsPreferences.getEmail(context)) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember(setupError) { mutableStateOf(setupError) }
    var isSuccessMessage by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var resetEmail by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            color = ImiSurface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, DividerColor),
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Blue,
                        shape = CircleShape,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .size(84.dp)
                            .testTag("auth_brand_balloon")
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.auth_title),
                                color = Color.White,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                if (auth == null) {
                    val unconfiguredText = if (isDebugBuild) {
                        "تسجيل الدخول بالبريد الإلكتروني غير متاح في هذه المعاينة لأن ملف إعداد Firebase (google-services.json) لم يصل إلى التطبيق. لن يتم إنشاء حساب محلي وهمي."
                    } else {
                        "تعذّر الاتصال، حاول لاحقاً"
                    }
                    Surface(
                        color = SurfaceRaised,
                        shape = RoundedCornerShape(14.dp),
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
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    if (registering) {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it.take(60) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_display_name_input"),
                            singleLine = true,
                            label = { Text("الاسم الظاهر") },
                            enabled = !busy
                        )
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_email_input"),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        label = { Text("بريد Gmail الإلكتروني") },
                        enabled = !busy
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_password_input"),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("كلمة المرور") },
                        enabled = !busy
                    )
                    Button(
                        onClick = {
                            if (busy) return@Button
                            val cleanEmail = email.trim()
                            val cleanName = displayName.trim()
                            if (!InputSanitizer.isValidEmail(cleanEmail) || password.length < 6 ||
                                (registering && cleanName.length < 2)
                            ) {
                                isSuccessMessage = false
                                message = if (registering) {
                                    "أدخل بريداً صحيحاً واسماً من حرفين على الأقل وكلمة مرور من 6 أحرف."
                                } else {
                                    "أدخل بريداً صحيحاً وكلمة مرور من 6 أحرف على الأقل."
                                }
                                return@Button
                            }
                            if (!InputSanitizer.isGmailAddress(cleanEmail)) {
                                isSuccessMessage = false
                                message = "يُسمح فقط باستخدام بريد Gmail (@gmail.com). لا يمكن التسجيل ببريد آخر."
                                return@Button
                            }
                            if (!NetworkMonitor.isOnline(context)) {
                                isSuccessMessage = false
                                message = "الخادم غير متاح حالياً: لا يوجد اتصال بالإنترنت."
                                return@Button
                            }
                            busy = true
                            message = null
                            isSuccessMessage = false
                            val submittedPassword = password
                            scope.launch {
                                try {
                                    val result = withTimeout(15_000L) {
                                        if (registering) {
                                            auth.createUserWithEmailAndPassword(cleanEmail, submittedPassword).await()
                                        } else {
                                            auth.signInWithEmailAndPassword(cleanEmail, submittedPassword).await()
                                        }
                                    }
                                    val user = result.user ?: error("لم يُرجع Firebase حساباً صالحاً.")
                                    if (user.isAnonymous) {
                                        auth.signOut()
                                        error("الحسابات المجهولة غير مسموحة؛ يرجى تسجيل الدخول بحساب Gmail.")
                                    }
                                    val name = if (registering) {
                                        cleanName
                                    } else {
                                        user.displayName?.takeIf { it.isNotBlank() }
                                            ?: cleanEmail.substringBefore("@").ifBlank { "مستخدم" }.take(60)
                                    }
                                    if (registering) {
                                        var verificationSent = false
                                        withContext(NonCancellable) {
                                            withTimeoutOrNull(3_000L) {
                                                runCatching {
                                                    user.updateProfile(
                                                        UserProfileChangeRequest.Builder().setDisplayName(name).build()
                                                    ).await()
                                                }
                                            }
                                            val sendResult = withTimeoutOrNull(10_000L) {
                                                runCatching { user.sendEmailVerification().await() }
                                            }
                                            verificationSent = sendResult?.isSuccess == true
                                            runCatching { auth.signOut() }
                                        }
                                        AuthCredentialsPreferences.save(context, cleanEmail, true)
                                        password = ""
                                        registering = false
                                        isSuccessMessage = verificationSent
                                        message = if (verificationSent) {
                                            "تم إنشاء الحساب وإرسال رابط التفعيل إلى $cleanEmail. افتح رسالة Gmail واضغط على رابط التأكيد ثم اضغط «دخول»."
                                        } else {
                                            "تم إنشاء الحساب بنجاح، لكن تعذر إرسال رابط التفعيل الآن. اضغط «دخول» لإعادة إرسال الرابط."
                                        }
                                    } else {
                                        withTimeoutOrNull(6_000L) {
                                            runCatching { user.reload().await() }
                                        }
                                        val verifiedUser = auth.currentUser ?: user
                                        if (!InputSanitizer.isGmailAddress(verifiedUser.email.orEmpty())) {
                                            auth.signOut()
                                            isSuccessMessage = false
                                            message = "يُسمح فقط بتسجيل الدخول ببريد Gmail (@gmail.com)."
                                            return@launch
                                        }
                                        if (!verifiedUser.isEmailVerified) {
                                            withTimeoutOrNull(8_000L) {
                                                runCatching { verifiedUser.sendEmailVerification().await() }
                                            }
                                            auth.signOut()
                                            isSuccessMessage = false
                                            message = "حساب Gmail غير مؤكد بعد. تم إرسال رابط التفعيل إلى $cleanEmail؛ أكّد البريد أولاً ثم أعد تسجيل الدخول."
                                            return@launch
                                        }
                                        AuthCredentialsPreferences.save(context, cleanEmail, true)
                                        password = ""
                                        withContext(NonCancellable) {
                                            withTimeoutOrNull(2_500L) {
                                                runCatching {
                                                    ensureUserProfileDocuments(
                                                        context = context,
                                                        user = verifiedUser,
                                                        preferredName = name,
                                                        forceWriteProfile = false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } catch (_: TimeoutCancellationException) {
                                    isSuccessMessage = false
                                    message = "انتهت مهلة الاتصال بالخادم؛ تحقق من الإنترنت ثم أعد المحاولة."
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (error: Exception) {
                                    isSuccessMessage = false
                                    if (registering && isEmailAlreadyInUseError(error)) {
                                        registering = false
                                        message = "هذا البريد مسجل مسبقاً — أدخل كلمة المرور الصحيحة واضغط «دخول»، أو سجّل عبر «المتابعة بحساب Google (Gmail)» أو «نسيت كلمة المرور؟»."
                                    } else {
                                        message = mapAuthError(error, isDebugBuild)
                                    }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("auth_submit_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text(if (registering) "إنشاء الحساب" else "دخول", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!registering) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                resetEmail = email.trim()
                                showResetDialog = true
                            },
                            modifier = Modifier.testTag("auth_forgot_password_button")
                        ) {
                            Text(stringResource(R.string.auth_forgot_password), color = Purple)
                        }
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            registering = !registering
                            message = null
                            isSuccessMessage = false
                        },
                        modifier = Modifier.testTag("auth_toggle_mode_button")
                    ) {
                        Text(
                            if (registering) "لديك حساب؟ سجّل الدخول" else "ليس لديك حساب؟ أنشئ حساباً",
                            color = Blue
                        )
                    }
                    message?.let { statusText ->
                        Surface(
                            color = if (isSuccessMessage) SuccessColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSuccessMessage) SuccessColor else MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = statusText,
                                color = if (isSuccessMessage) SuccessColor else MaterialTheme.colorScheme.error,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier
                                    .padding(12.dp)
                                    .testTag("auth_status_message")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = DividerColor)
                        Text(text = "أو", color = TextMuted, fontSize = 11.sp)
                        HorizontalDivider(modifier = Modifier.weight(1f), color = DividerColor)
                    }

                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            if (!NetworkMonitor.isOnline(context)) {
                                isSuccessMessage = false
                                message = "الخادم غير متاح حالياً: لا يوجد اتصال بالإنترنت."
                                return@OutlinedButton
                            }
                            val activity = context.findActivity()
                            if (activity == null) {
                                isSuccessMessage = false
                                message = "تعذر فتح نافذة اختيار حساب Google."
                                return@OutlinedButton
                            }
                            val clientId = runCatching {
                                val resourceId = context.resources.getIdentifier(
                                    "default_web_client_id",
                                    "string",
                                    context.packageName
                                )
                                if (resourceId == 0) "" else context.getString(resourceId)
                            }.getOrNull().orEmpty()
                            if (clientId.isBlank() || clientId == "preview-dummy.apps.googleusercontent.com") {
                                isSuccessMessage = false
                                message = "إعداد تسجيل الدخول عبر Google غير مكتمل في هذا البناء."
                                return@OutlinedButton
                            }

                            busy = true
                            message = null
                            isSuccessMessage = false
                            scope.launch {
                                try {
                                    val credentialManager = CredentialManager.create(activity)
                                    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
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
                                        val user = result.user ?: error("لم يُرجع Firebase حساباً صالحاً.")
                                        if (user.isAnonymous) {
                                            auth.signOut()
                                            error("الحسابات المجهولة غير مسموحة.")
                                        }
                                        val userEmail = user.email.orEmpty()
                                        if (userEmail.isNotBlank()) {
                                            AuthCredentialsPreferences.save(context, userEmail, true)
                                        }
                                        val name = user.displayName?.takeIf { it.isNotBlank() }
                                            ?: userEmail.substringBefore("@").ifBlank { "مستخدم" }.take(60)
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
                                    } else {
                                        isSuccessMessage = false
                                        message = "نوع بيانات اعتماد Google غير مدعوم."
                                    }
                                } catch (_: TimeoutCancellationException) {
                                    isSuccessMessage = false
                                    message = "انتهت مهلة الاتصال بخادم Google؛ أعد المحاولة."
                                } catch (e: GetCredentialCancellationException) {
                                    Log.w("AuthScreen", "Google Sign-In cancelled or dismissed: ${e.message}", e)
                                } catch (e: NoCredentialException) {
                                    Log.w("AuthScreen", "No Google credentials found: ${e.message}", e)
                                    isSuccessMessage = false
                                    message = "لا يوجد حساب Google (Gmail) مضاف على هذا الجهاز. أضف حساب Gmail أولاً أو استخدم بريد Gmail المؤكد أعلاه."
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (error: Exception) {
                                    Log.e("AuthScreen", "Google Sign-In failed", error)
                                    isSuccessMessage = false
                                    message = mapAuthError(error, isDebugBuild)
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("auth_google_sign_in_button")
                    ) {
                        Text(
                            text = "المتابعة بحساب Google (Gmail)",
                            color = Blue,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (showResetDialog && auth != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) showResetDialog = false },
            title = { Text("استعادة كلمة المرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("أدخل بريدك الإلكتروني لإرسال رابط إعادة تعيين كلمة المرور.", fontSize = 13.sp, color = TextMuted)
                    OutlinedTextField(
                        value = resetEmail,
                        onValueChange = { resetEmail = it },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        label = { Text("البريد الإلكتروني") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_reset_email_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        val clean = resetEmail.trim()
                        if (!InputSanitizer.isValidEmail(clean)) {
                            isSuccessMessage = false
                            message = "أدخل بريداً إلكترونياً صحيحاً لاستعادة كلمة المرور."
                            showResetDialog = false
                            return@TextButton
                        }
                        if (!InputSanitizer.isGmailAddress(clean)) {
                            isSuccessMessage = false
                            message = "يُسمح فقط ببريد Gmail (@gmail.com) لاستعادة كلمة المرور."
                            showResetDialog = false
                            return@TextButton
                        }
                        if (!NetworkMonitor.isOnline(context)) {
                            isSuccessMessage = false
                            message = "الخادم غير متاح حالياً: لا يوجد اتصال بالإنترنت."
                            showResetDialog = false
                            return@TextButton
                        }
                        busy = true
                        scope.launch {
                            try {
                                withTimeout(15_000L) {
                                    auth.sendPasswordResetEmail(clean).await()
                                }
                                isSuccessMessage = true
                                message = "تم إرسال رابط استعادة كلمة المرور إلى $clean."
                            } catch (_: TimeoutCancellationException) {
                                isSuccessMessage = false
                                message = "انتهت مهلة إرسال الرابط؛ تحقق من الاتصال ثم أعد المحاولة."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (err: Exception) {
                                isSuccessMessage = false
                                message = mapAuthError(err, isDebugBuild)
                            } finally {
                                busy = false
                                showResetDialog = false
                            }
                        }
                    },
                    modifier = Modifier.testTag("auth_reset_confirm_button")
                ) { Text(if (busy) "جارٍ الإرسال..." else "إرسال") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showResetDialog = false }) { Text("إلغاء") }
            }
        )
    }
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
        val safeName = preferredName.trim().let { if (it.length < 2) "مستخدم IMI" else it.take(60) }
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

private fun isEmailAlreadyInUseError(error: Throwable): Boolean {
    val causes = generateSequence(error) { it.cause }.toList()
    val authException = causes.filterIsInstance<FirebaseAuthException>().firstOrNull()
    val allMessages = (causes.mapNotNull { it.message } + error.message.orEmpty()).joinToString(" ")
    return causes.any { it is FirebaseAuthUserCollisionException } ||
        authException?.errorCode == "ERROR_EMAIL_ALREADY_IN_USE" ||
        allMessages.contains("already in use", ignoreCase = true) ||
        allMessages.contains("EMAIL_EXISTS", ignoreCase = true)
}

private fun mapAuthError(error: Throwable, isDebugBuild: Boolean = BuildConfig.DEBUG): String {
    val causes = generateSequence(error) { it.cause }.toList()
    val authException = causes.filterIsInstance<FirebaseAuthException>().firstOrNull()
    val allMessages = (causes.mapNotNull { it.message } + error.message.orEmpty()).joinToString(" ")

    val isOperationNotAllowed = authException?.errorCode == "ERROR_OPERATION_NOT_ALLOWED" ||
        allMessages.contains("operation is not allowed", ignoreCase = true) ||
        allMessages.contains("provider is disabled", ignoreCase = true) ||
        allMessages.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
        allMessages.contains("CONFIGURATION_NOT_FOUND", ignoreCase = true)

    if (isOperationNotAllowed) {
        return if (isDebugBuild) {
            "مزوّد الدخول (Email/Password) غير مفعّل في Firebase لمشروع imi-indroid. انتقل إلى Firebase Console ← Authentication ← Sign-in method ← فعّل Email/Password ثم احفظ."
        } else {
            "طريقة تسجيل الدخول هذه غير مفعّلة حالياً."
        }
    }
    return when {
        allMessages.contains("network", ignoreCase = true) ->
            "الخادم غير متاح حالياً: تعذر الاتصال بالإنترنت. تحقق من الشبكة ثم أعد المحاولة."
        isEmailAlreadyInUseError(error) ->
            "هذا البريد مسجل مسبقاً. انتقل إلى تسجيل الدخول."
        allMessages.contains("incorrect", ignoreCase = true) ||
            allMessages.contains("malformed", ignoreCase = true) ||
            allMessages.contains("expired", ignoreCase = true) ||
            allMessages.contains("credential", ignoreCase = true) ||
            allMessages.contains("password", ignoreCase = true) ||
            allMessages.contains("INVALID_LOGIN_CREDENTIALS", ignoreCase = true) ||
            allMessages.contains("invalid-credential", ignoreCase = true) ->
            "بريد Gmail أو كلمة المرور غير صحيحة، أو أن الحساب غير مسجل بكلمة مرور بعد. أنشئ حساباً أولاً أو سجّل الدخول عبر زر Google بالأسفل."
        allMessages.contains("no user record", ignoreCase = true) ->
            "لا يوجد حساب مسجل بهذا البريد الإلكتروني."
        else -> ServerErrorMapper.toArabicMessage(error, "الخادم غير متاح حالياً أو تعذر إكمال العملية.")
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
