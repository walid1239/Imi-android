package com.walid.chat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.AudioRoutePreference
import com.walid.chat.core.CallSettings
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.LanguagePreferences
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.PrivacyAndNotificationSettings
import com.walid.chat.core.VideoQualityPreset
import com.walid.chat.core.VideoSettings
import com.walid.chat.core.media.ReelsVideoCache
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary

@Composable
internal fun PrivacySettingsSection(
    privacy: PrivacyAndNotificationSettings,
    saving: Boolean,
    onUpdatePrivacy: (PrivacyAndNotificationSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_privacy_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Teal.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = Teal, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = strings.settingsPrivacyHeader,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
            SettingsSwitchRow(
                title = strings.settingsShowOnlineTitle,
                description = strings.settingsShowOnlineDesc,
                checked = privacy.showOnlineStatus,
                enabled = !saving,
                switchTestTag = "privacy_show_online_switch",
                onCheckedChange = { onUpdatePrivacy(privacy.copy(showOnlineStatus = it)) }
            )
            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.settingsShowLastSeenTitle,
                description = strings.settingsShowLastSeenDesc,
                checked = privacy.showLastSeen,
                enabled = !saving,
                switchTestTag = "privacy_show_last_seen_switch",
                onCheckedChange = { onUpdatePrivacy(privacy.copy(showLastSeen = it)) }
            )
            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.settingsShowReadReceiptsTitle,
                description = strings.settingsShowReadReceiptsDesc,
                checked = privacy.showReadReceipts,
                enabled = !saving,
                switchTestTag = "privacy_read_receipts_switch",
                onCheckedChange = { onUpdatePrivacy(privacy.copy(showReadReceipts = it)) }
            )
            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.settingsPhoneDiscoverableTitle,
                description = strings.settingsPhoneDiscoverableDesc,
                checked = privacy.phoneDiscoverable,
                enabled = !saving,
                switchTestTag = "privacy_phone_discoverable_switch",
                onCheckedChange = { onUpdatePrivacy(privacy.copy(phoneDiscoverable = it)) }
            )
        }
    }
}

@Composable
internal fun NotificationPreferencesSection(
    privacy: PrivacyAndNotificationSettings,
    saving: Boolean,
    onUpdatePrivacy: (PrivacyAndNotificationSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_notifications_prefs_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Blue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Notifications, contentDescription = null, tint = Blue, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = strings.settingsTabNotifications,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
            SettingsSwitchRow(
                title = strings.settingsPushMessagesTitle,
                description = strings.settingsPushMessagesDesc,
                checked = privacy.pushMessagesEnabled,
                enabled = !saving,
                switchTestTag = "notif_push_messages_switch",
                onCheckedChange = { onUpdatePrivacy(privacy.copy(pushMessagesEnabled = it)) }
            )
            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.settingsPushCallsTitle,
                description = strings.settingsPushCallsDesc,
                checked = privacy.pushCallsEnabled,
                enabled = !saving,
                switchTestTag = "notif_push_calls_switch",
                onCheckedChange = { onUpdatePrivacy(privacy.copy(pushCallsEnabled = it)) }
            )
        }
    }
}

