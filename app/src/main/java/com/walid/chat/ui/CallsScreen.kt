package com.walid.chat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.walid.chat.core.ContactsMatchState
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.MatchedImiContact
import com.walid.chat.core.PhoneContactsHelper
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.RegisteredContactsMatcher
import com.walid.chat.core.RegisteredImiAccount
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
import java.util.Locale

@Composable
internal fun CallsScreen(
    repository: SocialAcademyRepository,
    onStartWebRtcFriendCall: ((calleeUid: String, peerName: String, kind: CallKind) -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val callsState by remember(repository) { repository.observeCalls() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val friendsState by remember(repository) { repository.observeFriends() }
        .collectAsStateWithLifecycle(initialValue = Result.success(emptyList()))
    val calls = callsState.getOrDefault(emptyList())
    val friends = friendsState.getOrDefault(emptyList())

    val currentUid = remember(repository) { repository.currentUid().orEmpty() }
    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasContactsConsent by remember(currentUid) {
        mutableStateOf(PhoneDirectoryPreferences.hasContactsUploadConsent(context, currentUid))
    }
    val locale = remember(language) { Locale(language.code) }
    val allCountries = remember(locale) { loadAllCountriesForLocale(locale) }
    val defaultCountry = remember(allCountries) {
        allCountries.firstOrNull { it.regionCode == "MA" }
            ?: allCountries.firstOrNull()
            ?: CountryDialEntry("MA", "+212", "Morocco", "🇲🇦")
    }
    var selectedCountry by remember(defaultCountry) { mutableStateOf(defaultCountry) }

    var deviceContacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }
    var loadingContacts by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var permissionDeniedNote by remember { mutableStateOf<String?>(null) }
    var contactsRefreshNonce by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted
        permissionDeniedNote = if (granted) null else strings.contactsPermissionDeniedError
    }

    LaunchedEffect(hasContactsPermission, hasContactsConsent, contactsRefreshNonce, selectedCountry) {
        if (hasContactsPermission && hasContactsConsent) {
            loadingContacts = true
            deviceContacts = PhoneContactsHelper.loadDeviceContacts(context, selectedCountry.dialCode)
            loadingContacts = false
        }
    }

    var serverMatchedContacts by remember { mutableStateOf<List<MatchedImiContact>>(emptyList()) }
    var serverBackendConfigured by remember {
        mutableStateOf(RegisteredContactsMatcher.CONTACTS_MATCH_BACKEND_SUPPORTED)
    }
    var contactsMatchError by remember { mutableStateOf<String?>(null) }
    var manualPhoneNotFound by remember { mutableStateOf(false) }

    LaunchedEffect(hasContactsPermission, hasContactsConsent, deviceContacts, searchQuery, selectedCountry, contactsRefreshNonce) {
        val hasDigits = searchQuery.count { it.isDigit() } >= 6
        if (!hasDigits && (!hasContactsPermission || !hasContactsConsent || deviceContacts.isEmpty())) {
            serverMatchedContacts = emptyList()
            contactsMatchError = null
            manualPhoneNotFound = false
            return@LaunchedEffect
        }
        if (searchQuery.isNotBlank()) {
            kotlinx.coroutines.delay(300L)
        }
        loadingContacts = true
        manualPhoneNotFound = false
        coroutineScope {
            val phoneDirectDeferred = if (hasDigits) {
                async { repository.findUserByPhoneNumber(searchQuery, selectedCountry.dialCode) }
            } else {
                null
            }
            val contactsDeferred = if (hasContactsPermission && hasContactsConsent && deviceContacts.isNotEmpty()) {
                async { repository.matchRegisteredContacts(deviceContacts, searchQuery, selectedCountry.dialCode) }
            } else {
                null
            }
            val phoneDirectResult = phoneDirectDeferred?.await()
            val contactsRes = contactsDeferred?.await()

            val baseMatches = contactsRes?.getOrNull()?.first.orEmpty()
            contactsRes?.getOrNull()?.let { (_, configured) ->
                serverBackendConfigured = configured
            }
            val directMatch = phoneDirectResult?.getOrNull()?.let { prof ->
                MatchedImiContact(
                    uid = prof.uid,
                    displayName = prof.displayName,
                    localContactName = strings.phoneSearchDirectBadge,
                    photoPath = prof.photoPath,
                    phoneHash = "",
                    username = prof.username.orEmpty()
                )
            }
            serverMatchedContacts = buildList {
                if (directMatch != null) add(directMatch)
                addAll(baseMatches)
            }.distinctBy { it.uid }
            manualPhoneNotFound = hasDigits && serverMatchedContacts.isEmpty() && phoneDirectResult?.isFailure != true
            val firstError = phoneDirectResult?.exceptionOrNull() ?: contactsRes?.exceptionOrNull()
            contactsMatchError = firstError?.let {
                ServerErrorMapper.toLocalizedMessage(it, language, strings.offlineBanner)
            }
        }
        loadingContacts = false
    }

    val contactsState: ContactsMatchState = when {
        serverMatchedContacts.isNotEmpty() -> ContactsMatchState.Matched(serverMatchedContacts)
        !hasContactsPermission ->
            if (permissionDeniedNote != null) ContactsMatchState.PermissionDenied
            else ContactsMatchState.PermissionRequired
        !hasContactsConsent -> ContactsMatchState.ConsentRequired()
        loadingContacts -> ContactsMatchState.Loading
        else -> ContactsMatchState.EmptyNoMatches(
            scannedContactsCount = deviceContacts.size,
            backendMatchSupported = serverBackendConfigured
        )
    }

    CallsScreenContent(
        calls = calls,
        callsError = callsState.exceptionOrNull(),
        friends = friends,
        contactsState = contactsState,
        searchQuery = searchQuery,
        onSearchQueryChange = { searchQuery = it },
        permissionDeniedNote = permissionDeniedNote,
        onRequestContactsPermission = {
            permissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        },
        onGrantContactsConsent = {
            if (currentUid.isNotBlank()) {
                PhoneDirectoryPreferences.setContactsUploadConsent(context, currentUid, true)
            }
            hasContactsConsent = true
        },
        onStartWebRtcFriendCall = onStartWebRtcFriendCall,
        contactsMatchError = contactsMatchError,
        selectedCountry = selectedCountry,
        allCountries = allCountries,
        onSelectCountry = { selectedCountry = it },
        manualPhoneNotFound = manualPhoneNotFound,
        onRefreshContacts = { contactsRefreshNonce += 1 }
    )
}

