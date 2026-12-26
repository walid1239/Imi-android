package com.walid.chat.core

import com.walid.chat.data.model.PublicProfile
import java.util.Locale

object ProfileSearchMatcher {
    private val arabicDiacriticsRegex = Regex("[\\u064B-\\u065F\\u0670\\u0640]")
    private val multiSpaceRegex = Regex("\\s+")

    fun normalizeForSearch(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutDiacritics = arabicDiacriticsRegex.replace(raw.trim(), "")
        val normalized = StringBuilder(withoutDiacritics.length)
        for (ch in withoutDiacritics) {
            normalized.append(
                when (ch) {
                    'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                    'ة' -> 'ه'
                    'ى' -> 'ي'
                    'ؤ' -> 'و'
                    'ئ' -> 'ي'
                    in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
                    in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
                    else -> ch.lowercaseChar()
                }
            )
        }
        return multiSpaceRegex.replace(normalized.toString().trim(), " ")
    }

    fun buildSearchTokens(displayName: String, username: String? = null): List<String> {
        val tokens = LinkedHashSet<String>()
        fun addPrefixes(raw: String) {
            val norm = normalizeForSearch(raw)
            if (norm.length < 2) return
            tokens.add(norm)
            val maxLen = minOf(norm.length, 12)
            for (len in 2..maxLen) {
                tokens.add(norm.substring(0, len))
            }
        }
        addPrefixes(displayName)
        normalizeForSearch(displayName).split(' ').forEach { addPrefixes(it) }
        val cleanHandle = username.orEmpty().trim().removePrefix("@").lowercase(Locale.ROOT)
        if (cleanHandle.length >= 2) {
            addPrefixes(cleanHandle)
            addPrefixes("@$cleanHandle")
        }
        return tokens.take(40)
    }

    fun scoreMatch(profile: PublicProfile, rawQuery: String): Int {
        if (profile.displayName.isBlank()) return 0
        val cleanRaw = rawQuery.trim()
        if (cleanRaw.isEmpty()) return 1

        val uidLower = profile.uid.lowercase(Locale.ROOT)
        val rawLower = cleanRaw.lowercase(Locale.ROOT)
        if (uidLower == rawLower) return 1000

        val handleClean = profile.username.orEmpty().trim().removePrefix("@").lowercase(Locale.ROOT)
        val queryHandleClean = rawLower.removePrefix("@")
        if (handleClean.isNotEmpty() && queryHandleClean.isNotEmpty()) {
            if (handleClean == queryHandleClean) return 950
            if (handleClean.startsWith(queryHandleClean)) return 750
        }

        val q = normalizeForSearch(cleanRaw)
        if (q.isEmpty()) return 0

        val nameNorm = normalizeForSearch(profile.displayName)
        val cityNorm = normalizeForSearch(profile.city.orEmpty())

        if (nameNorm == q) return 900
        if (nameNorm.startsWith(q)) return 700

        val nameTokens = nameNorm.split(' ').filter { it.isNotEmpty() }
        if (nameTokens.any { it.startsWith(q) }) return 500
        if (nameNorm.contains(q)) return 350

        val queryTokens = q.split(' ').filter { it.isNotEmpty() }
        if (queryTokens.size > 1) {
            val combined = if (cityNorm.isEmpty()) nameNorm else "$nameNorm $cityNorm"
            if (queryTokens.all { token -> combined.contains(token) }) {
                return 300
            }
        }

        if (cityNorm.startsWith(q)) return 200
        if (cityNorm.contains(q)) return 150
        if (cleanRaw.length >= 4 && uidLower.startsWith(rawLower)) return 100

        return 0
    }

    fun searchAndRank(
        profiles: List<PublicProfile>,
        query: String,
        excludeUid: String = ""
    ): List<PublicProfile> {
        val uniqueValid = profiles
            .asSequence()
            .filter { it.uid.isNotBlank() && it.uid != excludeUid && it.displayName.isNotBlank() }
            .distinctBy { it.uid }
            .toList()

        if (query.isBlank()) {
            return uniqueValid.sortedBy { normalizeForSearch(it.displayName) }
        }

        return uniqueValid
            .mapNotNull { profile ->
                val score = scoreMatch(profile, query)
                if (score > 0) profile to score else null
            }
            .sortedWith(
                compareByDescending<Pair<PublicProfile, Int>> { it.second }
                    .thenBy { normalizeForSearch(it.first.displayName) }
            )
            .map { it.first }
    }
}
