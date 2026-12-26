package com.walid.chat.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

data class DeviceContact(
    val id: String,
    val name: String,
    val rawPhone: String,
    val normalizedPhone: String,
    val phoneHash: String = PhoneDirectoryPreferences.sha256Hex(normalizedPhone)
)

data class RegisteredImiAccount(
    val uid: String,
    val displayName: String,
    val photoPath: String? = null,
    val normalizedPhone: String = "",
    val phoneHash: String = PhoneDirectoryPreferences.sha256Hex(normalizedPhone),
    val username: String = ""
)

data class MatchedImiContact(
    val uid: String,
    val displayName: String,
    val localContactName: String,
    val photoPath: String?,
    val phoneHash: String,
    val username: String = ""
)

sealed interface ContactsMatchState {
    data object PermissionRequired : ContactsMatchState
    data object PermissionDenied : ContactsMatchState
    data class ConsentRequired(val contactsCount: Int = 0) : ContactsMatchState
    data object Loading : ContactsMatchState
    data class Matched(val contacts: List<MatchedImiContact>) : ContactsMatchState
    data class EmptyNoMatches(
        val scannedContactsCount: Int,
        val backendMatchSupported: Boolean = RegisteredContactsMatcher.CONTACTS_MATCH_BACKEND_SUPPORTED
    ) : ContactsMatchState
}

data class SharedLocationPayload(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val mapsUrl: String
)

object PhoneDirectoryPreferences {
    private const val PREFS_NAME = "imi_phone_directory"

    private fun phoneKey(uid: String) = "phone_$uid"
    private fun boundEmailKey(uid: String) = "phone_bound_email_$uid"
    private fun promptDoneKey(uid: String) = "phone_prompt_done_$uid"
    private fun cloudSyncedKey(uid: String) = "phone_cloud_synced_$uid"
    private fun contactsConsentKey(uid: String) = "contacts_upload_consent_$uid"

    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun normalizeToE164(raw: String, defaultCountryCode: String = "+212"): String {
        val cleanDefaultDigits = toAsciiDigits(defaultCountryCode).toIntOrNull() ?: 212
        val defaultRegion = phoneUtil.getRegionCodeForCountryCode(cleanDefaultDigits)
            .takeIf { !it.isNullOrBlank() && it != "ZZ" }
            ?: "MA"
        val ascii = normalizeDigitsOnlyPreservingPlus(raw)
        if (ascii.isBlank()) return ""

        val parseCandidate = if (ascii.startsWith("00")) "+${ascii.drop(2)}" else ascii
        try {
            val parsed = phoneUtil.parse(parseCandidate, defaultRegion)
            val nationalDigits = parsed.nationalNumber.toString().length
            val valid = phoneUtil.isValidNumber(parsed) ||
                (phoneUtil.isPossibleNumber(parsed) && nationalDigits >= 7)
            if (valid) {
                return phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            }
        } catch (_: NumberParseException) {
            // Fall through and return empty string for invalid numbers.
        }
        return ""
    }

    fun normalizePhone(raw: String): String = normalizeToE164(raw)

    fun combineWithCountryCode(rawInput: String, countryCode: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return ""
        val cleanCode = normalizeDigitsOnlyPreservingPlus(countryCode)
        val defaultCode = cleanCode.ifBlank { "+212" }
        if (trimmed.startsWith("+") || trimmed.startsWith("00")) {
            return normalizeToE164(trimmed, defaultCode)
        }
        val rawDigits = toAsciiDigits(trimmed)
        if (rawDigits.isBlank()) return ""
        val codeDigits = defaultCode.removePrefix("+")
        if (codeDigits.isNotBlank() && rawDigits.startsWith(codeDigits) && rawDigits.length > codeDigits.length + 6) {
            val withExistingCode = normalizeToE164("+$rawDigits", defaultCode)
            if (withExistingCode.isNotBlank()) return withExistingCode
        }
        val directLocal = normalizeToE164(rawDigits, defaultCode)
        if (directLocal.isNotBlank()) return directLocal
        val withoutZero = rawDigits.trimStart('0')
        if (withoutZero.isBlank()) return ""
        return normalizeToE164("$defaultCode$withoutZero", defaultCode)
    }

    fun generateE164Candidates(rawInput: String, defaultCountryCode: String = "+212"): List<String> {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return emptyList()
        val ascii = normalizeDigitsOnlyPreservingPlus(trimmed)
        if (ascii.isBlank()) return emptyList()

        val candidates = linkedSetOf<String>()
        val direct = normalizeToE164(ascii, defaultCountryCode)
        if (direct.isNotBlank()) candidates.add(direct)

        val combined = combineWithCountryCode(ascii, defaultCountryCode)
        if (combined.isNotBlank()) candidates.add(combined)

        if (ascii.startsWith("0") && !ascii.startsWith("00")) {
            val withoutZero = ascii.trimStart('0')
            val withCode = normalizeToE164("$defaultCountryCode$withoutZero", defaultCountryCode)
            if (withCode.isNotBlank()) candidates.add(withCode)
        }

        if (ascii.startsWith("00")) {
            val withPlus = "+${ascii.drop(2)}"
            val normalizedPlus = normalizeToE164(withPlus, defaultCountryCode)
            if (normalizedPlus.isNotBlank()) candidates.add(normalizedPlus)
        }

        val cleanCodeDigits = toAsciiDigits(defaultCountryCode).removePrefix("+")
        if (!ascii.startsWith("+") && cleanCodeDigits.isNotBlank() && ascii.startsWith(cleanCodeDigits)) {
            val withPlus = "+$ascii"
            val normalizedWithPlus = normalizeToE164(withPlus, defaultCountryCode)
            if (normalizedWithPlus.isNotBlank()) candidates.add(normalizedWithPlus)
        }

        return candidates.toList()
    }

