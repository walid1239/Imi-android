package com.walid.chat.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.walid.chat.core.FirestoreProvider
import com.walid.chat.core.LocalAppLanguage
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
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal data class CountryDialEntry(
    val regionCode: String,
    val dialCode: String,
    val name: String,
    val flagEmoji: String
)

private fun regionToFlagEmoji(regionCode: String): String {
    if (regionCode.length != 2) return "🌍"
    val first = Character.codePointAt(regionCode.uppercase(Locale.US), 0) - 0x41 + 0x1F1E6
    val second = Character.codePointAt(regionCode.uppercase(Locale.US), 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

internal fun loadAllCountriesForLocale(locale: Locale): List<CountryDialEntry> {
    val util = PhoneNumberUtil.getInstance()
    return util.supportedRegions
        .asSequence()
        .filter { it.length == 2 }
        .mapNotNull { region ->
            val code = util.getCountryCodeForRegion(region)
            if (code <= 0) return@mapNotNull null
            val displayName = Locale("", region).getDisplayCountry(locale)
                .takeIf { it.isNotBlank() && it != region }
                ?: Locale("", region).getDisplayCountry(Locale.ENGLISH)
                    .ifBlank { region }
            CountryDialEntry(
                regionCode = region,
                dialCode = "+$code",
                name = displayName,
                flagEmoji = regionToFlagEmoji(region)
            )
        }
        .sortedWith(
            compareBy<CountryDialEntry> {
                when (it.regionCode) {
                    "MA" -> 0
                    "DZ" -> 1
                    "TN" -> 2
                    "EG" -> 3
                    "SA" -> 4
                    "AE" -> 5
                    "FR" -> 6
                    else -> 10
                }
            }.thenBy { it.name.lowercase(locale) }
        )
        .toList()
}

internal fun shareImiInvite(context: Context, inviteMessage: String) {
    runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, inviteMessage)
        }
        val chooser = Intent.createChooser(sendIntent, null)
        if (context !is android.app.Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}

@Composable
internal fun CompactCountryDialSelector(
    selectedCountry: CountryDialEntry,
    allCountries: List<CountryDialEntry>,
    onSelectCountry: (CountryDialEntry) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "compact_country_picker_button"
) {
    val strings = LocalAppStrings.current
    val appLanguage = LocalAppLanguage.current
    val locale = remember(appLanguage) { Locale(appLanguage.code) }
    var showPicker by remember { mutableStateOf(false) }
    var countrySearch by remember { mutableStateOf("") }

    if (showPicker) {
        val filtered = remember(allCountries, countrySearch) {
            val q = countrySearch.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) allCountries
            else allCountries.filter {
                it.name.lowercase(locale).contains(q) ||
                    it.dialCode.contains(q) ||
                    it.regionCode.lowercase(Locale.US).contains(q)
            }
        }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            containerColor = ImiSurface,
            title = {
                Text(
                    text = strings.phoneChooseCountryTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = countrySearch,
                        onValueChange = { countrySearch = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        placeholder = { Text(strings.phoneSearchCountryPlaceholder) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(filtered, key = { it.regionCode }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        onSelectCountry(entry)
                                        showPicker = false
                                        countrySearch = ""
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(entry.flagEmoji, fontSize = 20.sp)
                                Text(
                                    text = entry.name,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = entry.dialCode,
                                        color = Teal,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(strings.close, color = TextMuted)
                }
            }
        )
    }

    OutlinedButton(
        onClick = { showPicker = true },
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(selectedCountry.flagEmoji, fontSize = 16.sp)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = selectedCountry.dialCode,
                    color = Teal,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Icon(Icons.Filled.ArrowDropDown, contentDescription = strings.phoneSettingsTitle, tint = TextMuted)
        }
    }
}

/**
 * Zero-dollar phone binding dialog using libphonenumber E.164 validation and a global
 * searchable country picker (all supported countries with flags and dial codes).
 *
 * Does NOT call Firebase Phone Auth SMS (no paid SMS billing) and NEVER signs users in
 * with a phone number. Explicitly discloses that format validation does not prove ownership.
 */
@Composable
internal fun PhoneOnboardingDialog(
    initialPhone: String = "",
    userEmail: String = "",
    isFirstTimePrompt: Boolean = true,
    onSavePhone: suspend (String) -> Result<Unit>,
    onSkip: () -> Unit = {},
    onSignOut: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val appLanguage = LocalAppLanguage.current
    val locale = remember(appLanguage) { Locale(appLanguage.code) }
    val allCountries = remember(locale) { loadAllCountriesForLocale(locale) }

    val defaultCountry = remember(allCountries, initialPhone) {
        val trimmed = initialPhone.trim()
        allCountries
            .filter { trimmed.startsWith(it.dialCode) }
            .maxByOrNull { it.dialCode.length }
            ?: allCountries.firstOrNull { it.regionCode == "MA" }
            ?: CountryDialEntry("MA", "+212", "Morocco", regionToFlagEmoji("MA"))
    }

    var selectedCountry by remember(defaultCountry) { mutableStateOf(defaultCountry) }
    var showCountryPicker by remember { mutableStateOf(false) }
    var countrySearch by remember { mutableStateOf("") }

    var localNumber by remember(initialPhone, defaultCountry) {
        mutableStateOf(
            initialPhone.trim()
                .removePrefix(defaultCountry.dialCode)
                .removePrefix("+")
                .trim()
        )
    }
    var confirmLocalNumber by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var firstFieldError by remember { mutableStateOf(false) }
    var confirmFieldError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val normalizedPreview = remember(localNumber, selectedCountry.dialCode) {
        PhoneDirectoryPreferences.combineWithCountryCode(localNumber, selectedCountry.dialCode)
    }

    if (showCountryPicker) {
        val filtered = remember(allCountries, countrySearch) {
            val q = countrySearch.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) allCountries
            else allCountries.filter {
                it.name.lowercase(locale).contains(q) ||
                    it.dialCode.contains(q) ||
                    it.regionCode.lowercase(Locale.US).contains(q)
            }
        }
        AlertDialog(
            onDismissRequest = { showCountryPicker = false },
            containerColor = ImiSurface,
            title = {
                Text(
                    text = strings.phoneChooseCountryTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = countrySearch,
                        onValueChange = { countrySearch = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        placeholder = { Text(strings.phoneSearchCountryPlaceholder) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_country_search_input")
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(filtered, key = { it.regionCode }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        selectedCountry = entry
                                        showCountryPicker = false
                                        countrySearch = ""
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(entry.flagEmoji, fontSize = 20.sp)
                                Text(
                                    text = entry.name,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = entry.dialCode,
                                        color = Teal,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCountryPicker = false }) {
                    Text(strings.close, color = TextMuted)
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = {
            if (!isFirstTimePrompt && !busy) {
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
                text = strings.phoneOnboardingTitle,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                Surface(
                    color = Blue.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Blue.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, tint = Blue, modifier = Modifier.size(16.dp))
                        Text(
                            text = strings.phoneFormatDisclosureNote,
                            color = TextPrimary,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
                Text(
                    text = strings.phoneOnboardingMandatoryNote,
                    color = TextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )

                OutlinedButton(
                    onClick = { showCountryPicker = true },
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("phone_country_picker_button")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(selectedCountry.flagEmoji, fontSize = 20.sp)
                        Text(
                            text = selectedCountry.name,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = selectedCountry.dialCode,
                                color = Teal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = TextMuted)
                    }
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    val phoneFieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Blue,
                        unfocusedBorderColor = TextMuted.copy(alpha = 0.55f),
                        errorBorderColor = ErrorColor,
                        focusedLabelColor = Blue,
                        unfocusedLabelColor = TextMuted,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                    OutlinedTextField(
                        value = localNumber,
                        onValueChange = {
                            localNumber = it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '+' }.take(18)
                            validationError = null
                            firstFieldError = false
                        },
                        label = { Text(strings.phoneOnboardingLabel) },
                        placeholder = { Text(strings.phoneOnboardingPlaceholder) },
                        supportingText = if (normalizedPreview.isNotBlank()) {
                            { Text(normalizedPreview, color = Teal, fontSize = 11.sp) }
                        } else null,
                        isError = firstFieldError,
                        singleLine = true,
                        colors = phoneFieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_onboarding_input")
                    )
                    OutlinedTextField(
                        value = confirmLocalNumber,
                        onValueChange = {
                            confirmLocalNumber = it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '+' }.take(18)
                            validationError = null
                            confirmFieldError = false
                        },
                        label = { Text(strings.phoneConfirmLabel) },
                        placeholder = {
                            Text(
                                if (normalizedPreview.isNotBlank()) normalizedPreview
                                else strings.phoneOnboardingPlaceholder
                            )
                        },
                        isError = confirmFieldError,
                        singleLine = true,
                        colors = phoneFieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_onboarding_confirm_input")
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
                    val first = PhoneDirectoryPreferences.combineWithCountryCode(
                        localNumber,
                        selectedCountry.dialCode
                    )
                    if (first.isBlank()) {
                        firstFieldError = true
                        confirmFieldError = false
                        validationError = strings.phoneOnboardingInvalid
                        return@Button
                    }
                    if (confirmLocalNumber.isBlank()) {
                        firstFieldError = false
                        confirmFieldError = true
                        validationError = strings.phoneConfirmLabel
                        return@Button
                    }
                    val second = PhoneDirectoryPreferences.combineWithCountryCode(
                        confirmLocalNumber,
                        selectedCountry.dialCode
                    )
                    if (second != first) {
                        firstFieldError = false
                        confirmFieldError = true
                        validationError = strings.phoneMismatchError
                        return@Button
                    }
                    firstFieldError = false
                    confirmFieldError = false

                    busy = true
                    validationError = null
                    scope.launch {
                        try {
                            onSavePhone(first).onFailure { err ->
                                val rawMsg = err.message.orEmpty()
                                val isConflict = (err is com.walid.chat.data.repository.ImiApiException && err.statusCode == 409) ||
                                    rawMsg.contains("حساب آخر")
                                validationError = when {
                                    isConflict -> strings.phoneAlreadyInUseError
                                    else -> com.walid.chat.core.ServerErrorMapper.toLocalizedMessage(
                                        error = err,
                                        language = appLanguage,
                                        fallback = strings.phoneAvailabilityCheckError
                                    )
                                }
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Blue),
                modifier = Modifier.testTag("phone_onboarding_save_button")
            ) {
                Text(
                    text = strings.phoneOnboardingSaveBtn,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            if (isFirstTimePrompt && onSignOut != null) {
                TextButton(
                    enabled = !busy,
                    onClick = onSignOut,
                    modifier = Modifier.testTag("phone_onboarding_signout_button")
                ) {
                    Text(strings.signOutBtn, color = ErrorColor)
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