@Composable
internal fun SecuritySettingsSection(
    email: String,
    isEmailVerified: Boolean,
    showPasswordReset: Boolean = false,
    resettingPassword: Boolean,
    exportingData: Boolean = false,
    onExportAccountData: (() -> Unit)? = null,
    onSendPasswordReset: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_security_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Purple.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = Purple, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = strings.settingsSecurityHeader,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }

            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = if (isEmailVerified) SuccessColor else ErrorColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        if (email.isNotBlank()) {
                            Text(email, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                        Text(
                            text = if (isEmailVerified) strings.settingsEmailVerifiedBadge else strings.settingsEmailUnverifiedBadge,
                            color = if (isEmailVerified) SuccessColor else ErrorColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (showPasswordReset) {
                OutlinedButton(
                    enabled = !resettingPassword && email.isNotBlank(),
                    onClick = onSendPasswordReset,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_reset_password_button")
                ) {
                    if (resettingPassword) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(strings.settingsSendPasswordResetBtn, color = Blue, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (onExportAccountData != null) {
                OutlinedButton(
                    enabled = !exportingData,
                    onClick = onExportAccountData,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_export_data_button")
                ) {
                    if (exportingData) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Download, contentDescription = null, tint = Blue)
                        Spacer(Modifier.size(8.dp))
                        Text(strings.settingsExportDataBtn, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            OutlinedButton(
                onClick = onSwitchAccount,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_switch_account_button")
            ) {
                Icon(Icons.Filled.SwapHoriz, contentDescription = null, tint = Teal)
                Spacer(Modifier.size(8.dp))
                Text(strings.settingsSwitchAccountBtn, color = TextPrimary, fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_sign_out_action_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = ErrorColor)
                Spacer(Modifier.size(8.dp))
                Text(strings.signOutBtn, color = ErrorColor)
            }

            TextButton(
                onClick = onDeleteAccount,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("profile_delete_account_button")
            ) {
                Icon(Icons.Filled.DeleteForever, contentDescription = null, tint = ErrorColor)
                Spacer(Modifier.size(6.dp))
                Text(strings.deleteAccountBtn, color = ErrorColor, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    switchTestTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(description, color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTestTag)
        )
    }
}

@Composable
internal fun ThemeSettingsCard(
    themeMode: AppThemeMode,
    onThemeChange: (AppThemeMode) -> Unit,
    strings: ImiStrings = LocalAppStrings.current
) {
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM -> systemDark
    }
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_theme_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Blue.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Palette,
                            contentDescription = strings.appearanceAndThemeTitle,
                            tint = Blue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = strings.appearanceAndThemeTitle,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        val activeLabel = when (themeMode) {
                            AppThemeMode.LIGHT -> strings.themeLightLabel
                            AppThemeMode.DARK -> strings.themeDarkLabel
                            AppThemeMode.SYSTEM -> strings.themeSystemLabel
                        }
                        Text(
                            text = activeLabel,
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
                Switch(
                    checked = effectiveDark,
                    onCheckedChange = { checked ->
                        onThemeChange(if (checked) AppThemeMode.DARK else AppThemeMode.LIGHT)
                    },
                    modifier = Modifier.testTag("settings_theme_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val lightSelected = themeMode == AppThemeMode.LIGHT
                OutlinedButton(
                    onClick = { onThemeChange(AppThemeMode.LIGHT) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (lightSelected) Blue else DividerColor),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (lightSelected) Blue.copy(alpha = 0.12f) else Color.Transparent,
                        contentColor = if (lightSelected) Blue else TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_theme_light_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.LightMode,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(strings.themeLightLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                val darkSelected = themeMode == AppThemeMode.DARK
                OutlinedButton(
                    onClick = { onThemeChange(AppThemeMode.DARK) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (darkSelected) Blue else DividerColor),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (darkSelected) Blue.copy(alpha = 0.16f) else Color.Transparent,
                        contentColor = if (darkSelected) Blue else TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_theme_dark_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DarkMode,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(strings.themeDarkLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                val systemSelected = themeMode == AppThemeMode.SYSTEM
                OutlinedButton(
                    onClick = { onThemeChange(AppThemeMode.SYSTEM) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (systemSelected) Blue else DividerColor),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (systemSelected) Blue.copy(alpha = 0.14f) else Color.Transparent,
                        contentColor = if (systemSelected) Blue else TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_theme_system_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhoneAndroid,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(strings.themeSystemLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun AcademyPortalCard(
    strings: ImiStrings,
    onOpenAcademy: () -> Unit
) {
    val academyGradient = androidx.compose.ui.graphics.Brush.linearGradient(
        colors = listOf(
            Color(0xFF6246EA),
            Color(0xFF5468FF),
            Color(0xFF9C72FF)
        )
    )
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(academyGradient)
            .clickable(onClick = onOpenAcademy)
            .testTag("settings_academy_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = Color.White,
                shape = CircleShape,
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Filled.School,
                        contentDescription = strings.academyCardTitle,
                        tint = Purple,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = strings.academyCardTitle,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = strings.academyCardSubtitle,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp
                )
            }
            Surface(
                color = Color.White.copy(alpha = 0.22f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenAcademy)
                    .testTag("profile_open_academy_button")
            ) {
                Text(
                    text = strings.openAcademyBtn,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
internal fun LanguageSettingsCard(
    selectedLanguage: AppLanguage?,
    onLanguageChange: (AppLanguage?) -> Unit,
    strings: ImiStrings = LocalAppStrings.current
) {
    val configuration = LocalConfiguration.current
    val systemLanguage = LanguagePreferences.resolveSystemLanguage(configuration)
    val isSystemSelected = selectedLanguage == null

    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_language_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Language,
                    contentDescription = null,
                    tint = Blue,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = strings.languagesCardTitle,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = strings.languagesCardSubtitle,
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            Surface(
                color = if (isSystemSelected) Blue.copy(alpha = 0.12f) else SurfaceRaised,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    width = if (isSystemSelected) 1.5.dp else 1.dp,
                    color = if (isSystemSelected) Blue else DividerColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onLanguageChange(null) }
                    .testTag("language_chip_system")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhoneAndroid,
                            contentDescription = null,
                            tint = if (isSystemSelected) Blue else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = strings.languageSystemAutoLabel,
                                color = if (isSystemSelected) Blue else TextPrimary,
                                fontWeight = if (isSystemSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "${systemLanguage.flag} ${systemLanguage.nativeName}",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    if (isSystemSelected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = Blue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            val languages = AppLanguage.entries
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                languages.chunked(2).forEach { rowLangs ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowLangs.forEach { lang ->
                            val isSelected = lang == selectedLanguage
                            Surface(
                                color = if (isSelected) Blue.copy(alpha = 0.12f) else SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) Blue else DividerColor
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clickable { onLanguageChange(lang) }
                                    .testTag("language_chip_${lang.code}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(text = lang.flag, fontSize = 16.sp)
                                        Text(
                                            text = lang.nativeName,
                                            color = if (isSelected) Blue else TextPrimary,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 13.sp
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = Blue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (rowLangs.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CallsSettingsSection(
    callSettings: CallSettings,
    onUpdateCallSettings: (CallSettings) -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_calls_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Teal.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Call, contentDescription = null, tint = Teal, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = strings.callsSettingsHeader,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = strings.callsDefaultRouteTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioRoutePreference.entries.forEach { route ->
                        val label = when (route) {
                            AudioRoutePreference.EARPIECE -> strings.callsRouteEarpiece
                            AudioRoutePreference.SPEAKER -> strings.callsRouteSpeaker
                            AudioRoutePreference.BLUETOOTH -> strings.callsRouteBluetooth
                        }
                        FilterChip(
                            selected = callSettings.defaultRoute == route,
                            onClick = { onUpdateCallSettings(callSettings.copy(defaultRoute = route)) },
                            label = { Text(label, fontSize = 12.sp) },
                            modifier = Modifier.testTag("calls_route_chip_${route.name.lowercase()}")
                        )
                    }
                }
            }

            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.callsVibrateRingTitle,
                description = strings.callsVibrateRingDesc,
                checked = callSettings.vibrateOnIncoming,
                enabled = true,
                switchTestTag = "calls_vibrate_switch",
                onCheckedChange = { onUpdateCallSettings(callSettings.copy(vibrateOnIncoming = it)) }
            )
            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.callsLowDataTitle,
                description = strings.callsLowDataDesc,
                checked = callSettings.lowDataMode,
                enabled = true,
                switchTestTag = "calls_low_data_switch",
                onCheckedChange = { onUpdateCallSettings(callSettings.copy(lowDataMode = it)) }
            )
        }
    }
}

@Composable
internal fun VideoSettingsSection(
    videoSettings: VideoSettings,
    cacheSizeBytes: Long,
    onUpdateVideoSettings: (VideoSettings) -> Unit,
    onClearVideoCache: () -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_video_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Blue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = Blue, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = strings.videoSettingsHeader,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = strings.videoQualityTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoQualityPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = videoSettings.qualityPreset == preset,
                            onClick = { onUpdateVideoSettings(videoSettings.copy(qualityPreset = preset)) },
                            label = { Text(preset.label, fontSize = 12.sp) },
                            modifier = Modifier.testTag("video_quality_chip_${preset.label}")
                        )
                    }
                }
            }

            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.videoAutoplayMuteTitle,
                description = strings.videoAutoplayMuteDesc,
                checked = videoSettings.autoplayMute,
                enabled = true,
                switchTestTag = "video_autoplay_mute_switch",
                onCheckedChange = { onUpdateVideoSettings(videoSettings.copy(autoplayMute = it)) }
            )
            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
            SettingsSwitchRow(
                title = strings.videoWifiOnlyPreloadTitle,
                description = strings.videoWifiOnlyPreloadDesc,
                checked = videoSettings.wifiOnlyPreload,
                enabled = true,
                switchTestTag = "video_wifi_preload_switch",
                onCheckedChange = { onUpdateVideoSettings(videoSettings.copy(wifiOnlyPreload = it)) }
            )
            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(strings.videoCacheSizeLabel, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(ReelsVideoCache.formatBytes(cacheSizeBytes), color = TextMuted, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onClearVideoCache,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("video_clear_cache_button")
                ) {
                    Text(strings.videoClearCacheBtn, color = ErrorColor, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
        }
    }
}
