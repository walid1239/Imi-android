package com.walid.chat.ui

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private val presetCountryCodes = listOf("+212", "+213", "+216", "+20", "+966", "+971")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneOnboardingDialog(
    initialPhone: String = "",
    isFirstTimePrompt: Boolean = true,
    onSavePhone: (String) -> Unit,
    onSkip: () -> Unit
) {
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
                    contentDescription = strings.phoneSettingsTitle,
                    tint = Teal,
                    modifier = Modifier.padding(12.dp)
                )
            }
        },
        title = {
            Text(
                text = strings.phoneOnboardingTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.phoneOnboardingBody,
                    color = TextMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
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
                                localNumber = it.filter { ch -> ch.isDigit() || ch == ' ' }.take(15)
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
                validationError?.let {
                    Text(it, color = ErrorColor, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val digits = localNumber.filter { it.isDigit() }.trimStart('0')
                    val full = PhoneDirectoryPreferences.normalizeToE164("$selectedCode$digits", selectedCode)
                    if (full.isBlank()) {
                        validationError = strings.phoneOnboardingInvalid
                        return@Button
                    }
                    onSavePhone(full)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                modifier = Modifier.testTag("phone_onboarding_save_button")
            ) {
                Text(strings.phoneOnboardingSaveBtn, color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSkip,
                modifier = Modifier.testTag("phone_onboarding_skip_button")
            ) {
                Text(if (isFirstTimePrompt) strings.phoneOnboardingSkipBtn else strings.cancel, color = TextMuted)
            }
        }
    )
}