    fun sha256Hex(normalizedE164: String): String {
        val clean = normalizedE164.trim()
        if (clean.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(clean.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun phonesMatch(first: String, second: String): Boolean {
        val a = normalizeToE164(first)
        val b = normalizeToE164(second)
        if (a.isBlank() || b.isBlank()) return false
        return a == b
    }

    fun getPhone(context: Context, uid: String): String {
        if (uid.isBlank()) return ""
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(phoneKey(uid), "")
            .orEmpty()
    }

    fun getBoundEmail(context: Context, uid: String): String {
        if (uid.isBlank()) return ""
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(boundEmailKey(uid), "")
            .orEmpty()
    }

    fun isPhoneLocked(context: Context, uid: String): Boolean {
        return getPhone(context, uid).isNotBlank()
    }

    fun savePhone(context: Context, uid: String, rawPhone: String) {
        if (uid.isBlank()) return
        val normalized = normalizeToE164(rawPhone)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(phoneKey(uid), normalized)
            .putBoolean(cloudSyncedKey(uid), false)
            .putBoolean(promptDoneKey(uid), true)
            .apply()
    }

    fun savePhoneWithEmail(context: Context, uid: String, email: String, rawPhone: String) {
        if (uid.isBlank()) return
        val normalized = normalizeToE164(rawPhone)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(phoneKey(uid), normalized)
            .putString(boundEmailKey(uid), email.trim().lowercase())
            .putBoolean(cloudSyncedKey(uid), false)
            .putBoolean(promptDoneKey(uid), true)
            .apply()
    }

    fun isPhoneCloudSynced(context: Context, uid: String): Boolean {
        if (uid.isBlank()) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(phoneKey(uid), "").orEmpty().isNotBlank() &&
            prefs.getBoolean(cloudSyncedKey(uid), false)
    }

    fun markPhoneCloudSynced(context: Context, uid: String, synced: Boolean) {
        if (uid.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(cloudSyncedKey(uid), synced)
            .apply()
    }

    fun hasContactsUploadConsent(context: Context, uid: String): Boolean {
        if (uid.isBlank()) return false
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(contactsConsentKey(uid), false)
    }

    fun setContactsUploadConsent(context: Context, uid: String, consented: Boolean) {
        if (uid.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(contactsConsentKey(uid), consented)
            .apply()
    }

    fun hasCompletedPhonePrompt(context: Context, uid: String): Boolean {
        if (uid.isBlank()) return true
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(promptDoneKey(uid), false)
    }

    fun markPhonePromptCompleted(context: Context, uid: String) {
        if (uid.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(promptDoneKey(uid), true)
            .apply()
    }

    fun shouldShowOnboardingPrompt(
        hasLocalPromptCompleted: Boolean,
        localPhone: String,
        firebaseAuthPhone: String?,
        remotePhonePromptCompleted: Boolean,
        remotePhoneHash: String?
    ): Boolean {
        if (localPhone.isNotBlank()) return false
        if (normalizeToE164(firebaseAuthPhone.orEmpty()).isNotBlank()) return false
        if (!remotePhoneHash.isNullOrBlank()) return false
        if (hasLocalPromptCompleted || remotePhonePromptCompleted) return false
        return true
    }

    private fun toAsciiDigits(text: String): String = buildString {
        for (ch in text) {
            when (ch) {
                in '0'..'9' -> append(ch)
                in '\u0660'..'\u0669' -> append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                in '\u06F0'..'\u06F9' -> append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
            }
        }
    }

    private fun normalizeDigitsOnlyPreservingPlus(raw: String): String = buildString {
        var sawDigit = false
        for (ch in raw.trim()) {
            when {
                ch == '+' && !sawDigit && isEmpty() -> append('+')
                ch in '0'..'9' -> {
                    sawDigit = true
                    append(ch)
                }
                ch in '\u0660'..'\u0669' -> {
                    sawDigit = true
                    append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                }
                ch in '\u06F0'..'\u06F9' -> {
                    sawDigit = true
                    append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                }
            }
        }
    }
}

object RegisteredContactsMatcher {
    /**
     * Server-side HMAC contact matching via `/api/v1/contacts/match` (never transmits raw phone numbers).
     */
    const val CONTACTS_MATCH_BACKEND_SUPPORTED = true

    fun matchRegisteredContacts(
        deviceContacts: List<DeviceContact>,
        registeredAccounts: List<RegisteredImiAccount>,
        query: String = ""
    ): List<MatchedImiContact> {
        if (deviceContacts.isEmpty() || registeredAccounts.isEmpty()) return emptyList()

        val accountByHash = mutableMapOf<String, RegisteredImiAccount>()
        for (account in registeredAccounts) {
            if (account.uid.isBlank()) continue
            val hash = account.phoneHash.takeIf { it.isNotBlank() }
                ?: PhoneDirectoryPreferences.normalizeToE164(account.normalizedPhone)
                    .takeIf { it.isNotBlank() }
                    ?.let { PhoneDirectoryPreferences.sha256Hex(it) }
                ?: continue
            accountByHash.putIfAbsent(hash, account)
        }
        if (accountByHash.isEmpty()) return emptyList()

        val seenUids = mutableSetOf<String>()
        val matchedPairs = mutableListOf<Pair<MatchedImiContact, DeviceContact>>()
        for (contact in deviceContacts) {
            val e164 = PhoneDirectoryPreferences.normalizeToE164(
                contact.normalizedPhone.ifBlank { contact.rawPhone }
            )
            if (e164.isBlank()) continue
            val hash = contact.phoneHash.ifBlank { PhoneDirectoryPreferences.sha256Hex(e164) }
            val account = accountByHash[hash] ?: continue
            if (!seenUids.add(account.uid)) continue

            matchedPairs += MatchedImiContact(
                uid = account.uid,
                displayName = account.displayName.ifBlank { contact.name },
                localContactName = contact.name,
                photoPath = account.photoPath,
                phoneHash = hash,
                username = account.username
            ) to contact
        }

        val cleanQuery = query.trim()
        val queryHashes = if (cleanQuery.any { it.isDigit() }) {
            PhoneDirectoryPreferences.generateE164Candidates(cleanQuery)
                .map { PhoneDirectoryPreferences.sha256Hex(it) }
                .toSet()
        } else {
            emptySet()
        }
        val queryDigits = cleanQuery.mapNotNull { ch ->
            when (ch) {
                in '0'..'9' -> ch
                in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
                in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
                else -> null
            }
        }.joinToString("")
        val filtered = if (cleanQuery.isBlank()) {
            matchedPairs.map { it.first }
        } else {
            matchedPairs.filter { (item, contact) ->
                item.displayName.contains(cleanQuery, ignoreCase = true) ||
                    item.localContactName.contains(cleanQuery, ignoreCase = true) ||
                    item.username.contains(cleanQuery.removePrefix("@"), ignoreCase = true) ||
                    (item.phoneHash in queryHashes) ||
                    (queryDigits.length >= 6 && contact.normalizedPhone.filter(Char::isDigit).endsWith(queryDigits.takeLast(9)))
            }.map { it.first }
        }
        return filtered.sortedBy { it.displayName.lowercase(Locale.getDefault()) }
    }
}

object PhoneContactsHelper {
    suspend fun loadDeviceContacts(
        context: Context,
        defaultCountryCode: String = "+212"
    ): List<DeviceContact> = withContext(Dispatchers.IO) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@withContext emptyList()

        val contacts = mutableListOf<DeviceContact>()
        val seenHashes = mutableSetOf<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val rawNumber = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else rawNumber
                    val normalized = PhoneDirectoryPreferences.normalizeToE164(rawNumber, defaultCountryCode)
                    if (normalized.isNotBlank()) {
                        val hash = PhoneDirectoryPreferences.sha256Hex(normalized)
                        if (seenHashes.add(hash)) {
                            contacts += DeviceContact(
                                id = "${contactId}_$hash",
                                name = name.ifBlank { normalized },
                                rawPhone = rawNumber,
                                normalizedPhone = normalized,
                                phoneHash = hash
                            )
                        }
                    }
                }
            }
        }
        contacts
    }
}

object LocationShareHelper {
    private val mapsLinkRegex = Regex("""https://maps\.google\.com/\?q=(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")

    @SuppressLint("MissingPermission")
    suspend fun getCurrentCoarseLocation(context: Context): Location? = withContext(Dispatchers.IO) {
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCoarse) return@withContext null

        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null
        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
            LocationManager.GPS_PROVIDER
        )
        providers
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    fun formatLocationMessage(latitude: Double, longitude: Double, label: String = "Current location"): String {
        val latStr = String.format(Locale.US, "%.5f", latitude)
        val lngStr = String.format(Locale.US, "%.5f", longitude)
        return "📍 $label\nhttps://maps.google.com/?q=$latStr,$lngStr"
    }

    fun parseLocationMessage(text: String): SharedLocationPayload? {
        val match = mapsLinkRegex.find(text) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lng = match.groupValues[2].toDoubleOrNull() ?: return null
        val label = text.substringBefore("https://").replace("📍", "").trim().ifBlank { "Shared location" }
        return SharedLocationPayload(
            latitude = lat,
            longitude = lng,
            label = label,
            mapsUrl = match.value
        )
    }
}
