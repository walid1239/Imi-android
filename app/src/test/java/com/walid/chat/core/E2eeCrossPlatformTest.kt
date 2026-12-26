package com.walid.chat.core

import com.walid.chat.core.crypto.ImiE2eeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class E2eeCrossPlatformTest {

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    @Test
    fun androidEngineDecryptsWebGeneratedV2CiphertextAndMatchesSafetyNumber() {
        val alicePriv = hexToBytes("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bobPriv = hexToBytes("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val alicePub = ImiE2eeEngine.publicFromPrivate(alicePriv)
        val bobPub = ImiE2eeEngine.publicFromPrivate(bobPriv)

        val alicePubB64 = "hSDwCYkwp1R0i33ctD73Wg2_Og0mOBr066SpjqqbTmo"
        val bobPubB64 = "3p7bfXt9wbTTW2HC7OQ1Nz-DQ8hbeGdNrfx-FG-IK08"
        val chatId = "direct_0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val expectedPlaintext = "IMI cross-platform E2EE سلام 🔒"
        val webCiphertext =
            "imi:e2ee:v2:5I569LQ3N27udl_R:k7C47JS8tSZPZg058297sTnUMrn4BPboHsyZtn_cCbB3pnQa2Y8iZ63qL7PsItsOM9a43dU"
        val expectedSafetyNumber =
            "39693 16123 42930 18097\n35611 47344 21664 21536\n58929 04033 46660 28230"

        assertEquals(alicePubB64, ImiE2eeEngine.encodeBase64Url(alicePub))
        assertEquals(bobPubB64, ImiE2eeEngine.encodeBase64Url(bobPub))
        assertEquals(expectedSafetyNumber, ImiE2eeEngine.computeSafetyNumber(alicePub, bobPub))
        assertEquals(expectedSafetyNumber, ImiE2eeEngine.computeSafetyNumber(bobPub, alicePub))

        // Bob (Android) decrypts ciphertext produced by Alice (Web Crypto e2ee.ts)
        val bobDecrypted = ImiE2eeEngine.decryptPairwise(bobPriv, alicePubB64, webCiphertext, chatId)
        assertEquals(expectedPlaintext, bobDecrypted)

        // Alice (Android) can also decrypt her own sent message
        val aliceDecrypted = ImiE2eeEngine.decryptPairwise(alicePriv, bobPubB64, webCiphertext, chatId)
        assertEquals(expectedPlaintext, aliceDecrypted)

        // Wrong conversation context must fail AAD check
        val wrongCtx = ImiE2eeEngine.decryptPairwise(
            bobPriv,
            alicePubB64,
            webCiphertext,
            "direct_ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
        )
        assertNull(wrongCtx)

        // Tampered payload (flip a non-padding character in the ciphertext/tag) must fail GCM tag verification
        val midIdx = webCiphertext.length - 5
        val flippedChar = if (webCiphertext[midIdx] == 'A') 'B' else 'A'
        val tampered = webCiphertext.substring(0, midIdx) + flippedChar + webCiphertext.substring(midIdx + 1)
        assertNull(ImiE2eeEngine.decryptPairwise(bobPriv, alicePubB64, tampered, chatId))

        // Android-side encrypt -> decrypt round-trip stays within Firestore 1000-char limit
        val androidCt = ImiE2eeEngine.encryptPairwise(bobPriv, alicePubB64, expectedPlaintext, chatId)
        assertTrue(androidCt.startsWith(ImiE2eeEngine.MSG_PREFIX_V2))
        assertTrue(androidCt.length <= 1000)
        assertEquals(expectedPlaintext, ImiE2eeEngine.decryptPairwise(alicePriv, bobPubB64, androidCt, chatId))
    }

    @Test
    fun androidIdentityStorageNeverWritesRaw1AndPurgesLegacyRaw1() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("imi_e2ee_keystore_prefs", android.content.Context.MODE_PRIVATE)
        val uid = "phase4_no_raw1_user"
        prefs.edit().clear().commit()
        ImiE2eeEngine.clearSessionKeyPairForTest(uid)

        val generated = ImiE2eeEngine.getOrCreateIdentityKeyPair(context, uid)
        val storedAfterCreate = prefs.getString("priv_$uid", null)
        assertTrue(storedAfterCreate == null || storedAfterCreate.startsWith("ks1:"))
        assertEquals(
            ImiE2eeEngine.encodeBase64Url(generated.publicKey),
            prefs.getString("pub_$uid", null)
        )

        // Seed legacy raw1: entry and verify it is migrated to ks1: or purged from SharedPreferences
        val legacyPair = ImiE2eeEngine.generateKeyPair()
        ImiE2eeEngine.clearSessionKeyPairForTest(uid)
        prefs.edit()
            .putString("priv_$uid", "raw1:" + ImiE2eeEngine.encodeBase64Url(legacyPair.privateKey))
            .putString("pub_$uid", ImiE2eeEngine.encodeBase64Url(legacyPair.publicKey))
            .commit()

        val loaded = ImiE2eeEngine.getOrCreateIdentityKeyPair(context, uid)
        val storedAfterMigration = prefs.getString("priv_$uid", null)
        assertTrue(storedAfterMigration == null || storedAfterMigration.startsWith("ks1:"))
        assertEquals(
            ImiE2eeEngine.encodeBase64Url(legacyPair.publicKey),
            ImiE2eeEngine.encodeBase64Url(loaded.publicKey)
        )
    }

    @Test
    fun groupE2eeWrapEncryptDecryptAndRotationEnforcesEpochIsolation() {
        val alice = ImiE2eeEngine.generateKeyPair()
        val bob = ImiE2eeEngine.generateKeyPair()
        val carol = ImiE2eeEngine.generateKeyPair()
        val alicePub = ImiE2eeEngine.encodeBase64Url(alice.publicKey)
        val bobPub = ImiE2eeEngine.encodeBase64Url(bob.publicKey)
        val groupId = "group_study_2bac"

        val epoch1Key = ImiE2eeEngine.generateGroupKey()
        val wrapForBob = ImiE2eeEngine.wrapGroupKeyForMember(alice.privateKey, bobPub, epoch1Key, groupId, 1)
        val unwrappedBob = ImiE2eeEngine.unwrapGroupKeyFromMember(bob.privateKey, alicePub, wrapForBob, groupId)
        assertEquals(1, unwrappedBob?.first)
        assertTrue(epoch1Key.contentEquals(unwrappedBob!!.second))
        // Carol (not recipient) cannot unwrap Bob's envelope
        assertNull(ImiE2eeEngine.unwrapGroupKeyFromMember(carol.privateKey, alicePub, wrapForBob, groupId))

        val secretMsg = "رسالة جماعية مشفرة بالكامل 🔐"
        val ctEpoch1 = ImiE2eeEngine.encryptGroupMessage(epoch1Key, groupId, 1, secretMsg)
        assertTrue(ctEpoch1.startsWith(ImiE2eeEngine.GROUP_MSG_PREFIX))
        assertTrue(ImiE2eeEngine.isEncryptedMessage(ctEpoch1))
        assertEquals(1, ImiE2eeEngine.parseGroupMessageEpoch(ctEpoch1))
        assertEquals(secretMsg, ImiE2eeEngine.decryptGroupMessage(unwrappedBob.second, groupId, 1, ctEpoch1))
        // Wrong groupId or wrong epoch must fail AAD check
        assertNull(ImiE2eeEngine.decryptGroupMessage(unwrappedBob.second, "group_other", 1, ctEpoch1))
        assertNull(ImiE2eeEngine.decryptGroupMessage(unwrappedBob.second, groupId, 2, ctEpoch1))

        // After member removal, key rotates to epoch 2: old epoch 1 key cannot decrypt epoch 2 messages
        val epoch2Key = ImiE2eeEngine.generateGroupKey()
        val ctEpoch2 = ImiE2eeEngine.encryptGroupMessage(epoch2Key, groupId, 2, "رسالة بعد تدوير المفتاح")
        assertNull(ImiE2eeEngine.decryptGroupMessage(epoch1Key, groupId, 1, ctEpoch2))
        assertNull(ImiE2eeEngine.decryptGroupMessage(epoch1Key, groupId, 2, ctEpoch2))
        assertEquals("رسالة بعد تدوير المفتاح", ImiE2eeEngine.decryptGroupMessage(epoch2Key, groupId, 2, ctEpoch2))
    }

    @Test
    fun notificationResolutionAndDirectReplyHandleServerIdGroupsWithoutPlaintextDowngrade() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val uid = "alice_notif_test"
        val serverGroupId = "srvGrp99"
        ImiE2eeEngine.clearSessionKeyPairForTest(uid)
        ImiE2eeEngine.clearSessionGroupKeysForTest()

        val groupKey = ImiE2eeEngine.generateGroupKey()
        ImiE2eeEngine.saveGroupKey(context, uid, serverGroupId, epoch = 2, groupKey = groupKey)

        val cipher = ImiE2eeEngine.encryptGroupMessage(groupKey, serverGroupId, 2, "تأكيد إشعار المجموعة")
        val resolved = ImiE2eeEngine.resolveNotificationText(
            context = context,
            uid = uid,
            chatId = serverGroupId,
            rawText = cipher,
            encryptedPlaceholder = "🔒"
        )
        assertEquals("تأكيد إشعار المجموعة", resolved)

        // Key-exchange envelopes must be suppressed from visible notifications
        val bob = ImiE2eeEngine.generateKeyPair()
        val envelope = ImiE2eeEngine.wrapGroupKeyForMember(
            senderPrivateKey = bob.privateKey,
            memberPubBase64 = ImiE2eeEngine.encodeBase64Url(bob.publicKey),
            groupKey = groupKey,
            chatId = serverGroupId,
            epoch = 2
        )
        assertNull(
            ImiE2eeEngine.resolveNotificationText(
                context = context,
                uid = uid,
                chatId = serverGroupId,
                rawText = envelope,
                encryptedPlaceholder = "🔒"
            )
        )

        // Direct reply for server-ID group must encrypt with group key (never plaintext)
        val wireReply = com.walid.chat.core.NotificationActionReceiver.resolveEncryptedReplyWireText(
            context = context,
            uid = uid,
            chatId = serverGroupId,
            conversationType = "group",
            replyText = "رد آمن"
        )
        val nonNullReply = requireNotNull(wireReply) { "Expected encrypted direct reply for group" }
        assertTrue(nonNullReply.startsWith(ImiE2eeEngine.GROUP_MSG_PREFIX))
        assertEquals("رد آمن", ImiE2eeEngine.decryptGroupMessage(groupKey, serverGroupId, 2, nonNullReply))

        // Direct reply for missing group key must abort rather than downgrade to plaintext
        ImiE2eeEngine.clearSessionGroupKeysForTest()
        val blockedReply = com.walid.chat.core.NotificationActionReceiver.resolveEncryptedReplyWireText(
            context = context,
            uid = uid,
            chatId = "missing_group_id",
            conversationType = "group",
            replyText = "should fail closed"
        )
        assertNull(blockedReply)
    }
}


