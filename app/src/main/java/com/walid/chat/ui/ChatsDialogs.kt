package com.walid.chat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.PhoneContactsHelper
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.FriendRequestItem
import com.walid.chat.data.model.PublicProfile
import com.walid.chat.data.repository.FirebaseChatRepository
import com.walid.chat.data.repository.SocialAcademyRepository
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
import kotlinx.coroutines.launch

@Composable
internal fun SearchUsersAndContactsDialog(
    myPhone: String,
    chatRepository: FirebaseChatRepository,
    socialRepository: SocialAcademyRepository,
    onEditMyPhone: () -> Unit,
    onChatReady: (Chat) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<PublicProfile>>(emptyList()) }
    var feedback by remember { mutableStateOf<String?>(null) }

    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var deviceContacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }
    var loadingContacts by remember { mutableStateOf(false) }

    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted
        if (!granted) {
            feedback = "يرجى السماح بإذن جهات الاتصال لعرض أسماء الهاتف ومطابقة الأصدقاء."
        }
    }

    LaunchedEffect(selectedTab, hasContactsPermission) {
        if (selectedTab == 1 && hasContactsPermission && deviceContacts.isEmpty()) {
            loadingContacts = true
            deviceContacts = PhoneContactsHelper.loadDeviceContacts(context)
            loadingContacts = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        title = { Text("بدء محادثة واكتشاف الأصدقاء", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("رقمي المسجل للتعرف على الأصدقاء", color = TextMuted, fontSize = 11.sp)
                            Text(
                                text = myPhone.ifBlank { "لم تضف رقم هاتفك بعد" },
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                        TextButton(onClick = onEditMyPhone) {
                            Text(if (myPhone.isBlank()) "إضافة" else "تعديل", color = Teal, fontSize = 12.sp)
                        }
                    }
                }

                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("دليل IMI", fontSize = 12.sp) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("أسماء الهاتف", fontSize = 12.sp) }
                    )
                }

                if (selectedTab == 0) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("الاسم الظاهر (حرفان على الأقل)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("search_users_input")
                    )
                    OutlinedButton(
                        enabled = !searching && query.trim().length >= 2,
                        onClick = {
                            searching = true
                            feedback = null
                            scope.launch {
                                chatRepository.searchPublicProfiles(query)
                                    .onSuccess { results = it; if (it.isEmpty()) feedback = "لا توجد نتائج مطابقة." }
                                    .onFailure { feedback = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً للبحث.") }
                                searching = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("search_users_submit")
                    ) {
                        if (searching) CircularProgressIndicator(Modifier.size(18.dp))
                        else Text("بحث في دليل IMI")
                    }
                    feedback?.let { Text(it, color = TextMuted, fontSize = 12.sp) }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(results, key = { it.uid }) { profile ->
                            Surface(color = SurfaceRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(profile.displayName, color = TextPrimary, fontWeight = FontWeight.Bold)
                                    if (!profile.city.isNullOrBlank()) {
                                        Text(profile.city, color = TextMuted, fontSize = 11.sp)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                socialRepository.sendFriendRequest(profile.uid)
                                                    .onSuccess { feedback = "تم إرسال طلب الصداقة إلى ${profile.displayName}." }
                                                    .onFailure { feedback = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً لإرسال الطلب.") }
                                            }
                                        }) { Text("إضافة صديق", color = Purple) }
                                        TextButton(onClick = {
                                            scope.launch {
                                                chatRepository.createDirectConversation(profile.uid)
                                                    .onSuccess { convId ->
                                                        onChatReady(Chat(id = convId, title = profile.displayName, lastMessage = "", timestamp = "", otherUid = profile.uid))
                                                    }
                                                    .onFailure { feedback = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً لبدء المحادثة.") }
                                            }
                                        }) { Text("مراسلة", color = Blue) }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (!hasContactsPermission) {
                        OutlinedButton(
                            onClick = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) },
                            modifier = Modifier.fillMaxWidth().testTag("contacts_permission_button")
                        ) {
                            Icon(Icons.Filled.Contacts, contentDescription = null, tint = Teal)
                            Spacer(Modifier.size(8.dp))
                            Text("السماح بقراءة جهات الاتصال")
                        }
                    } else if (loadingContacts) {
                        CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    } else if (deviceContacts.isEmpty()) {
                        Text("لم يتم العثور على أرقام محفوظة في الهاتف.", color = TextMuted, fontSize = 12.sp)
                    } else {
                        val filtered = deviceContacts.filter {
                            query.isBlank() ||
                                it.name.contains(query, ignoreCase = true) ||
                                it.rawPhone.contains(query)
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("تصفية الأسماء أو الأرقام") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(filtered.take(40), key = { it.id }) { contact ->
                                Surface(color = SurfaceRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(color = Teal.copy(alpha = 0.2f), shape = CircleShape, modifier = Modifier.size(34.dp)) {
                                            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                                                Text(contact.name.take(1), color = Teal, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(contact.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                                            Text(contact.rawPhone, color = TextMuted, fontSize = 11.sp, maxLines = 1)
                                        }
                                        TextButton(onClick = {
                                            query = contact.name
                                            selectedTab = 0
                                            searching = true
                                            scope.launch {
                                                chatRepository.searchPublicProfiles(contact.name.take(20))
                                                    .onSuccess { results = it; feedback = if (it.isEmpty()) "لم يُسجل ${contact.name} بنفس الاسم بعد؛ يمكنك دعوته." else null }
                                                    .onFailure { feedback = ServerErrorMapper.toArabicMessage(it, "تعذر البحث.") }
                                                searching = false
                                            }
                                        }) { Text("بحث", color = Blue, fontSize = 12.sp) }
                                        TextButton(onClick = {
                                            if (!SafeIntentHelper.sharePlainText(
                                                    context = context,
                                                    text = "مرحباً ${contact.name}، انضم إليّ على تطبيق IMI للمحادثات والمكالمات والأكاديمية!",
                                                    chooserTitle = "دعوة صديق إلى IMI"
                                                )
                                            ) {
                                                feedback = "لا يوجد تطبيق مشاركة متاح على هذا الجهاز."
                                            }
                                        }) {
                                            Icon(Icons.Filled.Share, contentDescription = "دعوة", tint = Teal, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
internal fun FriendsAndRequestsDialog(
    friends: List<PublicProfile>,
    incoming: List<FriendRequestItem>,
    outgoing: List<FriendRequestItem>,
    chatRepository: FirebaseChatRepository,
    socialRepository: SocialAcademyRepository,
    onOpenChat: (Chat) -> Unit,
    onDismiss: () -> Unit
) {
    var statusMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        title = { Text("الأصدقاء والطلبات", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                statusMsg?.let { msg ->
                    item { Text(msg, color = SuccessColor, fontSize = 12.sp) }
                }
                if (incoming.isNotEmpty()) {
                    item { Text("طلبات صداقة واردة", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                    items(incoming, key = { it.id }) { req ->
                        Surface(color = SurfaceRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text(req.otherProfile?.displayName ?: req.fromUid.take(8), color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                Row {
                                    TextButton(onClick = {
                                        scope.launch {
                                            socialRepository.acceptFriendRequest(req.id)
                                                .onSuccess { statusMsg = "تم قبول طلب الصداقة." }
                                                .onFailure { statusMsg = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً.") }
                                        }
                                    }) { Text("قبول", color = SuccessColor) }
                                    TextButton(onClick = {
                                        scope.launch {
                                            socialRepository.rejectFriendRequest(req.id)
                                                .onSuccess { statusMsg = "تم رفض الطلب." }
                                                .onFailure { statusMsg = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً.") }
                                        }
                                    }) { Text("رفض", color = ErrorColor) }
                                }
                            }
                        }
                    }
                }
                if (outgoing.isNotEmpty()) {
                    item { Text("طلبات مرسلة (${outgoing.size})", color = TextMuted, fontSize = 12.sp) }
                }
                item { Text("قائمة الأصدقاء (${friends.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                if (friends.isEmpty()) {
                    item { Text("لا يوجد أصدقاء مؤكدون بعد.", color = TextMuted, fontSize = 12.sp) }
                } else {
                    items(friends, key = { it.uid }) { friend ->
                        Surface(color = SurfaceRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(friend.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Row {
                                    TextButton(onClick = {
                                        scope.launch {
                                            chatRepository.createDirectConversation(friend.uid)
                                                .onSuccess { id ->
                                                    onOpenChat(Chat(id = id, title = friend.displayName, lastMessage = "", timestamp = "", otherUid = friend.uid))
                                                }
                                                .onFailure { statusMsg = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً لبدء الدردشة.") }
                                        }
                                    }) { Text("دردشة", color = Blue) }
                                    TextButton(onClick = {
                                        scope.launch {
                                            socialRepository.removeFriend(friend.uid)
                                                .onFailure { statusMsg = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً.") }
                                        }
                                    }) { Text("حذف", color = ErrorColor) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
internal fun CreateGroupDialog(
    friends: List<PublicProfile>,
    chatRepository: FirebaseChatRepository,
    onGroupCreated: (Chat) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        containerColor = ImiSurface,
        title = { Text("مجموعة جديدة", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text("اسم المجموعة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("اختر صديقين مؤكدين على الأقل:", color = TextMuted, fontSize = 12.sp)
                if (friends.size < 2) {
                    Text("تحتاج إلى صديقين مؤكدين على الأقل لإنشاء مجموعة.", color = ErrorColor, fontSize = 12.sp)
                } else {
                    friends.forEach { friend ->
                        val checked = friend.uid in selectedIds
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedIds = if (checked) selectedIds - friend.uid else selectedIds + friend.uid
                            }
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedIds = if (checked) selectedIds - friend.uid else selectedIds + friend.uid
                                }
                            )
                            Text(friend.displayName, color = TextPrimary)
                        }
                    }
                }
                error?.let { Text(it, color = ErrorColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !creating && name.trim().length >= 2 && selectedIds.size >= 2,
                onClick = {
                    creating = true
                    error = null
                    scope.launch {
                        chatRepository.createGroupConversation(name, selectedIds.toList())
                            .onSuccess { id ->
                                onGroupCreated(Chat(id = id, title = name.trim(), lastMessage = "", timestamp = "", type = "group"))
                            }
                            .onFailure { error = ServerErrorMapper.toArabicMessage(it, "الخادم غير متاح حالياً لإنشاء المجموعة.") }
                        creating = false
                    }
                }
            ) { Text(if (creating) "جارٍ الإنشاء..." else "إنشاء") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}
