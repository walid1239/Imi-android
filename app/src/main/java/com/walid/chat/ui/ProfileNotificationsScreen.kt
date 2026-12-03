package com.walid.chat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.walid.chat.BuildConfig
import com.walid.chat.R
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.core.ChatOutboxManager
import com.walid.chat.core.PushTokenPreferences
import com.walid.chat.core.UserProfileCachePreferences
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.SuccessColor
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@Composable
internal fun ProfileNotificationsScreen(
    repository: SocialAcademyRepository,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeChange: (AppThemeMode) -> Unit = {},
    appLanguage: AppLanguage = AppLanguage.ARABIC,
    onLanguageChange: (AppLanguage) -> Unit = {},
    onOpenAcademy: () -> Unit = {},
    myPhone: String = "",
    onEditMyPhone: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current

    val notificationsState by remember(repository) { repository.observeNotifications() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val blockedState by remember(repository) { repository.observeBlockedUsers() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))

    val notifications = notificationsState.getOrDefault(emptyList())
    val blockedUsers = blockedState.getOrDefault(emptyList())

    var loadingProfile by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var languagesText by remember { mutableStateOf("العربية") }
    var photoPath by remember { mutableStateOf<String?>(null) }
    var avatarUrl by remember { mutableStateOf<String?>(null) }
    var userRole by remember { mutableStateOf("student") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteConfirmText by remember { mutableStateOf("") }
    var deletingAccount by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }

    val uid = repository.currentUid().orEmpty()
    val email = repository.currentEmail().orEmpty()

    LaunchedEffect(repository) {
        loadingProfile = true
        repository.loadUserProfile()
            .onSuccess { profile ->
                displayName = profile.displayName
                city = profile.city
                bio = profile.bio
                languagesText = profile.languages.joinToString("، ")
                photoPath = profile.photoPath
                userRole = profile.role
                if (!profile.photoPath.isNullOrBlank()) {
                    repository.getStorageDownloadUrl(profile.photoPath)
                        .onSuccess { avatarUrl = it }
                }
            }
            .onFailure { err ->
                isError = true
                feedback = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لتحميل بيانات الحساب.")
            }
        loadingProfile = false
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = null, tint = Blue)
                    Text(strings.profileAndSettingsTitle, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(
                    onClick = { scope.launch { repository.signOut(context) } },
                    modifier = Modifier.testTag("profile_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = strings.signOutBtn, tint = ErrorColor)
                }
            }
        }

        item {
            LanguageSettingsCard(
                selectedLanguage = appLanguage,
                onLanguageChange = onLanguageChange,
                strings = strings
            )
        }

        item {
            ThemeSettingsCard(
                themeMode = themeMode,
                onThemeChange = onThemeChange,
                strings = strings
            )
        }

        item {
            val savedPhone = myPhone.ifBlank { PhoneDirectoryPreferences.getPhone(context, uid) }
            Surface(
                color = ImiSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onEditMyPhone)
                    .testTag("settings_phone_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Filled.Phone, contentDescription = null, tint = Blue)
                    Column(Modifier.weight(1f)) {
                        Text(strings.phoneSettingsTitle, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            text = if (savedPhone.isNotBlank()) savedPhone else strings.noPhoneAddedYet,
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(onClick = onEditMyPhone) {
                        Text(if (savedPhone.isNotBlank()) strings.edit else strings.add, color = Blue, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        val cloudError = notificationsState.exceptionOrNull() ?: blockedState.exceptionOrNull()
        cloudError?.let { err ->
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_server_error_banner")
                ) {
                    Text(
                        text = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لتحميل الإشعارات."),
                        color = ErrorColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        item {
            Surface(
                color = ImiSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(SurfaceRaised)
                                .clickable {
                                    isError = true
                                    feedback = "رفع الصورة الشخصية غير متاح حالياً — تُعرض الأحرف الأولى للاسم."
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (avatarUrl != null) {
                                AsyncImage(
                                    model = avatarUrl,
                                    contentDescription = "الصورة الشخصية",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                val initials = displayName.ifBlank { email.substringBefore("@") }
                                    .trim()
                                    .take(1)
                                    .uppercase()
                                    .ifBlank { "I" }
                                Text(
                                    text = initials,
                                    color = Blue,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 24.sp
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(displayName.ifBlank { email.substringBefore("@") }, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            val roleLabel = when (userRole) {
                                "admin" -> "مشرف"
                                "teacher" -> "أستاذ معتمد"
                                else -> "طالب"
                            }
                            Text("الدور: $roleLabel", color = Blue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (email.isNotBlank()) Text(email, color = TextMuted, fontSize = 12.sp)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("UID: ${uid.take(12)}…", color = TextMuted, fontSize = 11.sp)
                                IconButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("IMI UID", uid))
                                        isError = false
                                        feedback = "تم نسخ معرّف الحساب."
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "نسخ المعرف", tint = Blue, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                isError = true
                                feedback = "رفع الصورة الشخصية غير متاح حالياً — تُعرض الأحرف الأولى للاسم."
                            },
                            modifier = Modifier.testTag("profile_pick_avatar_button")
                        ) {
                            Icon(Icons.Filled.PhotoCamera, contentDescription = "تغيير الصورة غير متاح حالياً", tint = Purple)
                        }
                    }

                    if (loadingProfile) {
                        CircularProgressIndicator(Modifier.size(24.dp), color = Blue)
                    } else {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it.take(60) },
                            label = { Text(strings.displayNameLabel) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("profile_name_input")
                        )
                        OutlinedTextField(
                            value = city,
                            onValueChange = { city = it.take(80) },
                            label = { Text(strings.cityLabel) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("profile_city_input")
                        )
                        OutlinedTextField(
                            value = bio,
                            onValueChange = { bio = it.take(300) },
                            label = { Text(strings.bioLabel) },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth().testTag("profile_bio_input")
                        )
                        OutlinedTextField(
                            value = languagesText,
                            onValueChange = { languagesText = it.take(120) },
                            label = { Text(strings.languagesListLabel) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("profile_languages_input")
                        )
                        Button(
                            enabled = !saving && displayName.trim().length >= 2,
                            onClick = {
                                saving = true
                                feedback = null
                                scope.launch {
                                    repository.saveProfile(displayName, city, bio, languagesText, photoPath)
                                        .onSuccess {
                                            isError = false
                                            feedback = "تم حفظ ملفك الشخصي في السحابة."
                                        }
                                        .onFailure { err ->
                                            isError = true
                                            feedback = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لحفظ الملف الشخصي.")
                                        }
                                    saving = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Blue),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_save_button")
                        ) {
                            if (saving) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            else Text(strings.saveProfileCloudBtn, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }

                    feedback?.let {
                        Text(it, color = if (isError) ErrorColor else SuccessColor, fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Notifications, contentDescription = null, tint = Blue)
                Text("${strings.notificationsHeader} (${notifications.count { !it.read }})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }

        if (notifications.isEmpty()) {
            item {
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.noNotifications, color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                }
            }
        } else {
            items(notifications, key = { it.id }) { item ->
                Surface(
                    color = if (item.read) ImiSurface else SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!item.read) {
                                scope.launch { repository.markNotificationRead(item.id) }
                            }
                        }
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        if (item.body.isNotBlank()) Text(item.body, color = TextMuted, fontSize = 12.sp)
                        if (!item.read) Text("اضغط لتحديد كمقروء", color = Blue, fontSize = 11.sp)
                    }
                }
            }
        }

        if (blockedUsers.isNotEmpty()) {
            item {
                Text("${strings.blockedUsersHeader} (${blockedUsers.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            items(blockedUsers, key = { it.uid }) { blocked ->
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(blocked.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = {
                            scope.launch { repository.unblockUser(blocked.uid) }
                        }) {
                            Text(strings.unblockBtn, color = Blue)
                        }
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = { scope.launch { repository.signOut(context) } },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = ErrorColor)
                Spacer(Modifier.size(8.dp))
                Text(strings.signOutBtn, color = ErrorColor)
            }
        }

        item {
            TextButton(
                onClick = {
                    deleteConfirmText = ""
                    deleteError = null
                    showDeleteDialog = true
                },
                modifier = Modifier.fillMaxWidth().testTag("profile_delete_account_button")
            ) {
                Icon(Icons.Filled.DeleteForever, contentDescription = null, tint = ErrorColor)
                Spacer(Modifier.size(6.dp))
                Text(strings.deleteAccountBtn, color = ErrorColor, fontSize = 13.sp)
            }
        }

        item {
            Text(
                text = "إصدار التطبيق: IMI ${BuildConfig.VERSION_NAME}",
                color = TextMuted,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { if (!deletingAccount) showDeleteDialog = false },
            title = { Text("حذف الحساب والبيانات") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "للتأكيد، اكتب DELETE بالحروف الكبيرة. ينفّذ الخادم هذا الإجراء فقط إذا كان مفعّلاً في إعدادات الأمان ومع جلسة دخول حديثة.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = deleteConfirmText,
                        onValueChange = { deleteConfirmText = it.take(16) },
                        label = { Text("اكتب DELETE") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    deleteError?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deletingAccount && deleteConfirmText.trim() == "DELETE",
                    onClick = {
                        deletingAccount = true
                        deleteError = null
                        scope.launch {
                            repository.deleteMyAccount(context, deleteConfirmText)
                                .onSuccess {
                                    ChatOutboxManager.getInstance(context).clearForUid(uid)
                                    UserProfileCachePreferences.clear(context, uid)
                                    PushTokenPreferences.markRegistered(context, false)
                                    showDeleteDialog = false
                                }
                                .onFailure { err ->
                                    deleteError = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لتنفيذ حذف الحساب.")
                                }
                            deletingAccount = false
                        }
                    }
                ) { Text(if (deletingAccount) "جارٍ التنفيذ..." else "تأكيد الحذف", color = ErrorColor) }
            },
            dismissButton = {
                TextButton(enabled = !deletingAccount, onClick = { showDeleteDialog = false }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
internal fun ThemeSettingsCard(
    themeMode: AppThemeMode,
    onThemeChange: (AppThemeMode) -> Unit,
    strings: ImiStrings = LocalAppStrings.current
) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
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
            Text(
                text = "إعدادات المظهر",
                color = Blue,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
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
                    Icon(
                        imageVector = Icons.Filled.Palette,
                        contentDescription = strings.appearanceAndThemeTitle,
                        tint = Blue
                    )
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
    Surface(
        color = Purple.copy(alpha = 0.08f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.5.dp, Purple.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenAcademy)
            .testTag("settings_academy_card")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                color = Purple,
                shape = CircleShape,
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Filled.School,
                        contentDescription = strings.academyCardTitle,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.academyCardTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = strings.academyCardSubtitle,
                    color = TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
            Button(
                onClick = onOpenAcademy,
                colors = ButtonDefaults.buttonColors(containerColor = Purple),
                shape = RoundedCornerShape(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.testTag("profile_open_academy_button")
            ) {
                Text(
                    text = strings.openAcademyBtn,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
internal fun LanguageSettingsCard(
    selectedLanguage: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    strings: ImiStrings
) {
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
