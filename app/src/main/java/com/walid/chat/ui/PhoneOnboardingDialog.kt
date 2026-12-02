package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary

private val presetCountryCodes = listOf("+212", "+213", "+216", "+20", "+966", "+971")

@Composable
internal fun PhoneOnboardingDialog(
    initialPhone: String = "",
    isFirstTimePrompt: Boolean = true,
    onSavePhone: (String) -> Unit,
    onSkip: () -> Unit
) {
    var selectedCode by remember { mutableStateOf("+212") }
    var localNumber by remember(initialPhone) {
        mutableStateOf(
            initialPhone.removePrefix("+212")
                .removePrefix("+")
                .trim()
        )
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onSkip,
        containerColor = ImiSurface,
        icon = {
            Surface(
                color = Teal.copy(alpha = 0.16f),
                shape = CircleShape,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Phone,
                    contentDescription = "رقم الهاتف",
                    tint = Teal,
                    modifier = Modifier.padding(12.dp)
                )
            }
        },
        title = {
            Text(
                text = if (isFirstTimePrompt) "مرحباً بك في IMI" else "رقم هاتفك للتواصل",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "أضف رقم هاتفك لتسهيل التعرّف على أصدقائك المسجلين في جهات الاتصال ومطابقتهم في المحادثات والمكالمات (يُطلب في أول دخول فقط).",
                    color = TextMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presetCountryCodes.take(3).forEach { code ->
                        FilterChip(
                            selected = selectedCode == code,
                            onClick = { selectedCode = code },
                            label = { Text(code, fontSize = 11.sp) }
                        )
                    }
                }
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
                            localNumber = it.filter { ch -> ch.isDigit() || ch == ' ' }.take(15)
                            validationError = null
                        },
                        label = { Text("رقم الهاتف") },
                        placeholder = { Text("612345678") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("phone_onboarding_input")
                    )
                }
                validationError?.let {
                    Text(it, color = ErrorColor, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val digits = localNumber.filter { it.isDigit() }.trimStart('0')
                    if (digits.length < 7) {
                        validationError = "أدخل رقم هاتف صحيحاً (7 أرقام على الأقل)."
                        return@Button
                    }
                    val full = PhoneDirectoryPreferences.normalizePhone("$selectedCode$digits")
                    onSavePhone(full)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Teal),
                modifier = Modifier.testTag("phone_onboarding_save_button")
            ) {
                Text("حفظ الرقم", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSkip,
                modifier = Modifier.testTag("phone_onboarding_skip_button")
            ) {
                Text(if (isFirstTimePrompt) "تخطي الآن" else "إلغاء", color = TextMuted)
            }
        }
    )
}