@Composable
internal fun CallsScreenContent(
    calls: List<com.walid.chat.data.model.CallItem>,
    callsError: Throwable?,
    friends: List<com.walid.chat.data.model.FriendItem>,
    contactsState: ContactsMatchState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    permissionDeniedNote: String?,
    onRequestContactsPermission: () -> Unit,
    onStartWebRtcFriendCall: ((calleeUid: String, peerName: String, kind: CallKind) -> Unit)? = null,
    contactsMatchError: String? = null,
    onGrantContactsConsent: () -> Unit = {},
    selectedCountry: CountryDialEntry? = null,
    allCountries: List<CountryDialEntry> = emptyList(),
    onSelectCountry: (CountryDialEntry) -> Unit = {},
    manualPhoneNotFound: Boolean = false,
    onRefreshContacts: () -> Unit = {}
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            androidx.compose.ui.graphics.Brush.linearGradient(
                                listOf(Blue, Teal)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(strings.callsHeader, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(strings.callsSubtitle, color = TextMuted, fontSize = 12.sp)
                }
            }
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
                    Text(
                        text = if (ImiApiClient.CALLS_BACKEND_SUPPORTED) strings.callsWebRtcActiveHeadline else strings.webrtcNoticeHeadline,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = if (ImiApiClient.CALLS_BACKEND_SUPPORTED) strings.callsWebRtcActiveNotice else strings.webrtcNoticeDesc,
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
                    text = "${strings.registeredPhoneNames} (${friends.size})",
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
                            Text(strings.callsSecureWebRtcLabel, color = TextMuted, fontSize = 11.sp)
                        }
                        IconButton(
                            onClick = {
                                onStartWebRtcFriendCall(friend.uid, friend.profile.displayName, CallKind.AUDIO)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("calls_webrtc_audio_${friend.uid}")
                        ) {
                            Icon(
                                Icons.Filled.Call,
                                contentDescription = strings.callsVoiceCallMode,
                                tint = Teal
                            )
                        }
                        IconButton(
                            onClick = {
                                onStartWebRtcFriendCall(friend.uid, friend.profile.displayName, CallKind.VIDEO)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("calls_webrtc_video_${friend.uid}")
                        ) {
                            Icon(
                                Icons.Filled.Videocam,
                                contentDescription = strings.callsVideoCallMode,
                                tint = Blue
                            )
                        }
                    }
                }
            }
        }

        item {
            val countSuffix = if (contactsState is ContactsMatchState.Matched) " (${contactsState.contacts.size})" else ""
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${strings.registeredPhoneNames}$countSuffix",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                IconButton(
                    onClick = onRefreshContacts,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("calls_contacts_refresh_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = strings.refreshBtn, tint = Blue)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedCountry != null && allCountries.isNotEmpty()) {
                    CompactCountryDialSelector(
                        selectedCountry = selectedCountry,
                        allCountries = allCountries,
                        onSelectCountry = onSelectCountry,
                        testTag = "calls_country_dial_picker"
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextMuted) },
                    placeholder = { Text(strings.searchContactsPlaceholder, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calls_contacts_search_input")
                )
            }
        }

        if (manualPhoneNotFound) {
            item {
                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calls_manual_phone_not_found_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = strings.chatsSearchEmpty,
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                        OutlinedButton(
                            onClick = {
                                shareImiInvite(
                                    context = context,
                                    inviteMessage = "${strings.inviteFriend} — ${strings.appName}"
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("calls_invite_friend_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, tint = Teal)
                            Spacer(Modifier.size(6.dp))
                            Text(strings.inviteFriend, color = Teal)
                        }
                    }
                }
            }
        }

        when (contactsState) {
            ContactsMatchState.PermissionRequired,
            ContactsMatchState.PermissionDenied -> {
                item {
                    Surface(
                        color = ImiSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calls_contacts_permission_card")
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = null, tint = Teal, modifier = Modifier.size(16.dp))
                                Text(
                                    text = strings.contactsPrivacyNotice,
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            }
                            if (contactsState == ContactsMatchState.PermissionDenied || permissionDeniedNote != null) {
                                Text(
                                    text = permissionDeniedNote ?: strings.contactsPermissionDeniedError,
                                    color = ErrorColor,
                                    fontSize = 12.sp,
                                    modifier = Modifier.testTag("calls_contacts_permission_denied_text")
                                )
                            }
                            Button(
                                onClick = onRequestContactsPermission,
                                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("calls_contacts_permission_button")
                            ) {
                                Icon(Icons.Filled.Contacts, contentDescription = null, tint = Color.White)
                                Spacer(Modifier.size(8.dp))
                                Text(strings.showContactsPermissionBtn, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            is ContactsMatchState.ConsentRequired -> {
                item {
                    Surface(
                        color = ImiSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Blue.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calls_contacts_consent_card")
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = Teal, modifier = Modifier.size(18.dp))
                                Text(
                                    text = strings.contactsConsentTitle,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                            Text(
                                text = strings.contactsConsentBody,
                                color = TextMuted,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                            Button(
                                onClick = onGrantContactsConsent,
                                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("calls_contacts_consent_button")
                            ) {
                                Text(strings.contactsConsentGrantBtn, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            ContactsMatchState.Loading -> {
                item {
                    Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Blue)
                    }
                }
            }

            is ContactsMatchState.EmptyNoMatches -> {
                item {
                    Surface(
                        color = ImiSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calls_contacts_empty_matches_card")
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = strings.contactsNoMatchesTitle,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = strings.contactsNoMatchesBody,
                                color = TextMuted,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                            Text(
                                text = "${strings.contactsScannedCountPrefix} ${contactsState.scannedContactsCount}",
                                color = Blue,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (!contactsState.backendMatchSupported) {
                                Surface(
                                    color = SurfaceRaised,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = strings.contactsNoMatchesSparkNote,
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = strings.contactsBackendMatchNote,
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                            }
                            contactsMatchError?.let { errText ->
                                Text(
                                    text = errText,
                                    color = ErrorColor,
                                    fontSize = 11.sp
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    shareImiInvite(
                                        context = context,
                                        inviteMessage = "${strings.inviteFriend} — ${strings.appName}"
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("calls_contacts_invite_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, tint = Teal)
                                Spacer(Modifier.size(6.dp))
                                Text(strings.inviteFriend, color = Teal)
                            }
                        }
                    }
                }
            }

            is ContactsMatchState.Matched -> {
                items(contactsState.contacts.take(60), key = { it.uid }) { contact ->
                    MatchedImiContactCard(
                        contact = contact,
                        onStartWebRtcCall = onStartWebRtcFriendCall
                    )
                }
            }
        }

        callsError?.let { err ->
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
                        text = ServerErrorMapper.toLocalizedMessage(err, language, strings.academyServerErrorFallback),
                        color = ErrorColor,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        item {
            Text("${strings.callHistoryHeader} (${calls.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }

        if (calls.isEmpty()) {
            item {
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = strings.noCallsHistory,
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(calls, key = { it.id }) { call ->
                Surface(
                    color = ImiSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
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
                                text = if (call.mode == "video") strings.callsVideoCallMode else strings.callsVoiceCallMode,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            val statusLabel = when (call.status) {
                                "ringing" -> strings.callsStatusRinging
                                "connecting" -> strings.callsStatusConnecting
                                "accepted", "connected" -> strings.callsStatusConnected
                                "declined", "rejected" -> strings.callsStatusDeclined
                                "missed" -> strings.callsStatusMissed
                                "failed" -> strings.callsStatusFailed
                                "ended" -> strings.callsStatusEnded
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

@Composable
private fun MatchedImiContactCard(
    contact: MatchedImiContact,
    onStartWebRtcCall: ((calleeUid: String, peerName: String, kind: CallKind) -> Unit)?
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("matched_imi_contact_${contact.uid}")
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
                    if (!contact.photoPath.isNullOrBlank()) {
                        AsyncImage(
                            model = contact.photoPath,
                            contentDescription = contact.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                        )
                    } else {
                        Text(
                            text = contact.displayName.take(1).uppercase().ifBlank { "I" },
                            color = Teal,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp
                        )
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = contact.displayName,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = strings.contactsVerifiedBadge,
                        tint = Teal,
                        modifier = Modifier.size(14.dp)
                    )
                }
                val subtitle = buildString {
                    if (contact.username.isNotBlank()) {
                        append("@")
                        append(contact.username)
                        append(" • ")
                    }
                    append(strings.contactsVerifiedBadge)
                    if (contact.localContactName.isNotBlank() &&
                        !contact.localContactName.equals(contact.displayName, ignoreCase = true)
                    ) {
                        append(" • ")
                        append(contact.localContactName)
                    }
                }
                Text(
                    text = subtitle,
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (ImiApiClient.CALLS_BACKEND_SUPPORTED && onStartWebRtcCall != null) {
                IconButton(
                    onClick = { onStartWebRtcCall(contact.uid, contact.displayName, CallKind.AUDIO) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Call, contentDescription = strings.callsVoiceCallMode, tint = Teal)
                }
                IconButton(
                    onClick = { onStartWebRtcCall(contact.uid, contact.displayName, CallKind.VIDEO) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Videocam, contentDescription = strings.callsVideoCallMode, tint = Blue)
                }
            }
        }
    }
}
