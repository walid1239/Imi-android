package com.walid.chat.core

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class DeviceContact(
    val id: String,
    val name: String,
    val rawPhone: String,
    val normalizedPhone: String
)

data class SharedLocationPayload(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val mapsUrl: String
)

object PhoneDirectoryPreferences {
    private const val PREFS_NAME = "imi_phone_directory"

    private fun phoneKey(uid: String) = "phone_$uid"
    private fun promptDoneKey(uid: String) = "phone_prompt_done_$uid"

    fun normalizePhone(raw: String): String {
        val trimmed = raw.trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return if (hasPlus) "+$digits" else digits
    }

    fun phonesMatch(first: String, second: String): Boolean {
        val a = normalizePhone(first).removePrefix("+")
        val b = normalizePhone(second).removePrefix("+")
        if (a.length < 7 || b.length < 7) return false
        return a == b || a.takeLast(9) == b.takeLast(9)
    }

    fun getPhone(context: Context, uid: String): String {
        if (uid.isBlank()) return ""
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(phoneKey(uid), "")
            .orEmpty()
    }

    fun savePhone(context: Context, uid: String, rawPhone: String) {
        if (uid.isBlank()) return
        val normalized = normalizePhone(rawPhone)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(phoneKey(uid), normalized)
            .putBoolean(promptDoneKey(uid), true)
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
}

object PhoneContactsHelper {
    suspend fun loadDeviceContacts(context: Context): List<DeviceContact> = withContext(Dispatchers.IO) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@withContext emptyList()

        val contacts = mutableListOf<DeviceContact>()
        val seenPhones = mutableSetOf<String>()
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
                    val normalized = PhoneDirectoryPreferences.normalizePhone(rawNumber)
                    if (name.isNotBlank() && normalized.length >= 6 && seenPhones.add(normalized.takeLast(9))) {
                        contacts += DeviceContact(
                            id = "${contactId}_$normalized",
                            name = name,
                            rawPhone = rawNumber,
                            normalizedPhone = normalized
                        )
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

    fun formatLocationMessage(latitude: Double, longitude: Double, label: String = "موقعي الحالي"): String {
        val latStr = String.format(Locale.US, "%.5f", latitude)
        val lngStr = String.format(Locale.US, "%.5f", longitude)
        return "📍 $label\nhttps://maps.google.com/?q=$latStr,$lngStr"
    }

    fun parseLocationMessage(text: String): SharedLocationPayload? {
        val match = mapsLinkRegex.find(text) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lng = match.groupValues[2].toDoubleOrNull() ?: return null
        val label = text.substringBefore("https://").replace("📍", "").trim().ifBlank { "موقع مشترك" }
        return SharedLocationPayload(
            latitude = lat,
            longitude = lng,
            label = label,
            mapsUrl = match.value
        )
    }
}
