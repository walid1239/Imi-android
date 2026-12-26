package com.walid.chat.core

import com.walid.chat.data.model.PublicProfile
import com.walid.chat.data.repository.PublicProfileCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ProfileSearchMatcherAndCacheTest {

    private val profiles = listOf(
        PublicProfile(uid = "uid_ahmed_01", displayName = "أحمد العلمي", city = "الدار البيضاء"),
        PublicProfile(uid = "uid_sara_02", displayName = "سارة الإدريسي", city = "الرباط"),
        PublicProfile(uid = "uid_youssef_03", displayName = "Youssef Benali", city = "Marrakech"),
        PublicProfile(uid = "uid_amina_04", displayName = "أمينة فاسي", city = "فاس")
    )

    @Test
    fun normalizeForSearchRemovesDiacriticsUnifiesArabicAndConvertsDigits() {
        assertEquals("احمد", ProfileSearchMatcher.normalizeForSearch("  أَحْمَدُ  "))
        assertEquals("امينه", ProfileSearchMatcher.normalizeForSearch("أمينة"))
        assertEquals("1234", ProfileSearchMatcher.normalizeForSearch("١٢٣٤"))
        assertEquals("youssef benali", ProfileSearchMatcher.normalizeForSearch("YOUSSEF   Benali"))
    }

    @Test
    fun searchAndRankSupportsArabicNormalizationPartialTokensCityAndUid() {
        // Arabic without hamza or diacritics matches exact/prefix name
        val hamzaMatch = ProfileSearchMatcher.searchAndRank(profiles, "احمد", excludeUid = "other")
        assertEquals("uid_ahmed_01", hamzaMatch.first().uid)

        // Taa marbuta normalization (امينة == امينه)
        val taaMatch = ProfileSearchMatcher.searchAndRank(profiles, "امينه", excludeUid = "other")
        assertEquals("uid_amina_04", taaMatch.first().uid)

        // Surname token prefix
        val surnameMatch = ProfileSearchMatcher.searchAndRank(profiles, "Benali", excludeUid = "other")
        assertEquals("uid_youssef_03", surnameMatch.first().uid)

        // City match
        val cityMatch = ProfileSearchMatcher.searchAndRank(profiles, "الرباط", excludeUid = "other")
        assertEquals("uid_sara_02", cityMatch.first().uid)

        // Prefix UID match (>= 4 chars) and exact UID match
        val uidMatch = ProfileSearchMatcher.searchAndRank(profiles, "uid_yous", excludeUid = "other")
        assertEquals("uid_youssef_03", uidMatch.first().uid)

        // Exclude self
        val selfExcluded = ProfileSearchMatcher.searchAndRank(profiles, "احمد", excludeUid = "uid_ahmed_01")
        assertTrue(selfExcluded.none { it.uid == "uid_ahmed_01" })

        // Blank query returns sorted directory
        val directory = ProfileSearchMatcher.searchAndRank(profiles, "", excludeUid = "uid_amina_04")
        assertEquals(3, directory.size)
        assertTrue(directory.none { it.uid == "uid_amina_04" })
    }

    @Test
    fun publicProfileCacheDeduplicatesConcurrentFetchesAndRespectsTtl() = runBlocking {
        var now = 1_000L
        val cache = PublicProfileCache(
            positiveTtlMs = 10_000L,
            negativeTtlMs = 2_000L,
            directoryTtlMs = 5_000L,
            timeProvider = { now }
        )
        val fetchCount = AtomicInteger(0)

        val firstBatch = cache.getMany(listOf("u1", "u1", "u2", "  ")) { uid ->
            fetchCount.incrementAndGet()
            if (uid == "u1") PublicProfile(uid = "u1", displayName = "User One") else null
        }
        assertEquals(2, fetchCount.get())
        assertEquals("User One", firstBatch["u1"]?.displayName)
        assertNull(firstBatch["u2"])

        // Immediate second read hits cache (including negative cache for u2)
        val cachedBatch = cache.getMany(listOf("u1", "u2")) {
            fetchCount.incrementAndGet()
            PublicProfile(uid = it, displayName = "Refetched")
        }
        assertEquals(2, fetchCount.get())
        assertEquals("User One", cachedBatch["u1"]?.displayName)
        assertNull(cachedBatch["u2"])

        // Advance past negative TTL only: u2 refetches, u1 stays cached
        now += 3_000L
        val afterNegativeExpiry = cache.getMany(listOf("u1", "u2")) { uid ->
            fetchCount.incrementAndGet()
            PublicProfile(uid = uid, displayName = "Created $uid")
        }
        assertEquals(3, fetchCount.get())
        assertEquals("User One", afterNegativeExpiry["u1"]?.displayName)
        assertEquals("Created u2", afterNegativeExpiry["u2"]?.displayName)

        // Directory cache
        cache.putDirectory(profiles)
        assertEquals(4, cache.getDirectoryIfFresh()?.size)
        now += 6_000L
        assertNull(cache.getDirectoryIfFresh())
    }
}
