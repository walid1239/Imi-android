package com.walid.chat

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.AudioRoutePreference
import com.walid.chat.core.CallPreferences
import com.walid.chat.core.CallSettings
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.core.VideoPreferences
import com.walid.chat.core.VideoQualityPreset
import com.walid.chat.core.VideoSettings
import com.walid.chat.core.crypto.ImiE2eeEngine
import com.walid.chat.core.media.ReelsVideoProcessor
import com.walid.chat.core.recommendations.ReelsBehavioralEngine
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.local.ReelBehaviorEntity
import com.walid.chat.data.local.ReelBookmarkEntity
import com.walid.chat.data.model.ReelItem
import com.walid.chat.data.repository.AcademyMathCatalog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImiMasterSpecTest {

    private lateinit var context: Context
    private lateinit var db: ImiChatDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ImiChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun x25519MatchesRfc7748TestVector() {
        val alicePriv = hexToBytes("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val alicePub = ImiE2eeEngine.publicFromPrivate(alicePriv)
        assertArrayEquals(
            hexToBytes("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"),
            alicePub
        )

        val bobPriv = hexToBytes("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val bobPub = ImiE2eeEngine.publicFromPrivate(bobPriv)
        assertArrayEquals(
            hexToBytes("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f"),
            bobPub
        )

        val sharedAlice = ImiE2eeEngine.x25519(alicePriv, bobPub)
        val sharedBob = ImiE2eeEngine.x25519(bobPriv, alicePub)
        assertArrayEquals(
            hexToBytes("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"),
            sharedAlice
        )
        assertArrayEquals(sharedAlice, sharedBob)
    }

    @Test
    fun e2eeSessionRoundtripSafetyNumberSymmetryAndTamperRejection() {
        val alice = ImiE2eeEngine.generateKeyPair()
        val bob = ImiE2eeEngine.generateKeyPair()

        val alicePubB64 = ImiE2eeEngine.encodeBase64Url(alice.publicKey)
        val bobPubB64 = ImiE2eeEngine.encodeBase64Url(bob.publicKey)

        val aliceAnnouncement = ImiE2eeEngine.KEY_PREFIX + alicePubB64
        val parsedAlice = ImiE2eeEngine.parseKeyAnnouncement(aliceAnnouncement)
        assertEquals(alicePubB64, parsedAlice)

        val bobAnnouncement = ImiE2eeEngine.KEY_PREFIX + bobPubB64
        val parsedBob = ImiE2eeEngine.parseKeyAnnouncement(bobAnnouncement)
        assertEquals(bobPubB64, parsedBob)

        val aliceSafety = ImiE2eeEngine.computeSafetyNumber(alice.publicKey, bob.publicKey)
        val bobSafety = ImiE2eeEngine.computeSafetyNumber(bob.publicKey, alice.publicKey)
        assertEquals(aliceSafety, bobSafety)
        assertEquals(60, aliceSafety.count { it.isDigit() })

        val plaintext = "مرحباً هذه رسالة مشفرة طرفاً لطرف! 🔒"
        val cipherPayload = ImiE2eeEngine.encryptWithPeerPublicKey(bobPubB64, plaintext)
        assertTrue(ImiE2eeEngine.isEncryptedMessage(cipherPayload))

        val decryptedByBob = ImiE2eeEngine.decryptWithPrivateKey(bob.privateKey, cipherPayload)
        assertEquals(plaintext, decryptedByBob)

        // Wrong recipient key (AAD / ECDH mismatch) must fail cleanly
        assertNull(ImiE2eeEngine.decryptWithPrivateKey(alice.privateKey, cipherPayload))

        // Tampered ciphertext must fail cleanly
        val tampered = cipherPayload.dropLast(4) + "AAAA"
        assertNull(ImiE2eeEngine.decryptWithPrivateKey(bob.privateKey, tampered))
    }

    @Test
    fun roomV2PagingAndBookmarksAndBehaviorDaoWorkCleanly() = runBlocking {
        val dao = db.chatDao()
        val messages = (1..45).map { idx ->
            CachedMessageEntity(
                id = "m_%03d".format(idx),
                chatId = "chat_paging",
                senderUid = "u1",
                type = "text",
                text = "Message $idx",
                timestamp = "12:00",
                mediaPath = null,
                contentType = null,
                fileName = null,
                createdAtMillis = 1_700_000_000_000L + idx * 1_000L,
                statusName = "SENT",
                clientMessageId = null,
                replyToId = null,
                replyToText = null,
                replyToSender = null
            )
        }
        dao.upsertMessages(messages)

        val pagingSource = dao.pagingMessages("chat_paging")
        val page1 = pagingSource.load(
            PagingSource.LoadParams.Refresh(
                key = null,
                loadSize = 30,
                placeholdersEnabled = false
            )
        ) as PagingSource.LoadResult.Page
        assertEquals(30, page1.data.size)
        assertEquals("m_001", page1.data.first().id)

        val bookmark = ReelBookmarkEntity(
            reelId = "reel_1",
            authorUid = "creator_a",
            authorHandle = "@math_teacher",
            caption = "شرح #رياضيات ممتاز",
            videoUrl = "https://cdn.example/reel_1.mp4",
            thumbnailUrl = null,
            likesCount = 24,
            viewsCount = 300,
            savedAtMillis = System.currentTimeMillis()
        )
        dao.upsertBookmark(bookmark)
        val saved = dao.observeBookmarks().first()
        assertEquals(1, saved.size)
        assertEquals("reel_1", saved.single().reelId)
        assertEquals(listOf("reel_1"), dao.getBookmarkedIds())

        dao.deleteBookmark("reel_1")
        assertTrue(dao.getBookmarkedIds().isEmpty())
    }

    @Test
    fun behavioralEngineRanksPersonalizedReelsHighestAndDemotesEarlySkips() {
        val skippedReel = ReelItem(
            id = "r_skip",
            ownerUid = "creator_skip",
            caption = "Intro clip #general",
            mediaPath = "https://cdn.example/1.mp4",
            likesCount = 10,
            viewsCount = 100
        )
        val favoriteTopicReel = ReelItem(
            id = "r_math",
            ownerUid = "creator_math",
            caption = "New lesson #math #algebra",
            mediaPath = "https://cdn.example/2.mp4",
            likesCount = 12,
            viewsCount = 120
        )

        val behaviors = listOf(
            ReelBehaviorEntity(
                reelId = "past_math",
                authorUid = "creator_math",
                tagsCsv = "math,algebra",
                totalWatchMs = 20_000L,
                maxCompletionRatio = 1.0f,
                skipCount = 0,
                liked = true,
                commented = true,
                shared = true,
                bookmarked = true,
                lastInteractedAtMillis = 1_000L
            ),
            ReelBehaviorEntity(
                reelId = "r_skip",
                authorUid = "creator_skip",
                tagsCsv = "general",
                totalWatchMs = 800L,
                maxCompletionRatio = 0.08f,
                skipCount = 2,
                liked = false,
                commented = false,
                shared = false,
                bookmarked = false,
                lastInteractedAtMillis = 900L
            )
        )

        val ranked = ReelsBehavioralEngine.rankForYouReels(
            reels = listOf(skippedReel, favoriteTopicReel),
            behaviors = behaviors,
            followedCreatorUids = setOf("creator_math")
        )

        assertEquals(2, ranked.size)
        assertEquals("r_math", ranked.first().id)
        assertEquals("r_skip", ranked.last().id)
        assertEquals(listOf("math", "algebra"), ReelsBehavioralEngine.extractHashtags("شرح #Math و #algebra"))
    }

    @Test
    fun videoTrimValidationAndCallVideoPreferencesPersistCorrectly() {
        val clamped = ReelsVideoProcessor.validateTrimRange(
            startMs = -500L,
            endMs = 200L,
            totalDurationMs = 15_000L
        )
        assertEquals(0L, clamped.startMs)
        assertEquals(1_000L, clamped.endMs)

        val inverted = ReelsVideoProcessor.validateTrimRange(
            startMs = 14_500L,
            endMs = 12_000L,
            totalDurationMs = 15_000L
        )
        assertTrue(inverted.endMs - inverted.startMs >= 1_000L)
        assertTrue(inverted.endMs <= 15_000L)

        val nextCall = CallSettings(
            defaultRoute = AudioRoutePreference.BLUETOOTH,
            vibrateOnIncoming = false,
            lowDataMode = true
        )
        CallPreferences.save(context, nextCall)
        assertEquals(nextCall, CallPreferences.read(context))

        val nextVideo = VideoSettings(
            qualityPreset = VideoQualityPreset.P480,
            autoplayMute = false,
            wifiOnlyPreload = true
        )
        VideoPreferences.save(context, nextVideo)
        assertEquals(nextVideo, VideoPreferences.read(context))
    }

    @Test
    fun all247AcademyLessonsAreStillLoadedAfterMasterUpgrade() = runBlocking {
        val catalog = AcademyMathCatalog.loadCatalog(context)
        assertEquals(247, catalog.sumOf { it.totalLessons })
        assertFalse(catalog.isEmpty())
    }

    @Test
    fun pairwiseE2eeV2AllowsBothSenderAndRecipientToDecryptHistoryAndRejectsEavesdropper() {
        val alice = ImiE2eeEngine.generateKeyPair()
        val bob = ImiE2eeEngine.generateKeyPair()
        val eve = ImiE2eeEngine.generateKeyPair()

        val alicePubB64 = ImiE2eeEngine.encodeBase64Url(alice.publicKey)
        val bobPubB64 = ImiE2eeEngine.encodeBase64Url(bob.publicKey)
        val evePubB64 = ImiE2eeEngine.encodeBase64Url(eve.publicKey)

        val message = "رسالة محمية يقرأها المرسل والمستقبل فقط بعد إعادة فتح التطبيق"
        val cipher = ImiE2eeEngine.encryptPairwise(alice.privateKey, bobPubB64, message)
        assertTrue(cipher.startsWith(ImiE2eeEngine.MSG_PREFIX_V2))
        assertTrue(ImiE2eeEngine.isEncryptedMessage(cipher))

        // Sender (Alice) decrypts her own sent message using Bob's public key
        assertEquals(message, ImiE2eeEngine.decryptMessage(alice.privateKey, cipher, peerPubBase64 = bobPubB64))
        // Recipient (Bob) decrypts using Alice's public key
        assertEquals(message, ImiE2eeEngine.decryptMessage(bob.privateKey, cipher, peerPubBase64 = alicePubB64))
        // Eavesdropper cannot decrypt even knowing either public key
        assertNull(ImiE2eeEngine.decryptMessage(eve.privateKey, cipher, peerPubBase64 = bobPubB64))
        assertNull(ImiE2eeEngine.decryptMessage(bob.privateKey, cipher, peerPubBase64 = evePubB64))
    }

    @Test
    fun crossUserEngagementAndCreatorAuthorityBoostsQualityReels() {
        val now = 1_750_000_000_000L
        val lowEngagementReel = ReelItem(
            id = "r_low",
            ownerUid = "c_low",
            caption = "clip",
            mediaPath = "https://cdn.example/low.mp4",
            likesCount = 1,
            commentsCount = 0,
            viewsCount = 200,
            creatorFollowersCount = 2,
            createdAtMillis = now - 5 * 24 * 3_600_000L
        )
        val highEngagementReel = ReelItem(
            id = "r_high",
            ownerUid = "c_high",
            caption = "clip",
            mediaPath = "https://cdn.example/high.mp4",
            likesCount = 120,
            commentsCount = 35,
            viewsCount = 300,
            creatorFollowersCount = 5_000,
            createdAtMillis = now - 2 * 3_600_000L
        )

        val ranked = ReelsBehavioralEngine.rankForYouReels(
            reels = listOf(lowEngagementReel, highEngagementReel),
            behaviors = emptyList(),
            followedCreatorUids = emptySet(),
            nowMillis = now
        )
        assertEquals("r_high", ranked.first().id)
    }

    @Test
    fun crossChatReplayIsRejectedByE2eeContextBinding() {
        val alice = ImiE2eeEngine.generateKeyPair()
        val bob = ImiE2eeEngine.generateKeyPair()
        val alicePubB64 = ImiE2eeEngine.encodeBase64Url(alice.publicKey)
        val bobPubB64 = ImiE2eeEngine.encodeBase64Url(bob.publicKey)

        val payloadForChatA = ImiE2eeEngine.encryptPairwise(
            myPrivateKey = alice.privateKey,
            peerPubBase64 = bobPubB64,
            plaintext = "secret message in chat A",
            contextId = "chat_a"
        )
        assertEquals(
            "secret message in chat A",
            ImiE2eeEngine.decryptMessage(
                myPrivateKey = bob.privateKey,
                payload = payloadForChatA,
                peerPubBase64 = alicePubB64,
                contextId = "chat_a"
            )
        )
        // Replaying the exact same ciphertext into chat_b must fail authentication
        assertNull(
            ImiE2eeEngine.decryptMessage(
                myPrivateKey = bob.privateKey,
                payload = payloadForChatA,
                peerPubBase64 = alicePubB64,
                contextId = "chat_b"
            )
        )
    }

    @Test
    fun notificationTextResolverMasksCiphertextAndDropsKeyAnnouncements() {
        val bob = ImiE2eeEngine.generateKeyPair()
        val bobPubB64 = ImiE2eeEngine.encodeBase64Url(bob.publicKey)
        val announcement = ImiE2eeEngine.KEY_PREFIX + bobPubB64
        assertNull(
            ImiE2eeEngine.resolveNotificationText(
                context = context,
                uid = "u_alice",
                chatId = "chat_alice_bob",
                rawText = announcement,
                encryptedPlaceholder = "🔒 رسالة مشفرة"
            )
        )

        val lockedPayload = ImiE2eeEngine.encryptPairwise(
            myPrivateKey = bob.privateKey,
            peerPubBase64 = bobPubB64,
            plaintext = "private text",
            contextId = "chat_alice_bob"
        )
        val resolved = ImiE2eeEngine.resolveNotificationText(
            context = context,
            uid = null,
            chatId = "chat_alice_bob",
            rawText = lockedPayload,
            encryptedPlaceholder = "🔒 رسالة مشفرة"
        )
        assertEquals("🔒 رسالة مشفرة", resolved)
        assertFalse(resolved.orEmpty().contains("imi:e2ee:"))
    }

    @Test
    fun multiStageReelsEngineFiltersBlockedDismissedAndDiversifiesCreators() {
        val now = 1_750_000_000_000L
        val blockedReel = ReelItem(
            id = "r_blocked",
            ownerUid = "creator_blocked",
            caption = "blocked #trending",
            mediaPath = "https://cdn.example/blocked.mp4",
            likesCount = 999,
            viewsCount = 1000,
            createdAtMillis = now - 60_000L
        )
        val dismissedReel = ReelItem(
            id = "r_dismissed",
            ownerUid = "creator_a",
            caption = "dismissed",
            mediaPath = "https://cdn.example/dismissed.mp4",
            likesCount = 500,
            viewsCount = 600,
            createdAtMillis = now - 60_000L
        )
        val creatorAReel1 = ReelItem(
            id = "r_a1",
            ownerUid = "creator_a",
            caption = "first from A",
            mediaPath = "https://cdn.example/a1.mp4",
            likesCount = 200,
            viewsCount = 250,
            createdAtMillis = now - 120_000L
        )
        val creatorAReel2 = ReelItem(
            id = "r_a2",
            ownerUid = "creator_a",
            caption = "second from A",
            mediaPath = "https://cdn.example/a2.mp4",
            likesCount = 190,
            viewsCount = 240,
            createdAtMillis = now - 120_000L
        )
        val creatorBReel = ReelItem(
            id = "r_b1",
            ownerUid = "creator_b",
            caption = "from B",
            mediaPath = "https://cdn.example/b1.mp4",
            likesCount = 80,
            viewsCount = 150,
            createdAtMillis = now - 180_000L
        )

        val dismissedSet = ReelsEngagementPreferences.markNotInterested(context, "uid_test", "r_dismissed")
        assertTrue("r_dismissed" in dismissedSet)

        val ranked = ReelsBehavioralEngine.rankForYouReels(
            reels = listOf(blockedReel, dismissedReel, creatorAReel1, creatorAReel2, creatorBReel),
            behaviors = emptyList(),
            followedCreatorUids = emptySet(),
            nowMillis = now,
            blockedCreatorUids = setOf("creator_blocked"),
            notInterestedReelIds = dismissedSet
        )

        assertEquals(listOf("r_a1", "r_b1", "r_a2"), ranked.map { it.id })
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
}
