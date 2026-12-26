package com.walid.chat.data.repository

import com.walid.chat.data.model.PublicProfile
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

class PublicProfileCache(
    private val positiveTtlMs: Long = 5L * 60L * 1000L,
    private val negativeTtlMs: Long = 45_000L,
    private val directoryTtlMs: Long = 60_000L,
    private val timeProvider: () -> Long = { System.currentTimeMillis() }
) {
    private data class CacheEntry(
        val profile: PublicProfile?,
        val cachedAtMs: Long
    )

    private data class DirectoryEntry(
        val profiles: List<PublicProfile>,
        val cachedAtMs: Long
    )

    sealed interface LookupResult {
        data class Hit(val profile: PublicProfile?) : LookupResult
        data object Miss : LookupResult
    }

    private val entries = ConcurrentHashMap<String, CacheEntry>()
    @Volatile
    private var directoryCache: DirectoryEntry? = null

    fun getIfFresh(uid: String): LookupResult {
        if (uid.isBlank()) return LookupResult.Hit(null)
        val entry = entries[uid] ?: return LookupResult.Miss
        val ttl = if (entry.profile != null) positiveTtlMs else negativeTtlMs
        return if ((timeProvider() - entry.cachedAtMs) <= ttl) {
            LookupResult.Hit(entry.profile)
        } else {
            LookupResult.Miss
        }
    }

    fun put(uid: String, profile: PublicProfile?) {
        if (uid.isBlank()) return
        entries[uid] = CacheEntry(profile = profile, cachedAtMs = timeProvider())
    }

    fun putAll(profiles: Iterable<PublicProfile>) {
        val now = timeProvider()
        for (profile in profiles) {
            if (profile.uid.isNotBlank()) {
                entries[profile.uid] = CacheEntry(profile = profile, cachedAtMs = now)
            }
        }
    }

    fun invalidate(uid: String) {
        if (uid.isBlank()) return
        entries.remove(uid)
        directoryCache = null
    }

    fun getDirectoryIfFresh(): List<PublicProfile>? {
        val snapshot = directoryCache ?: return null
        return if ((timeProvider() - snapshot.cachedAtMs) <= directoryTtlMs) {
            snapshot.profiles
        } else {
            null
        }
    }

    fun putDirectory(profiles: List<PublicProfile>) {
        val clean = profiles.filter { it.uid.isNotBlank() && it.displayName.isNotBlank() }.distinctBy { it.uid }
        putAll(clean)
        directoryCache = DirectoryEntry(profiles = clean, cachedAtMs = timeProvider())
    }

    fun clear() {
        entries.clear()
        directoryCache = null
    }

    suspend fun getMany(
        uids: Iterable<String>,
        fetcher: suspend (String) -> PublicProfile?
    ): Map<String, PublicProfile> {
        val distinctUids = uids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (distinctUids.isEmpty()) return emptyMap()

        val result = LinkedHashMap<String, PublicProfile>(distinctUids.size)
        val missing = mutableListOf<String>()
        for (uid in distinctUids) {
            when (val cached = getIfFresh(uid)) {
                is LookupResult.Hit -> cached.profile?.let { result[uid] = it }
                LookupResult.Miss -> missing += uid
            }
        }

        if (missing.isNotEmpty()) {
            val fetched = coroutineScope {
                missing.map { uid ->
                    async {
                        val profile = runCatching { fetcher(uid) }.getOrNull()
                        uid to profile
                    }
                }.awaitAll()
            }
            for ((uid, profile) in fetched) {
                put(uid, profile)
                if (profile != null) {
                    result[uid] = profile
                }
            }
        }
        return result
    }
}

internal object SharedPublicProfileCache {
    val instance = PublicProfileCache()
}
