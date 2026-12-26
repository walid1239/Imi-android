package com.walid.chat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.walid.chat.core.ContactsMatchState
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.core.PhoneContactsHelper
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.ProfileSearchMatcher
import com.walid.chat.core.RegisteredContactsMatcher
import com.walid.chat.core.ServerErrorMapper
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.FriendItem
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun SearchUsersAndContactsDialog(
    myPhone: String,
    chatRepository: FirebaseChatRepository,
    socialRepository: SocialAcademyRepository,
    friends: List<FriendItem> = emptyList(),
    incomingRequests: List<FriendRequestItem> = emptyList(),
    outgoingRequests: List<FriendRequestItem> = emptyList(),
    onEditMyPhone: () -> Unit,
    onChatReady: (Chat) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current

    val locale = remember(language) { Locale(language.code) }
    val allCountries = remember(locale) { loadAllCountriesForLocale(locale) }
    val defaultCountry = remember(allCountries) {
        allCountries.firstOrNull { it.regionCode == "MA" }
            ?: allCountries.firstOrNull()
            ?: CountryDialEntry("MA", "+212", "Morocco", "🇲🇦")
    }
    var selectedCountry by remember(defaultCountry) { mutableStateOf(defaultCountry) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<PublicProfile>>(emptyList()) }
    var directPhoneMatchedUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var locallyRequestedUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var locallyAcceptedUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var locallyCancelledRequestIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var cancellingRequestId by remember { mutableStateOf<String?>(null) }
    var contactsRefreshNonce by remember { mutableIntStateOf(0) }

    val friendUids = remember(friends, locallyAcceptedUids) {
        friends.map { it.profile.uid }.toSet() + locallyAcceptedUids
    }
    val incomingByUid = remember(incomingRequests) {
        incomingRequests.associateBy { it.fromUid }
    }
    val activeOutgoingRequests = remember(outgoingRequests, locallyCancelledRequestIds) {
        outgoingRequests.filter { it.id !in locallyCancelledRequestIds }
    }
    val outgoingByUid = remember(activeOutgoingRequests) {
        activeOutgoingRequests.associateBy { it.toUid }
    }
    val outgoingUids = remember(outgoingByUid, locallyRequestedUids) {
        outgoingByUid.keys + locallyRequestedUids
    }

    val currentUid = remember(socialRepository) { socialRepository.currentUid().orEmpty() }
    var hasContactsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasContactsConsent by remember(currentUid) {
        mutableStateOf(PhoneDirectoryPreferences.hasContactsUploadConsent(context, currentUid))
    }
    var scannedContacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }
    var contactsMatchError by remember { mutableStateOf<String?>(null) }
    var matchState by remember(currentUid) {
        mutableStateOf<ContactsMatchState>(
            when {
                !hasContactsPermission -> ContactsMatchState.PermissionRequired
                !hasContactsConsent -> ContactsMatchState.ConsentRequired()
                else -> ContactsMatchState.Loading
            }
        )
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPermission = granted
        matchState = when {
            !granted -> ContactsMatchState.PermissionDenied
            !hasContactsConsent -> ContactsMatchState.ConsentRequired()
            else -> ContactsMatchState.Loading
        }
    }

    val phoneOnlyHint = remember(language) {
        when (language) {
            com.walid.chat.core.AppLanguage.ARABIC -> "أدخل رقم الهاتف مع رمز الدولة للبحث عن حساب مسجل فقط."
            com.walid.chat.core.AppLanguage.FRENCH -> "Entrez un numéro avec indicatif pour rechercher un compte inscrit."
            com.walid.chat.core.AppLanguage.SPANISH -> "Ingresa un número con código de país para buscar una cuenta registrada."
            com.walid.chat.core.AppLanguage.GERMAN -> "Gib eine Nummer mit Landesvorwahl ein, um ein registriertes Konto zu suchen."
            com.walid.chat.core.AppLanguage.TURKISH -> "Kayıtlı bir hesap aramak için ülke koduyla telefon numarası girin."
            com.walid.chat.core.AppLanguage.ENGLISH -> "Enter a phone number with country code to find a registered account."
        }
    }

    suspend fun runPhoneOnlySearch(rawQuery: String, countryDialCode: String, isExplicitSubmit: Boolean = false) {
        val trimmedQuery = rawQuery.trim()
        if (trimmedQuery.isBlank()) {
            searching = false
            results = emptyList()
            directPhoneMatchedUids = emptySet()
            feedback = null
            return
        }
        val phoneCandidateContacts = PhoneDirectoryPreferences.generateE164Candidates(trimmedQuery, countryDialCode)
        val digitCount = trimmedQuery.count { it.isDigit() }
        if (digitCount < 6 || phoneCandidateContacts.isEmpty()) {
            searching = false
            results = emptyList()
            directPhoneMatchedUids = emptySet()
            feedback = if (isExplicitSubmit || digitCount >= 3) {
                strings.phoneSearchInvalidNumberFeedback
            } else {
                null
            }
            return
        }
        searching = true
        feedback = null
        val directPhoneResult = socialRepository.findUserByPhoneNumber(trimmedQuery, countryDialCode)
        val directPhoneProfile = directPhoneResult.getOrNull()
        if (directPhoneProfile != null) {
            results = listOf(directPhoneProfile)
            directPhoneMatchedUids = setOf(directPhoneProfile.uid)
            feedback = null
        } else if (directPhoneResult.isSuccess) {
            results = emptyList()
            directPhoneMatchedUids = emptySet()
            feedback = strings.chatsSearchEmpty
        } else {
            results = emptyList()
            directPhoneMatchedUids = emptySet()
            feedback = ServerErrorMapper.toLocalizedMessage(
                directPhoneResult.exceptionOrNull(),
                language,
                strings.chatsSearchEmpty
            )
        }
        searching = false
    }

    LaunchedEffect(selectedTab, query, selectedCountry) {
        if (selectedTab != 0) return@LaunchedEffect
        if (query.isBlank()) {
            results = emptyList()
            directPhoneMatchedUids = emptySet()
            feedback = null
            searching = false
            return@LaunchedEffect
        }
        delay(250L)
        runPhoneOnlySearch(query, selectedCountry.dialCode, isExplicitSubmit = false)
    }

    LaunchedEffect(selectedTab, hasContactsPermission, hasContactsConsent, query, contactsRefreshNonce, selectedCountry) {
        if (selectedTab == 1 && hasContactsPermission) {
            if (!hasContactsConsent) {
                matchState = ContactsMatchState.ConsentRequired()
                return@LaunchedEffect
            }
            matchState = ContactsMatchState.Loading
            scannedContacts = PhoneContactsHelper.loadDeviceContacts(context, selectedCountry.dialCode)
            if (scannedContacts.isEmpty()) {
                contactsMatchError = null
                matchState = ContactsMatchState.EmptyNoMatches(
                    scannedContactsCount = 0,
                    backendMatchSupported = RegisteredContactsMatcher.CONTACTS_MATCH_BACKEND_SUPPORTED
                )
            } else {
                socialRepository.matchRegisteredContacts(scannedContacts, query, selectedCountry.dialCode)
                    .onSuccess { (matched, configured) ->
                        contactsMatchError = null
                        matchState = if (matched.isEmpty()) {
                            ContactsMatchState.EmptyNoMatches(
                                scannedContactsCount = scannedContacts.size,
                                backendMatchSupported = configured
                            )
                        } else {
                            ContactsMatchState.Matched(matched)
                        }
                    }
                    .onFailure { err ->
                        contactsMatchError = ServerErrorMapper.toLocalizedMessage(
                            err,
                            language,
                            strings.offlineBanner
                        )
                        matchState = ContactsMatchState.EmptyNoMatches(
                            scannedContactsCount = scannedContacts.size,
                            backendMatchSupported = RegisteredContactsMatcher.CONTACTS_MATCH_BACKEND_SUPPORTED
                        )
                    }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        title = {
            Text(
                text = strings.chatsSearchTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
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
                            Text(strings.phoneSettingsTitle, color = TextMuted, fontSize = 11.sp)
                            Text(
                                text = myPhone.ifBlank { strings.noPhoneAddedYet },
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                        if (myPhone.isBlank()) {
                            TextButton(
                                onClick = onEditMyPhone,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = strings.add,
                                    color = Teal,
                                    fontSize = 12.sp
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = strings.phoneBoundBadge,
                                tint = Teal,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Surface(
                    color = SurfaceRaised,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = if (selectedTab == 0) Blue else Color.Transparent,
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { selectedTab = 0 }
                                .testTag("search_by_phone_tab")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = strings.contactsSearchUsersTab,
                                    color = if (selectedTab == 0) Color.White else TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        Surface(
                            color = if (selectedTab == 1) Blue else Color.Transparent,
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { selectedTab = 1 }
                                .testTag("search_from_contacts_tab")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = strings.contactsPhoneMatchTab,
                                    color = if (selectedTab == 1) Color.White else TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                if (selectedTab == 0) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            CompactCountryDialSelector(
                                selectedCountry = selectedCountry,
                                allCountries = allCountries,
                                onSelectCountry = { selectedCountry = it },
                                testTag = "search_country_dial_picker"
                            )
                            OutlinedTextField(
                                value = query,
                                onValueChange = { input ->
                                    query = input.filter { ch ->
                                        ch.isDigit() || ch == '+' || ch == ' ' || ch == '-' || ch == '(' || ch == ')'
                                    }
                                },
                                label = { Text(strings.phoneOnboardingLabel) },
                                placeholder = { Text(strings.phoneOnboardingPlaceholder) },
                                supportingText = {
                                    Text(phoneOnlyHint, color = TextMuted, fontSize = 11.sp)
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Phone,
                                    imeAction = ImeAction.Search
                                ),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        scope.launch {
                                            runPhoneOnlySearch(query, selectedCountry.dialCode, isExplicitSubmit = true)
                                        }
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("search_users_input")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = !searching,
                            onClick = {
                                scope.launch {
                                    runPhoneOnlySearch(query, selectedCountry.dialCode, isExplicitSubmit = true)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Blue),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("search_users_submit")
                        ) {
                            if (searching) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Phone, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(strings.search, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedButton(
                            onClick = { selectedTab = 1 },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("search_open_contacts_button")
                        ) {
                            Icon(Icons.Filled.Contacts, contentDescription = strings.contactsPhoneMatchTab, tint = Teal, modifier = Modifier.size(18.dp))
                        }
                    }
                    feedback?.let {
                        Text(it, color = TextMuted, fontSize = 12.sp)
                        if (results.isEmpty() && query.count { ch -> ch.isDigit() } >= 6) {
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
                                    .testTag("search_invite_friend_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, tint = Teal)
                                Spacer(Modifier.size(6.dp))
                                Text(strings.inviteFriend, color = Teal)
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(results, key = { it.uid }) { profile ->
                            val isFriend = profile.uid in friendUids
                            val incomingReq = incomingByUid[profile.uid]
                            val isOutgoing = profile.uid in outgoingUids
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_user_card_${profile.uid}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = profile.displayName,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (profile.uid in directPhoneMatchedUids) {
                                                Text(
                                                    text = strings.phoneSearchDirectBadge,
                                                    color = Teal,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.testTag("search_phone_match_badge_${profile.uid}")
                                                )
                                            }
                                        }
                                        if (isFriend) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.CheckCircle,
                                                    contentDescription = strings.chatsAlreadyFriendBadge,
                                                    tint = SuccessColor,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = strings.chatsAlreadyFriendBadge,
                                                    color = SuccessColor,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                    val metaParts = buildList {
                                        if (!profile.username.isNullOrBlank()) {
                                            add("@${profile.username.removePrefix("@")}")
                                        }
                                        if (!profile.city.isNullOrBlank()) {
                                            add(profile.city)
                                        }
                                    }
                                    if (metaParts.isNotEmpty()) {
                                        Text(
                                            text = metaParts.joinToString(" • "),
                                            color = TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        when {
                                            isFriend -> Unit
                                            incomingReq != null -> {
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        socialRepository.acceptFriendRequest(incomingReq.id)
                                                            .onSuccess {
                                                                locallyAcceptedUids = locallyAcceptedUids + profile.uid
                                                                feedback = strings.chatsAcceptBtn
                                                            }
                                                            .onFailure {
                                                                feedback = ServerErrorMapper.toLocalizedMessage(
                                                                    it,
                                                                    language,
                                                                    strings.offlineBanner
                                                                )
                                                            }
                                                    }
                                                }) { Text(strings.chatsAcceptBtn, color = SuccessColor) }
                                            }
                                            isOutgoing -> {
                                                val existingReq = outgoingByUid[profile.uid]
                                                Text(
                                                    text = strings.chatsRequestSentLabel,
                                                    color = TextMuted,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                if (existingReq != null) {
                                                    TextButton(
                                                        enabled = cancellingRequestId == null,
                                                        onClick = {
                                                            cancellingRequestId = existingReq.id
                                                            scope.launch {
                                                                socialRepository.cancelFriendRequest(existingReq.id)
                                                                    .onSuccess {
                                                                        locallyCancelledRequestIds =
                                                                            locallyCancelledRequestIds + existingReq.id
                                                                        locallyRequestedUids =
                                                                            locallyRequestedUids - profile.uid
                                                                        feedback = strings.friendsRequestCancelledMsg
                                                                    }
                                                                    .onFailure {
                                                                        feedback = ServerErrorMapper.toLocalizedMessage(
                                                                            it,
                                                                            language,
                                                                            strings.offlineBanner
                                                                        )
                                                                    }
                                                                cancellingRequestId = null
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("search_cancel_request_${profile.uid}")
                                                    ) {
                                                        Text(strings.friendsCancelRequestBtn, color = ErrorColor, fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                            else -> {
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        socialRepository.sendFriendRequest(profile.uid)
                                                            .onSuccess {
                                                                locallyRequestedUids = locallyRequestedUids + profile.uid
                                                                feedback = strings.chatsRequestSentLabel
                                                            }
                                                            .onFailure {
                                                                feedback = ServerErrorMapper.toLocalizedMessage(
                                                                    it,
                                                                    language,
                                                                    strings.offlineBanner
                                                                )
                                                            }
                                                    }
                                                }) { Text(strings.chatsSendFriendRequestBtn, color = Purple) }
                                            }
                                        }
                                        TextButton(onClick = {
                                            scope.launch {
                                                chatRepository.createDirectConversation(profile.uid)
                                                    .onSuccess { convId ->
                                                        onChatReady(
                                                            Chat(
                                                                id = convId,
                                                                title = profile.displayName,
                                                                lastMessage = "",
                                                                timestamp = "",
                                                                otherUid = profile.uid
                                                            )
                                                        )
                                                    }
                                                    .onFailure {
                                                        feedback = ServerErrorMapper.toLocalizedMessage(
                                                            it,
                                                            language,
                                                            strings.offlineBanner
                                                        )
                                                    }
                                            }
                                        }) { Text(strings.startConversation, color = Blue) }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        color = Teal.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Teal.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, tint = Teal, modifier = Modifier.size(16.dp))
                            Text(
                                text = strings.contactsPrivacyNotice,
                                color = TextMuted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    when (val state = matchState) {
                        ContactsMatchState.PermissionRequired,
                        ContactsMatchState.PermissionDenied -> {
                            if (state is ContactsMatchState.PermissionDenied) {
                                Text(
                                    text = strings.contactsPermissionDeniedError,
                                    color = ErrorColor,
                                    fontSize = 12.sp
                                )
                            }
                            OutlinedButton(
                                onClick = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("contacts_permission_button")
                            ) {
                                Icon(Icons.Filled.Contacts, contentDescription = null, tint = Teal)
                                Spacer(Modifier.size(8.dp))
                                Text(strings.showContactsPermissionBtn)
                            }
                        }

                        is ContactsMatchState.ConsentRequired -> {
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Blue.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("contacts_consent_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = strings.contactsConsentTitle,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = strings.contactsConsentBody,
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Button(
                                        onClick = {
                                            if (currentUid.isNotBlank()) {
                                                PhoneDirectoryPreferences.setContactsUploadConsent(context, currentUid, true)
                                            }
                                            hasContactsConsent = true
                                            matchState = ContactsMatchState.Loading
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("contacts_consent_button")
                                    ) {
                                        Text(strings.contactsConsentGrantBtn, color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        ContactsMatchState.Loading -> {
                            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                        }

                        is ContactsMatchState.EmptyNoMatches -> {
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, DividerColor),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("contacts_no_matches_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        Icons.Filled.PersonSearch,
                                        contentDescription = null,
                                        tint = Teal,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Text(
                                        text = strings.contactsNoMatchesTitle,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = "${strings.contactsScannedCountPrefix}: ${state.scannedContactsCount}",
                                        color = Teal,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = strings.contactsNoMatchesBody,
                                        color = TextMuted,
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp
                                    )
                                    if (!state.backendMatchSupported) {
                                        Text(
                                            text = strings.contactsNoMatchesSparkNote,
                                            color = TextMuted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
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
                                        onClick = { selectedTab = 0 },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("contacts_switch_to_search_button")
                                    ) {
                                        Icon(Icons.Filled.PersonSearch, contentDescription = null, tint = Teal)
                                        Spacer(Modifier.size(8.dp))
                                        Text(strings.contactsSearchUsersTab)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { contactsRefreshNonce += 1 },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("contacts_refresh_button")
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, tint = Blue)
                                            Spacer(Modifier.size(4.dp))
                                            Text(strings.refreshBtn)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                shareImiInvite(
                                                    context = context,
                                                    inviteMessage = "${strings.inviteFriend} — ${strings.appName}"
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("contacts_invite_friend_button")
                                        ) {
                                            Icon(Icons.Filled.Share, contentDescription = null, tint = Teal)
                                            Spacer(Modifier.size(4.dp))
                                            Text(strings.inviteFriend)
                                        }
                                    }
                                }
                            }
                        }

                        is ContactsMatchState.Matched -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    label = { Text(strings.searchContactsPlaceholder) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { contactsRefreshNonce += 1 },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("contacts_refresh_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = strings.refreshBtn, tint = Blue)
                                }
                            }
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(state.contacts, key = { it.uid }) { contact ->
                                    Surface(
                                        color = SurfaceRaised,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("matched_contact_dialog_${contact.uid}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Surface(
                                                color = Teal.copy(alpha = 0.2f),
                                                shape = CircleShape,
                                                modifier = Modifier.size(36.dp)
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
                                                            text = contact.displayName.take(1).uppercase(),
                                                            color = Teal,
                                                            fontWeight = FontWeight.Bold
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
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 13.sp,
                                                        maxLines = 1
                                                    )
                                                    Icon(
                                                        Icons.Filled.Verified,
                                                        contentDescription = strings.contactsVerifiedBadge,
                                                        tint = Teal,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                                val subtitle = buildString {
                                                    if (contact.username.isNotBlank()) {
                                                        append("@")
                                                        append(contact.username)
                                                    }
                                                    if (contact.localContactName.isNotBlank() &&
                                                        contact.localContactName != contact.displayName
                                                    ) {
                                                        if (isNotEmpty()) append(" • ")
                                                        append(contact.localContactName)
                                                    }
                                                }
                                                if (subtitle.isNotBlank()) {
                                                    Text(
                                                        text = subtitle,
                                                        color = TextMuted,
                                                        fontSize = 11.sp,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    chatRepository.createDirectConversation(contact.uid)
                                                        .onSuccess { convId ->
                                                            onChatReady(
                                                                Chat(
                                                                    id = convId,
                                                                    title = contact.displayName,
                                                                    lastMessage = "",
                                                                    timestamp = "",
                                                                    otherUid = contact.uid
                                                                )
                                                            )
                                                        }
                                                        .onFailure {
                                                            feedback = ServerErrorMapper.toLocalizedMessage(
                                                                it,
                                                                language,
                                                                strings.offlineBanner
                                                            )
                                                        }
                                                }
                                            }) { Text(strings.navChats, color = Blue, fontSize = 12.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(strings.close)
            }
        }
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
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var filterQuery by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    var cancellingId by remember { mutableStateOf<String?>(null) }
    val normalizedFilter = remember(filterQuery) { ProfileSearchMatcher.normalizeForSearch(filterQuery) }
    val filteredIncoming = remember(incoming, normalizedFilter) {
        if (normalizedFilter.isEmpty()) incoming
        else incoming.filter {
            val name = ProfileSearchMatcher.normalizeForSearch(
                "${it.otherProfile?.displayName.orEmpty()} ${it.otherProfile?.username.orEmpty()} ${it.fromUid}"
            )
            name.contains(normalizedFilter)
        }
    }
    val filteredOutgoing = remember(outgoing, normalizedFilter) {
        if (normalizedFilter.isEmpty()) outgoing
        else outgoing.filter {
            val name = ProfileSearchMatcher.normalizeForSearch(
                "${it.otherProfile?.displayName.orEmpty()} ${it.otherProfile?.username.orEmpty()} ${it.toUid}"
            )
            name.contains(normalizedFilter)
        }
    }
    val filteredFriends = remember(friends, normalizedFilter) {
        if (normalizedFilter.isEmpty()) friends
        else friends.filter {
            ProfileSearchMatcher.scoreMatch(it, filterQuery) > 0
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ImiSurface,
        title = {
            Text(
                text = strings.chatsFriendsModalTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    label = { Text(strings.chatsSearchHintWithUid) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("friends_dialog_filter_input")
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    statusMsg?.let { msg ->
                        item { Text(msg, color = SuccessColor, fontSize = 12.sp) }
                    }
                    if (filteredIncoming.isNotEmpty()) {
                        item {
                            Text(
                                text = strings.chatsReceivedRequests,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        items(filteredIncoming, key = { it.id }) { req ->
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(
                                        text = req.otherProfile?.displayName ?: req.fromUid.take(8),
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row {
                                        TextButton(onClick = {
                                            scope.launch {
                                                socialRepository.acceptFriendRequest(req.id)
                                                    .onSuccess { statusMsg = strings.chatsAcceptBtn }
                                                    .onFailure {
                                                        statusMsg = ServerErrorMapper.toLocalizedMessage(
                                                            it,
                                                            language,
                                                            strings.offlineBanner
                                                        )
                                                    }
                                            }
                                        }) { Text(strings.chatsAcceptBtn, color = SuccessColor) }
                                        TextButton(onClick = {
                                            scope.launch {
                                                socialRepository.rejectFriendRequest(req.id)
                                                    .onSuccess { statusMsg = strings.chatsRejectBtn }
                                                    .onFailure {
                                                        statusMsg = ServerErrorMapper.toLocalizedMessage(
                                                            it,
                                                            language,
                                                            strings.offlineBanner
                                                        )
                                                    }
                                            }
                                        }) { Text(strings.chatsRejectBtn, color = ErrorColor) }
                                    }
                                }
                            }
                        }
                    }
                    if (filteredOutgoing.isNotEmpty()) {
                        item {
                            Text(
                                text = "${strings.chatsSentRequests} (${filteredOutgoing.size})",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        items(filteredOutgoing, key = { it.id }) { req ->
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = req.otherProfile?.displayName ?: req.toUid.take(8),
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (!req.otherProfile?.username.isNullOrBlank()) {
                                            Text(
                                                text = "@${req.otherProfile?.username}",
                                                color = TextMuted,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = strings.chatsRequestSentLabel,
                                            color = TextMuted,
                                            fontSize = 11.sp
                                        )
                                        TextButton(
                                            enabled = cancellingId == null,
                                            onClick = {
                                                cancellingId = req.id
                                                scope.launch {
                                                    socialRepository.cancelFriendRequest(req.id)
                                                        .onSuccess { statusMsg = strings.friendsRequestCancelledMsg }
                                                        .onFailure {
                                                            statusMsg = ServerErrorMapper.toLocalizedMessage(
                                                                it,
                                                                language,
                                                                strings.offlineBanner
                                                            )
                                                        }
                                                    cancellingId = null
                                                }
                                            },
                                            modifier = Modifier.testTag("friends_cancel_request_${req.id}")
                                        ) {
                                            Text(strings.friendsCancelRequestBtn, color = ErrorColor, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Text(
                            text = "${strings.chatsMyFriends} (${filteredFriends.size})",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                    if (filteredFriends.isEmpty()) {
                        item {
                            Text(
                                text = if (normalizedFilter.isEmpty()) strings.chatsNoFriendsYet else strings.chatsSearchEmpty,
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        items(filteredFriends, key = { it.uid }) { friend ->
                            Surface(
                                color = SurfaceRaised,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = friend.displayName,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (!friend.username.isNullOrBlank()) {
                                            Text(
                                                text = "@${friend.username}",
                                                color = TextMuted,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    Row {
                                        TextButton(onClick = {
                                            scope.launch {
                                                chatRepository.createDirectConversation(friend.uid)
                                                    .onSuccess { id ->
                                                        onOpenChat(
                                                            Chat(
                                                                id = id,
                                                                title = friend.displayName,
                                                                lastMessage = "",
                                                                timestamp = "",
                                                                otherUid = friend.uid
                                                            )
                                                        )
                                                    }
                                                    .onFailure {
                                                        statusMsg = ServerErrorMapper.toLocalizedMessage(
                                                            it,
                                                            language,
                                                            strings.offlineBanner
                                                        )
                                                    }
                                            }
                                        }) { Text(strings.navChats, color = Blue) }
                                        TextButton(onClick = {
                                            scope.launch {
                                                socialRepository.removeFriend(friend.uid)
                                                    .onFailure {
                                                        statusMsg = ServerErrorMapper.toLocalizedMessage(
                                                            it,
                                                            language,
                                                            strings.offlineBanner
                                                        )
                                                    }
                                            }
                                        }) { Text(strings.delete, color = ErrorColor) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(strings.close) } }
    )
}

@Composable
internal fun CreateGroupDialog(
    friends: List<PublicProfile>,
    chatRepository: FirebaseChatRepository,
    onGroupCreated: (Chat) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    var name by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        containerColor = ImiSurface,
        title = {
            Text(
                text = strings.chatsNewGroupTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text(strings.chatsGroupNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(strings.chatsSelectFriendsLabel, color = TextMuted, fontSize = 12.sp)
                if (friends.size < 2) {
                    Text(strings.chatsNoFriendsYet, color = ErrorColor, fontSize = 12.sp)
                } else {
                    friends.forEach { friend ->
                        val checked = friend.uid in selectedIds
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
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
                                onGroupCreated(
                                    Chat(
                                        id = id,
                                        title = name.trim(),
                                        lastMessage = "",
                                        timestamp = "",
                                        type = "group"
                                    )
                                )
                            }
                            .onFailure {
                                error = ServerErrorMapper.toLocalizedMessage(
                                    it,
                                    language,
                                    strings.offlineBanner
                                )
                            }
                        creating = false
                    }
                }
            ) { Text(if (creating) strings.loadingLabel else strings.chatsCreateGroupBtn) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.close) } }
    )
}
