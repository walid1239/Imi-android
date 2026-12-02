package com.walid.chat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.FeatureStatus
import com.walid.chat.core.PhoneContactsHelper
import com.walid.chat.core.SafeIntentHelper
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.repository.ImiApiClient
import com.walid.chat.data.repository.SocialAcademyRepository
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.DividerColor
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Surface as ImiSurface
import com.walid.chat.ui.theme.SurfaceRaised
import com.walid.chat.ui.theme.Teal
import com.walid.chat.ui.theme.TextMuted
import com.walid.chat.ui.theme.TextPrimary
import com.walid.chat.webrtc.CallKind

@Composable
internal fun CallsScreen(
    repository: SocialAcademyRepository,
    onStartWebRtcFriendCall: ((calleeUid: String, peerName: String, kind: CallKind) -> Unit)? = null
) {
    val context = LocalContext.current
    val callsState by remember(repository) { repository.observeCalls() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val friendsState by remember(repository) { repository.observeFriends() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val calls = callsState.getOrDefault(emptyList())
    val friends = friendsState.getOrDefault(emptyList())
    val status = FeatureStatus.BACKEND_NOT_CONFIGURED

    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var contacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }
    var loadingContacts by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var permissionDeniedNote by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted
        permissionDeniedNote = if (granted) null else "يرجى منح إذن جهات الاتصال لعرض الأسماء المسجلة في هاتفك."
    }

    LaunchedEffect(hasContactsPermission) {
        if (hasContactsPermission) {
            loadingContacts = true
            contacts = PhoneContactsHelper.loadDeviceContacts(context)
            loadingContacts = false
        }
    }

    val filteredContacts = remember(contacts, searchQuery) {
        if (searchQuery.isBlank()) contacts
        else contacts.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.rawPhone.contains(searchQuery)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Text("المكالمات وجهات الاتصال", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("أسماء الهاتف المسجلة لديك مع اتصال مباشر وسجل المكالمات.", color = TextMuted, fontSize = 12.sp)
        }

        item {
            Surface(
                color = SurfaceRaised,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calls_backend_status_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val statusHeadline = when (status) {
                        FeatureStatus.BACKEND_NOT_CONFIGURED -> "مكالمات الإنترنت السحابية (WebRTC) غير متاحة حالياً"
                        FeatureStatus.NOT_IMPLEMENTED -> "المكالمات قيد التطوير"
                        FeatureStatus.UI_READY -> "مكالمات الإنترنت الآمنة (WebRTC) جاهزة"
                    }
                    Text(statusHeadline, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = "لا يتوفر بعد مسار خادم /api/v1 لإنشاء المكالمات وإدارة حالتها؛ يمكنك الاتصال مباشرة بجهات اتصال هاتفك أدناه.",
                        color = TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }

        if (ImiApiClient.CALLS_BACKEND_SUPPORTED && friends.isNotEmpty() && onStartWebRtcFriendCall != null) {
            item {
                Text(
                    text = "مكالمة آمنة مع الأصدقاء (${friends.size})",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
            items(friends.take(25), key = { "webrtc_${it.uid}" }) { friend ->
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = Blue.copy(alpha = 0.16f),
                            shape = CircleShape,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = friend.profile.displayName.take(1).uppercase().ifBlank { "I" },
                                    color = Blue,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = friend.profile.displayName,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("مكالمة WebRTC مشفّرة", color = TextMuted, fontSize = 11.sp)
                        }
                        IconButton(
                            onClick = {
                                onStartWebRtcFriendCall(friend.uid, friend.profile.displayName, CallKind.AUDIO)
                            },
                            modifier = Modifier.testTag("calls_webrtc_audio_${friend.uid}")
                        ) {
                            Icon(
                                Icons.Filled.Call,
                                contentDescription = "مكالمة صوتية مع ${friend.profile.displayName}",
                                tint = Teal
                            )
                        }
                        IconButton(
                            onClick = {
                                onStartWebRtcFriendCall(friend.uid, friend.profile.displayName, CallKind.VIDEO)
                            },
                            modifier = Modifier.testTag("calls_webrtc_video_${friend.uid}")
                        ) {
                            Icon(
                                Icons.Filled.Videocam,
                                contentDescription = "مكالمة فيديو مع ${friend.profile.displayName}",
                                tint = Blue
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (hasContactsPermission) "الأسماء المسجلة في هاتفك (${filteredContacts.size})" else "الأسماء المسجلة في هاتفك",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        if (!hasContactsPermission) {
            item {
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "اعرض الأسماء والأرقام المحفوظة على هاتفك للاتصال بها أو دعوتها إلى IMI مباشرة.",
                            color = TextMuted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        permissionDeniedNote?.let {
                            Text(it, color = ErrorColor, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { permissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
                            colors = ButtonDefaults.buttonColors(containerColor = Teal),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("calls_contacts_permission_button")
                        ) {
                            Icon(Icons.Filled.Contacts, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.size(8.dp))
                            Text("عرض جهات اتصال الهاتف", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextMuted) },
                    placeholder = { Text("ابحث بالاسم أو رقم الهاتف...", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("calls_contacts_search_input")
                )
            }
            if (loadingContacts) {
                item {
                    Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Teal)
                    }
                }
            } else if (filteredContacts.isEmpty()) {
                item {
                    Surface(color = ImiSurface, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, DividerColor), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "لا توجد أسماء مطابقة في دفتر الهاتف.",
                            color = TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(filteredContacts.take(60), key = { it.id }) { contact ->
                    Surface(
                        color = ImiSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = Teal.copy(alpha = 0.2f),
                                shape = CircleShape,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = contact.name.take(1).uppercase(),
                                        color = Teal,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 17.sp
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = contact.name,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = contact.rawPhone,
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (!SafeIntentHelper.dialPhoneNumber(context, contact.rawPhone)) {
                                        permissionDeniedNote = "لا يوجد تطبيق هاتف متاح لإجراء الاتصال."
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Call, contentDescription = "اتصال بـ ${contact.name}", tint = Teal)
                            }
                            IconButton(
                                onClick = {
                                    if (!SafeIntentHelper.sharePlainText(
                                            context = context,
                                            text = "مرحباً ${contact.name}، تواصل معي عبر تطبيق IMI للمحادثات والمكالمات!",
                                            chooserTitle = "دعوة إلى IMI"
                                        )
                                    ) {
                                        permissionDeniedNote = "لا يوجد تطبيق مشاركة متاح على هذا الجهاز."
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = "دعوة ${contact.name}", tint = Blue)
                            }
                        }
                    }
                }
            }
        }

        callsState.exceptionOrNull()?.let { err ->
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calls_server_error_banner")
                ) {
                    Text(
                        text = ServerErrorMapper.toArabicMessage(err, "الخادم غير متاح حالياً لتحميل سجل المكالمات."),
                        color = ErrorColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        item {
            Text("سجل المكالمات السحابي (${calls.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }

        if (calls.isEmpty()) {
            item {
                Surface(color = ImiSurface, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, DividerColor), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "لا توجد مكالمات سحابية مسجلة لحسابك حتى الآن.",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(calls, key = { it.id }) { call ->
                Surface(color = ImiSurface, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, DividerColor), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (call.mode == "video") Icons.Filled.Videocam else Icons.Filled.Call,
                            contentDescription = null,
                            tint = if (call.mode == "video") Purple else Blue
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (call.mode == "video") "مكالمة فيديو" else "مكالمة صوتية",
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            val statusLabel = when (call.status) {
                                "ringing" -> "يرن الآن"
                                "connecting" -> "جارٍ الاتصال"
                                "accepted", "connected" -> "مكالمة متصلة"
                                "declined", "rejected" -> "رُفضت المكالمة"
                                "missed" -> "غير متاح / لم يُرد"
                                "failed" -> "تعذر الاتصال"
                                "ended" -> "مكالمة منتهية"
                                else -> call.status
                            }
                            Text(
                                text = statusLabel,
                                color = if (call.status in setOf("missed", "rejected", "declined", "failed")) ErrorColor else TextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
