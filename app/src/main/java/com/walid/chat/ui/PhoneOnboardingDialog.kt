package com.walid.chat.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.tasks.await
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private val presetCountryCodes = listOf("+212", "+213", "+216", "+20", "+966", "+971")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneOnboardingDialog(
    initialPhone: String = "",
    userEmail: String = "",
    isFirstTimePrompt: Boolean = true,
    onSavePhone: (String) -> Unit,
    onSkip: () -> Unit = {},
    onSignOut: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val initialDetectedPrefix = remember(initialPhone) {
        val trimmed = initialPhone.trim()
        presetCountryCodes
            .sortedByDescending { it.length }
            .firstOrNull { trimmed.startsWith(it) }
            ?: "+212"
    }
    var selectedCode by remember(initialPhone) { mutableStateOf(initialDetectedPrefix) }
    var localNumber by remember(initialPhone, initialDetectedPrefix) {
        mutableStateOf(
            initialPhone.trim()
                .removePrefix(initialDetectedPrefix)
                .removePrefix("+")
                .trim()
        )
    }
    var validationError by remember { mutableStateOf<String?>(null) }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var smsCodeInput by remember { mutableStateOf("") }
    var waitingForSmsCode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (!isFirstTimePrompt && !waitingForSmsCode) {
                onSkip()
            }
        },
        containerColor = ImiSurface,
        icon = {
            Surface(
                color = Teal.copy(alpha = 0.16f),
                shape = CircleShape,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Phone,
                    contentDescription = strings.phoneSettingsTitle,
                    tint = Teal,
                    modifier = Modifier.padding(12.dp)
                )
            }
        },
        title = {
            Text(
                text = if (waitingForSmsCode) "أدخل رمز التحقق (SMS)" else strings.phoneOnboardingTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!waitingForSmsCode) {
                    Text(
                        text = strings.phoneOnboardingBody,
                        color = TextMuted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    if (userEmail.isNotBlank()) {
                        Surface(
                            color = Teal.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Teal.copy(alpha = 0.30f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = null, tint = Teal, modifier = Modifier.size(16.dp))
                                Text(
                                    text = userEmail,
                                    color = Teal,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Text(
                        text = strings.phoneOnboardingMandatoryNote,
                        color = TextMuted,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        presetCountryCodes.forEach { code ->
                            FilterChip(
                                selected = selectedCode == code,
                                onClick = { selectedCode = code },
                                label = { Text(code, fontSize = 11.sp) }
                            )
                        }
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, DividerColor)
                            ) {
                                Text(
                                    text = selectedCode,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 15.dp)
                                )
                            }
                            OutlinedTextField(
                                value = localNumber,
                                onValueChange = {
                                    localNumber = it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '+' }.take(18)
                                    validationError = null
                                },
                                label = { Text(strings.phoneOnboardingLabel) },
                                placeholder = { Text(strings.phoneOnboardingPlaceholder) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("phone_onboarding_input")
                            )
                        }
                    }
                } else {
                    Text(
                        text = "أدخل رمز التحقق المكون من 6 أرقام المرسل إلى هاتفك عبر Firebase Phone Auth SMS.",
                        color = TextMuted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    OutlinedTextField(
                        value = smsCodeInput,
                        onValueChange = {
                            smsCodeInput = it.filter { ch -> ch.isDigit() }.take(6)
                            validationError = null
                        },
                        label = { Text("رمز التحقق SMS") },
                        placeholder = { Text("123456") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_sms_code_input")
                    )
                }

                if (busy) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp), color = Teal)
                    }
                }

                validationError?.let {
                    Text(it, color = ErrorColor, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    val full = PhoneDirectoryPreferences.combineWithCountryCode(localNumber, selectedCode)
                    if (full.isBlank()) {
                        validationError = strings.phoneOnboardingInvalid
                        return@Button
                    }
                    val activity = context.findActivity()
                    if (activity == null) {
                        validationError = "تعذر العثور على نشاط الجهاز لبدء التحقق عبر SMS."
                        return@Button
                    }
                    busy = true
                    validationError = null

                    suspend fun linkOrVerifyPhoneCredential(credential: PhoneAuthCredential) {
                        val firebaseUser = FirebaseAuth.getInstance().currentUser
                        if (firebaseUser == null) {
                            FirebaseAuth.getInstance().signInWithCredential(credential).await()
                            onSavePhone(full)
                            return
                        }
                        val existingE164 = PhoneDirectoryPreferences.normalizeToE164(firebaseUser.phoneNumber.orEmpty())
                        if (existingE164 == full) {
                            onSavePhone(full)
                            return
                        }
                        firebaseUser.linkWithCredential(credential).await()
                        onSavePhone(full)
                    }

                    fun mapPhoneLinkError(err: Throwable, isSmsSubmit: Boolean): String = when (err) {
                        is FirebaseAuthUserCollisionException ->
                            "رقم الهاتف هذا مرتبط بالفعل بحساب آخر. استخدم رقماً آخر أو سجّل الدخول بالحساب المرتبط به."
                        is FirebaseAuthInvalidCredentialsException ->
                            "رمز التحقق غير صحيح أو منتهي الصلاحية."
                        else -> if (isSmsSubmit) {
                            "تعذر إتمام ربط رقم الهاتف: ${err.localizedMessage ?: "خطأ غير متوقع"}"
                        } else {
                            "فشل التحقق التلقائي: ${err.localizedMessage ?: "خطأ غير متوقع"}"
                        }
                    }

                    if (!waitingForSmsCode) {
                        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                                scope.launch {
                                    runCatching {
                                        linkOrVerifyPhoneCredential(credential)
                                    }.onFailure { err ->
                                        val currentPhone = PhoneDirectoryPreferences.normalizeToE164(
                                            FirebaseAuth.getInstance().currentUser?.phoneNumber.orEmpty()
                                        )
                                        if (currentPhone == full) {
                                            onSavePhone(full)
                                        } else {
                                            validationError = mapPhoneLinkError(err, isSmsSubmit = false)
                                        }
                                    }
                                    busy = false
                                }
                            }

                            override fun onVerificationFailed(e: FirebaseException) {
                                busy = false
                                validationError = "فشل التحقق عبر SMS: ${e.localizedMessage ?: "تحقق من الرقم والاتصال"}"
                            }

                            override fun onCodeSent(
                                vId: String,
                                token: PhoneAuthProvider.ForceResendingToken
                            ) {
                                verificationId = vId
                                waitingForSmsCode = true
                                busy = false
                            }
                        }

                        val options = PhoneAuthOptions.newBuilder(FirebaseAuth.getInstance())
                            .setPhoneNumber(full)
                            .setTimeout(60L, TimeUnit.SECONDS)
                            .setActivity(activity)
                            .setCallbacks(callbacks)
                            .build()
                        PhoneAuthProvider.verifyPhoneNumber(options)
                    } else {
                        val vId = verificationId
                        val code = smsCodeInput.trim()
                        if (vId.isNullOrBlank() || code.length < 6) {
                            validationError = "أدخل رمز تحقق صالحاً مكوناً من 6 أرقام."
                            busy = false
                            return@Button
                        }
                        scope.launch {
                            runCatching {
                                val credential = PhoneAuthProvider.getCredential(vId, code)
                                linkOrVerifyPhoneCredential(credential)
                            }.onFailure { err ->
                                val currentPhone = PhoneDirectoryPreferences.normalizeToE164(
                                    FirebaseAuth.getInstance().currentUser?.phoneNumber.orEmpty()
                                )
                                if (currentPhone == full) {
                                    onSavePhone(full)
                                } else {
                                    validationError = mapPhoneLinkError(err, isSmsSubmit = true)
                                }
                            }
                            busy = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                modifier = Modifier.testTag("phone_onboarding_save_button")
            ) {
                Text(
                    text = if (waitingForSmsCode) "تأكيد الرمز" else strings.phoneOnboardingSaveBtn,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            if (waitingForSmsCode) {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        waitingForSmsCode = false
                        verificationId = null
                        smsCodeInput = ""
                        validationError = null
                    },
                    modifier = Modifier.testTag("phone_onboarding_change_number_button")
                ) {
                    Text(strings.edit, color = TextMuted)
                }
            } else if (isFirstTimePrompt) {
                if (onSignOut != null) {
                    TextButton(
                        enabled = !busy,
                        onClick = onSignOut,
                        modifier = Modifier.testTag("phone_onboarding_signout_button")
                    ) {
                        Text(strings.signOutBtn, color = ErrorColor)
                    }
                }
            } else {
                TextButton(
                    enabled = !busy,
                    onClick = onSkip,
                    modifier = Modifier.testTag("phone_onboarding_skip_button")
                ) {
                    Text(strings.cancel, color = TextMuted)
                }
            }
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
