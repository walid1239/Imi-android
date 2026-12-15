package com.walid.chat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.crypto.ImiE2eeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Mission2VerificationTest {

    @Test
    fun testE2eePairwiseEncryptionAndDecryption() {
        val alice = ImiE2eeEngine.generateKeyPair()
        val bob = ImiE2eeEngine.generateKeyPair()

        val plain = "مرحباً بك في تشفير IMI الآمن الفوري!"
        val chatId = "conv_alice_bob_123"

        val cipher = ImiE2eeEngine.encryptPairwise(
            myPrivateKey = alice.privateKey,
            peerPubBase64 = ImiE2eeEngine.encodeBase64Url(bob.publicKey),
            plaintext = plain,
            contextId = chatId
        )

        assertTrue(cipher.startsWith(ImiE2eeEngine.MSG_PREFIX_V2))

        val decryptedByBob = ImiE2eeEngine.decryptPairwise(
            myPrivateKey = bob.privateKey,
            peerPubBase64 = ImiE2eeEngine.encodeBase64Url(alice.publicKey),
            payload = cipher,
            contextId = chatId
        )

        assertEquals(plain, decryptedByBob)
    }

    @Test
    fun testKeyAnnouncementAndFingerprint() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val announcement = ImiE2eeEngine.getKeyAnnouncementText(context, "user_alice_999")
        assertTrue(announcement.startsWith(ImiE2eeEngine.KEY_PREFIX))

        val parsedPub = ImiE2eeEngine.parseKeyAnnouncement(announcement)
        assertNotNull(parsedPub)
        assertEquals(32, ImiE2eeEngine.decodeBase64Url(parsedPub!!).size)

        val kp1 = ImiE2eeEngine.generateKeyPair()
        val kp2 = ImiE2eeEngine.generateKeyPair()
        val safetyNumber = ImiE2eeEngine.computeSafetyNumber(kp1.publicKey, kp2.publicKey)
        assertTrue(safetyNumber.isNotBlank())
        assertTrue(safetyNumber.contains(" "))
    }

    @Test
    fun testPhoneNormalizationMoroccoAndInternational() {
        val n1 = PhoneDirectoryPreferences.normalizeToE164("06 12 34 56 78", "+212")
        assertEquals("+212612345678", n1)

        val n2 = PhoneDirectoryPreferences.normalizeToE164("+1 (555) 019-2834", "+212")
        assertEquals("+15550192834", n2)

        val hash = PhoneDirectoryPreferences.sha256Hex("+212612345678")
        assertEquals(64, hash.length)
    }

    @Test
    fun testAllLanguagesHaveZeroForbiddenJargon() {
        val forbidden = listOf("Firebase", "Spark", "WebRTC", "Signal Protocol", "WhatsApp", "Telegram", "Vercel")
        for (lang in AppLanguage.entries) {
            val bundle = ImiTranslations.get(lang)
            val title = bundle.appName
            assertTrue(title.isNotBlank())
            for (word in forbidden) {
                assertFalse(bundle.core.appName.contains(word, ignoreCase = true))
            }
        }
    }

    @Test
    fun testE2eeChunkingHandlesLongArabicAndMultiByteUtf8Losslessly() {
        val alice = ImiE2eeEngine.generateKeyPair()
        val bob = ImiE2eeEngine.generateKeyPair()
        val bobPub = ImiE2eeEngine.encodeBase64Url(bob.publicKey)
        val alicePub = ImiE2eeEngine.encodeBase64Url(alice.publicKey)
        val chatId = "conv_long_chunk_test"

        val longArabic = buildString {
            repeat(120) { idx ->
                append("رسالة عربية آمنة رقم $idx مع رمز تعبيري 🔐✨ ")
            }
        }
        val chunks = ImiE2eeEngine.splitPlaintextForE2ee(longArabic, maxChunkUtf8Bytes = 640)
        assertTrue("Expected multiple E2EE chunks for long multi-byte text", chunks.size >= 4)

        val decodedJoined = chunks.joinToString(separator = "") { chunk ->
            assertTrue(chunk.toByteArray(Charsets.UTF_8).size <= 640)
            val cipher = ImiE2eeEngine.encryptPairwise(alice.privateKey, bobPub, chunk, chatId)
            assertTrue(cipher.startsWith(ImiE2eeEngine.MSG_PREFIX_V2))
            assertTrue("Wire cipher must remain below Firestore 1000-char limit: ${cipher.length}", cipher.length <= 980)
            ImiE2eeEngine.decryptPairwise(bob.privateKey, alicePub, cipher, chatId)!!
        }
        assertEquals(longArabic, decodedJoined)
    }

    @Test
    fun testPeerKeyHistoryRingDecryptsAcrossEightKeyRotationsAndDetectsReplay() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val myUid = "uid_e2ee_hist_test"
        val chatId = "chat_hist_test"

        val peerKeys = List(8) { ImiE2eeEngine.generateKeyPair() }
        val peerPubs = peerKeys.map { ImiE2eeEngine.encodeBase64Url(it.publicKey) }
        peerPubs.forEach { pub ->
            ImiE2eeEngine.savePeerPublicKey(context, myUid, chatId, pub)
        }

        val history = ImiE2eeEngine.getPeerPublicKeyHistory(context, myUid, chatId)
        assertEquals(8, history.size)

        val myPair = ImiE2eeEngine.getOrCreateIdentityKeyPair(context, myUid)
        val myPub = ImiE2eeEngine.encodeBase64Url(myPair.publicKey)
        val encryptedWithOldest = ImiE2eeEngine.encryptPairwise(
            myPrivateKey = peerKeys.first().privateKey,
            peerPubBase64 = myPub,
            plaintext = "رسالة قبل 8 تدوير مفاتيح",
            contextId = chatId
        )
        val decrypted = ImiE2eeEngine.decryptMessage(
            myPrivateKey = myPair.privateKey,
            payload = encryptedWithOldest,
            peerPubBase64 = peerPubs.last(),
            contextId = chatId,
            historicalPeerPubsBase64 = history
        )
        assertEquals("رسالة قبل 8 تدوير مفاتيح", decrypted)

        // Same canonical ID is allowed (idempotent listener refresh)
        assertFalse(ImiE2eeEngine.recordAndDetectCipherReplay(context, myUid, chatId, encryptedWithOldest, "msg_1"))
        assertFalse(ImiE2eeEngine.recordAndDetectCipherReplay(context, myUid, chatId, encryptedWithOldest, "msg_1"))
        // Different canonical ID with identical ciphertext flags replay
        assertTrue(ImiE2eeEngine.recordAndDetectCipherReplay(context, myUid, chatId, encryptedWithOldest, "msg_2"))
    }
}
