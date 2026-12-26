package com.walid.chat.core.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.math.BigInteger
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure Kotlin RFC 7748 X25519 + HKDF-SHA256 + AES-256-GCM end-to-end encryption engine.
 * Works down to minSdk 26 without native dependencies.
 */
object ImiE2eeEngine {
    const val KEY_PREFIX = "imi:e2ee:key:v1:"
    const val MSG_PREFIX = "imi:e2ee:v1:"
    const val MSG_PREFIX_V2 = "imi:e2ee:v2:"
    const val GROUP_MSG_PREFIX = "imi:e2ee:grp:v1:"
    const val GROUP_KEY_PREFIX = "imi:e2ee:grpkey:v1:"

    private const val PREFS_NAME = "imi_e2ee_keystore_prefs"
    private const val KEYSTORE_ALIAS = "imi_e2ee_master_wrap_key"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_LEN = 12
    private const val MAX_PEER_KEY_HISTORY = 8
    private const val MAX_REPLAY_ENTRIES = 200
    private val secureRandom = SecureRandom()
    private val sessionKeyPairs = java.util.concurrent.ConcurrentHashMap<String, KeyPairBytes>()
    private val sessionGroupKeys = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    // Curve25519 prime p = 2^255 - 19 and A24 = 121665
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val BASE_POINT_U: ByteArray = ByteArray(32).apply { this[0] = 9 }

    data class KeyPairBytes(
        val privateKey: ByteArray,
        val publicKey: ByteArray
    )

    fun generateKeyPair(): KeyPairBytes {
        val priv = ByteArray(32)
        secureRandom.nextBytes(priv)
        clampScalar(priv)
        val pub = x25519(priv, BASE_POINT_U)
        return KeyPairBytes(priv, pub)
    }

    fun publicFromPrivate(privateKey: ByteArray): ByteArray {
        val clamped = privateKey.copyOf(32)
        clampScalar(clamped)
        return x25519(clamped, BASE_POINT_U)
    }

    /**
     * Exact RFC 7748 X25519 scalar multiplication: returns 32-byte little-endian u-coordinate.
     */
    fun x25519(k: ByteArray, u: ByteArray): ByteArray {
        require(k.size == 32 && u.size == 32) { "X25519 expects 32-byte keys." }
        val clampedK = k.copyOf()
        clampScalar(clampedK)

        // Clear top bit of u per RFC 7748 Section 5
        val uCopy = u.copyOf()
        uCopy[31] = (uCopy[31].toInt() and 0x7F).toByte()
        val x1 = decodeLittleEndian(uCopy).mod(P)

        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = ((clampedK[t ushr 3].toInt() ushr (t and 7)) and 1)
            swap = swap xor kt
            if (swap != 0) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)

            val daPlusCb = da.add(cb).mod(P)
            val daMinusCb = da.subtract(cb).mod(P)
            x3 = daPlusCb.multiply(daPlusCb).mod(P)
            z3 = x1.multiply(daMinusCb.multiply(daMinusCb).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e).mod(P)).mod(P)).mod(P)
        }

        if (swap != 0) {
            x2 = x3
            z2 = z3
        }

        val invZ2 = z2.modPow(P.subtract(BigInteger.valueOf(2)), P)
        val result = x2.multiply(invZ2).mod(P)
        return encodeLittleEndian(result)
    }

    private fun clampScalar(scalar: ByteArray) {
        scalar[0] = (scalar[0].toInt() and 248).toByte()
        scalar[31] = (scalar[31].toInt() and 127).toByte()
        scalar[31] = (scalar[31].toInt() or 64).toByte()
    }

    private fun decodeLittleEndian(bytes: ByteArray): BigInteger {
        val bigEndian = ByteArray(bytes.size)
        for (i in bytes.indices) {
            bigEndian[bytes.size - 1 - i] = bytes[i]
        }
        return BigInteger(1, bigEndian)
    }

    private fun encodeLittleEndian(value: BigInteger): ByteArray {
        val bigEndian = value.mod(P).toByteArray()
        val out = ByteArray(32)
        for (i in 0 until 32) {
            val beIdx = bigEndian.size - 1 - i
            out[i] = if (beIdx >= 0) bigEndian[beIdx] else 0
        }
        return out
    }

    /**
     * HKDF-SHA256 extracting & expanding a 32-byte AES-256 key.
     */
    fun deriveAesKey(sharedSecret: ByteArray, contextInfo: ByteArray): ByteArray {
        val zeroCheck = sharedSecret.fold(0) { acc, b -> acc or (b.toInt() and 0xFF) }
        require(zeroCheck != 0) { "Invalid low-order shared secret." }

        val salt = "IMI-E2EE-SALT-V1".toByteArray(Charsets.UTF_8)
        val prkMac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(salt, "HmacSHA256"))
        }
        val prk = prkMac.doFinal(sharedSecret)

        val okmMac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(prk, "HmacSHA256"))
        }
        okmMac.update(contextInfo)
        okmMac.update(byteArrayOf(0x01))
        return okmMac.doFinal().copyOf(32)
    }

    fun encryptWithPeerPublicKey(peerPubBase64: String, plaintext: String): String {
        val peerPub = decodeBase64Url(peerPubBase64)
        require(peerPub.size == 32) { "Invalid peer public key" }

        val ephemeral = generateKeyPair()
        val shared = x25519(ephemeral.privateKey, peerPub)
        val info = ephemeral.publicKey + peerPub
        val aesKeyBytes = deriveAesKey(shared, info)

        val iv = ByteArray(GCM_IV_LEN).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(aesKeyBytes, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(info)
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val ephB64 = encodeBase64Url(ephemeral.publicKey)
        val ivB64 = encodeBase64Url(iv)
        val ctB64 = encodeBase64Url(ciphertext)
        return "$MSG_PREFIX$ephB64:$ivB64:$ctB64"
    }

    fun decryptWithPrivateKey(myPrivateKey: ByteArray, payload: String): String? {
        if (!payload.startsWith(MSG_PREFIX)) return null
        val parts = payload.removePrefix(MSG_PREFIX).split(':')
        if (parts.size != 3) return null
        return runCatching {
            val ephPub = decodeBase64Url(parts[0])
            val iv = decodeBase64Url(parts[1])
            val ciphertext = decodeBase64Url(parts[2])
            if (ephPub.size != 32 || iv.size != GCM_IV_LEN || ciphertext.size < 16) return null

            val myPub = publicFromPrivate(myPrivateKey)
            val shared = x25519(myPrivateKey, ephPub)
            val info = ephPub + myPub
            val aesKeyBytes = deriveAesKey(shared, info)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(aesKeyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(info)
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    /**
     * Pairwise X25519 + HKDF-SHA256 + AES-256-GCM encryption.
     * Both sender and recipient derive the symmetric key from their own private key and the peer's public key,
     * allowing both devices to decrypt sent and received history across app restarts without storing plaintext.
     */
    fun encryptPairwise(
        myPrivateKey: ByteArray,
        peerPubBase64: String,
        plaintext: String,
        contextId: String = ""
    ): String {
        val peerPub = decodeBase64Url(peerPubBase64)
        require(peerPub.size == 32) { "Invalid peer public key" }
        val myPub = publicFromPrivate(myPrivateKey)
        val shared = x25519(myPrivateKey, peerPub)
        val info = pairwiseContextInfo(myPub, peerPub, contextId)
        val aesKeyBytes = deriveAesKey(shared, info)

        val iv = ByteArray(GCM_IV_LEN).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(aesKeyBytes, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(info)
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val ivB64 = encodeBase64Url(iv)
        val ctB64 = encodeBase64Url(ciphertext)
        return "$MSG_PREFIX_V2$ivB64:$ctB64"
    }

    fun decryptPairwise(
        myPrivateKey: ByteArray,
        peerPubBase64: String?,
        payload: String,
        contextId: String = ""
    ): String? {
        if (!payload.startsWith(MSG_PREFIX_V2) || peerPubBase64.isNullOrBlank()) return null
        val parts = payload.removePrefix(MSG_PREFIX_V2).split(':')
        if (parts.size != 2) return null
        return runCatching {
            val peerPub = decodeBase64Url(peerPubBase64)
            val iv = decodeBase64Url(parts[0])
            val ciphertext = decodeBase64Url(parts[1])
            if (peerPub.size != 32 || iv.size != GCM_IV_LEN || ciphertext.size < 16) return null

            val myPub = publicFromPrivate(myPrivateKey)
            val shared = x25519(myPrivateKey, peerPub)
            val info = pairwiseContextInfo(myPub, peerPub, contextId)
            val aesKeyBytes = deriveAesKey(shared, info)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(aesKeyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(info)
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    fun decryptMessage(
        myPrivateKey: ByteArray,
        payload: String,
        peerPubBase64: String? = null,
        previousPeerPubBase64: String? = null,
        contextId: String = "",
        historicalPeerPubsBase64: List<String> = emptyList()
    ): String? {
        val clean = payload.trim()
        return when {
            clean.startsWith(MSG_PREFIX_V2) -> {
                val candidateKeys = buildList {
                    if (!peerPubBase64.isNullOrBlank()) add(peerPubBase64)
                    if (!previousPeerPubBase64.isNullOrBlank() && previousPeerPubBase64 !in this) {
                        add(previousPeerPubBase64)
                    }
                    for (candidate in historicalPeerPubsBase64) {
                        if (candidate.isNotBlank() && candidate !in this) add(candidate)
                    }
                }
                for (candidate in candidateKeys) {
                    val decrypted = decryptPairwise(myPrivateKey, candidate, clean, contextId)
                    if (decrypted != null) return decrypted
                }
                null
            }
            clean.startsWith(MSG_PREFIX) -> decryptWithPrivateKey(myPrivateKey, clean)
            else -> null
        }
    }

    /**
     * Splits arbitrary plaintext cleanly along UTF-8 byte & Unicode codepoint boundaries so every
     * encrypted v2 payload stays safely under the 1000-character message document limit.
     */
    fun splitPlaintextForE2ee(plaintext: String, maxChunkUtf8Bytes: Int = 640): List<String> {
        val limit = maxChunkUtf8Bytes.coerceIn(64, 680)
        if (plaintext.isEmpty()) return emptyList()
        if (plaintext.toByteArray(Charsets.UTF_8).size <= limit) return listOf(plaintext)

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < plaintext.length) {
            var byteCount = 0
            var end = start
            var lastWhitespaceBreak = -1
            while (end < plaintext.length) {
                val cp = Character.codePointAt(plaintext, end)
                val charCount = Character.charCount(cp)
                val cpBytes = when {
                    cp <= 0x7F -> 1
                    cp <= 0x7FF -> 2
                    cp <= 0xFFFF -> 3
                    else -> 4
                }
                if (byteCount + cpBytes > limit) break
                byteCount += cpBytes
                end += charCount
                if (Character.isWhitespace(cp)) {
                    lastWhitespaceBreak = end
                }
            }
            val chosenEnd = when {
                end >= plaintext.length -> plaintext.length
                lastWhitespaceBreak > start + ((end - start) / 2) -> lastWhitespaceBreak
                end > start -> end
                else -> (start + Character.charCount(Character.codePointAt(plaintext, start)))
                    .coerceAtMost(plaintext.length)
            }
            chunks += plaintext.substring(start, chosenEnd)
            start = chosenEnd
        }
        return chunks.filter { it.isNotEmpty() }
    }

    private fun pairwiseContextInfo(
        pubA: ByteArray,
        pubB: ByteArray,
        contextId: String = ""
    ): ByteArray {
        val b64A = encodeBase64Url(pubA)
        val b64B = encodeBase64Url(pubB)
        val (first, second) = if (b64A <= b64B) pubA to pubB else pubB to pubA
        val base = "IMI-E2EE-V2".toByteArray(Charsets.UTF_8) + first + second
        val cleanCtx = contextId.trim()
        return if (cleanCtx.isEmpty()) {
            base
        } else {
            base + ":ctx:$cleanCtx".toByteArray(Charsets.UTF_8)
        }
    }

    // ---- Group E2EE (Sender-Key / Epoch AES-256-GCM wrapped per-member via X25519) ----

    fun generateGroupKey(): ByteArray =
        ByteArray(32).also { secureRandom.nextBytes(it) }

    fun wrapGroupKeyForMember(
        senderPrivateKey: ByteArray,
        memberPubBase64: String,
        groupKey: ByteArray,
        chatId: String,
        epoch: Int
    ): String {
        require(groupKey.size == 32) { "Group key must be 32 bytes." }
        require(epoch >= 1) { "Group key epoch must be >= 1." }
        val keyB64 = encodeBase64Url(groupKey)
        val wrapped = encryptPairwise(
            myPrivateKey = senderPrivateKey,
            peerPubBase64 = memberPubBase64,
            plaintext = keyB64,
            contextId = "grpkey:${chatId.trim()}:$epoch"
        )
        return "$GROUP_KEY_PREFIX$epoch:$wrapped"
    }

    fun unwrapGroupKeyFromMember(
        myPrivateKey: ByteArray,
        senderPubBase64: String,
        envelope: String,
        chatId: String
    ): Pair<Int, ByteArray>? {
        val clean = envelope.trim()
        if (!clean.startsWith(GROUP_KEY_PREFIX)) return null
        val rest = clean.removePrefix(GROUP_KEY_PREFIX)
        val sep = rest.indexOf(':')
        if (sep <= 0) return null
        val epoch = rest.substring(0, sep).toIntOrNull()?.takeIf { it >= 1 } ?: return null
        val wrapped = rest.substring(sep + 1)
        val keyB64 = decryptPairwise(
            myPrivateKey = myPrivateKey,
            peerPubBase64 = senderPubBase64,
            payload = wrapped,
            contextId = "grpkey:${chatId.trim()}:$epoch"
        ) ?: return null
        val raw = runCatching { decodeBase64Url(keyB64) }.getOrNull() ?: return null
        return if (raw.size == 32) epoch to raw else null
    }

    fun encryptGroupMessage(
        groupKey: ByteArray,
        chatId: String,
        epoch: Int,
        plaintext: String
    ): String {
        require(groupKey.size == 32) { "Group key must be 32 bytes." }
        require(epoch >= 1) { "Group key epoch must be >= 1." }
        val aad = "IMI-E2EE-GRP-V1:${chatId.trim()}:$epoch".toByteArray(Charsets.UTF_8)
        val iv = ByteArray(GCM_IV_LEN).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(groupKey, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return "$GROUP_MSG_PREFIX$epoch:${encodeBase64Url(iv)}:${encodeBase64Url(ciphertext)}"
    }

    fun decryptGroupMessage(
        groupKey: ByteArray,
        chatId: String,
        expectedEpoch: Int,
        payload: String
    ): String? {
        val clean = payload.trim()
        if (!clean.startsWith(GROUP_MSG_PREFIX) || groupKey.size != 32 || expectedEpoch < 1) return null
        val parts = clean.removePrefix(GROUP_MSG_PREFIX).split(':')
        if (parts.size != 3) return null
        val epoch = parts[0].toIntOrNull() ?: return null
        if (epoch != expectedEpoch) return null
        return runCatching {
            val iv = decodeBase64Url(parts[1])
            val ciphertext = decodeBase64Url(parts[2])
            if (iv.size != GCM_IV_LEN || ciphertext.size < 16) return null
            val aad = "IMI-E2EE-GRP-V1:${chatId.trim()}:$epoch".toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(groupKey, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(aad)
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    fun parseGroupMessageEpoch(payload: String): Int? {
        val clean = payload.trim()
        if (!clean.startsWith(GROUP_MSG_PREFIX)) return null
        val firstPart = clean.removePrefix(GROUP_MSG_PREFIX).substringBefore(':')
        return firstPart.toIntOrNull()?.takeIf { it >= 1 }
    }

    fun isGroupEncryptedMessage(text: String): Boolean =
        text.trim().startsWith(GROUP_MSG_PREFIX)

    fun isGroupKeyEnvelope(text: String): Boolean =
        text.trim().startsWith(GROUP_KEY_PREFIX)

    fun isEncryptedMessage(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.startsWith(MSG_PREFIX) ||
            trimmed.startsWith(MSG_PREFIX_V2) ||
            trimmed.startsWith(GROUP_MSG_PREFIX)
    }

    fun isKeyAnnouncement(text: String): Boolean = text.trim().startsWith(KEY_PREFIX)

    fun parseKeyAnnouncement(text: String): String? {
        val clean = text.trim()
        if (!clean.startsWith(KEY_PREFIX)) return null
        val candidate = clean.removePrefix(KEY_PREFIX).trim()
        val decoded = runCatching { decodeBase64Url(candidate) }.getOrNull() ?: return null
        return if (decoded.size == 32) candidate else null
    }

    fun computeSafetyNumber(keyA: ByteArray, keyB: ByteArray): String {
        val b64A = encodeBase64Url(keyA)
        val b64B = encodeBase64Url(keyB)
        val (first, second) = if (b64A <= b64B) keyA to keyB else keyB to keyA
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update("IMI-SAFETY-V1".toByteArray(Charsets.UTF_8))
            update(first)
            update(second)
        }.digest()
        // Format into 60 digits (12 groups of 5) using IMI X25519 identity safety fingerprints
        val digits = StringBuilder(60)
        for (i in 0 until 12) {
            val offset = (i * 2) % (digest.size - 2)
            val chunk = ((digest[offset].toInt() and 0xFF) shl 8) or (digest[offset + 1].toInt() and 0xFF)
            digits.append((chunk % 100000).toString().padStart(5, '0'))
        }
        return digits.chunked(5).chunked(4).joinToString("\n") { row -> row.joinToString(" ") }
    }

    fun formatSingleKeyCode(pubBase64: String): String {
        val bytes = runCatching { decodeBase64Url(pubBase64) }.getOrNull() ?: return ""
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = StringBuilder(30)
        for (i in 0 until 6) {
            val chunk = ((hash[i * 2].toInt() and 0xFF) shl 8) or (hash[i * 2 + 1].toInt() and 0xFF)
            out.append((chunk % 100000).toString().padStart(5, '0'))
            if (i < 5) out.append(' ')
        }
        return out.toString()
    }

    // ---- Device storage (AndroidKeyStore-wrapped when available) ----

    fun getOrCreateIdentityKeyPair(context: Context, uid: String): KeyPairBytes {
        val cleanUid = uid.trim().ifBlank { "default" }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val privKeyPref = "priv_$cleanUid"
        val pubKeyPref = "pub_$cleanUid"
        val storedPriv = prefs.getString(privKeyPref, null)
        val storedPub = prefs.getString(pubKeyPref, null)
        if (!storedPriv.isNullOrBlank() && !storedPub.isNullOrBlank()) {
            val pubBytes = runCatching { decodeBase64Url(storedPub) }.getOrNull()
            if (storedPriv.startsWith("raw1:")) {
                val legacyPriv = runCatching { decodeBase64Url(storedPriv.removePrefix("raw1:")) }.getOrNull()
                if (legacyPriv != null && legacyPriv.size == 32 && pubBytes != null && pubBytes.size == 32) {
                    val migrated = wrapSecretOrNull(legacyPriv)
                    if (migrated != null) {
                        prefs.edit().putString(privKeyPref, migrated).apply()
                    } else {
                        prefs.edit().remove(privKeyPref).apply()
                        sessionKeyPairs[cleanUid] = KeyPairBytes(legacyPriv, pubBytes)
                    }
                    return KeyPairBytes(legacyPriv, pubBytes)
                }
                prefs.edit().remove(privKeyPref).apply()
            } else {
                val unwrapped = unwrapSecret(storedPriv)
                if (unwrapped != null && unwrapped.size == 32 && pubBytes != null && pubBytes.size == 32) {
                    sessionKeyPairs[cleanUid] = KeyPairBytes(unwrapped, pubBytes)
                    return KeyPairBytes(unwrapped, pubBytes)
                }
            }
        }
        sessionKeyPairs[cleanUid]?.let { return it }
        val generated = generateKeyPair()
        val wrapped = wrapSecretOrNull(generated.privateKey)
        if (wrapped != null) {
            prefs.edit()
                .putString(privKeyPref, wrapped)
                .putString(pubKeyPref, encodeBase64Url(generated.publicKey))
                .apply()
        } else {
            prefs.edit()
                .remove(privKeyPref)
                .putString(pubKeyPref, encodeBase64Url(generated.publicKey))
                .apply()
        }
        sessionKeyPairs[cleanUid] = generated
        return generated
    }

    internal fun clearSessionKeyPairForTest(uid: String) {
        sessionKeyPairs.remove(uid.trim().ifBlank { "default" })
    }

    fun isKeyStoreProtected(context: Context, uid: String): Boolean {
        val cleanUid = uid.trim().ifBlank { "default" }
        val storedPriv = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("priv_$cleanUid", null)
        return storedPriv?.startsWith("ks1:") == true
    }

    fun getKeyAnnouncementText(context: Context, uid: String): String {
        val pair = getOrCreateIdentityKeyPair(context, uid)
        return KEY_PREFIX + encodeBase64Url(pair.publicKey)
    }

    fun savePeerPublicKey(context: Context, uid: String, chatId: String, peerPubBase64: String) {
        val decoded = runCatching { decodeBase64Url(peerPubBase64) }.getOrNull() ?: return
        if (decoded.size != 32) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString("peer_${uid}_$chatId", null)
        val existingHist = prefs.getString("peer_hist_${uid}_$chatId", null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val updatedHist = buildList {
            add(peerPubBase64)
            if (!existing.isNullOrBlank() && existing != peerPubBase64) add(existing)
            for (entry in existingHist) {
                if (entry != peerPubBase64 && entry !in this && size < MAX_PEER_KEY_HISTORY) {
                    add(entry)
                }
            }
        }
        if (existing != peerPubBase64 || existingHist != updatedHist) {
            prefs.edit().apply {
                if (!existing.isNullOrBlank() && existing != peerPubBase64) {
                    putString("prev_peer_${uid}_$chatId", existing)
                }
                putString("peer_${uid}_$chatId", peerPubBase64)
                putString("peer_hist_${uid}_$chatId", updatedHist.joinToString("\n"))
                if (existing != peerPubBase64) {
                    putBoolean("verified_${uid}_$chatId", false)
                }
            }.apply()
        }
    }

    fun getPeerPublicKey(context: Context, uid: String, chatId: String): String? =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("peer_${uid}_$chatId", null)

    fun getPreviousPeerPublicKey(context: Context, uid: String, chatId: String): String? =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("prev_peer_${uid}_$chatId", null)

    fun getPeerPublicKeyHistory(context: Context, uid: String, chatId: String): List<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getString("peer_${uid}_$chatId", null)
        val prev = prefs.getString("prev_peer_${uid}_$chatId", null)
        val hist = prefs.getString("peer_hist_${uid}_$chatId", null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()
        return buildList {
            if (!current.isNullOrBlank()) add(current)
            if (!prev.isNullOrBlank() && prev !in this) add(prev)
            for (entry in hist) {
                if (entry !in this && size < MAX_PEER_KEY_HISTORY) add(entry)
            }
        }
    }

    fun hasAnnouncedKey(context: Context, uid: String, chatId: String, announcement: String): Boolean {
        val stored = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("announced_${uid}_$chatId", null)
        return stored == announcement
    }

    fun markKeyAnnounced(context: Context, uid: String, chatId: String, announcement: String) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("announced_${uid}_$chatId", announcement)
            .apply()
    }

    fun saveGroupKey(
        context: Context,
        uid: String,
        chatId: String,
        epoch: Int,
        groupKey: ByteArray
    ) {
        val cleanUid = uid.trim()
        val cleanChatId = chatId.trim()
        if (cleanUid.isBlank() || cleanChatId.isBlank() || epoch < 1 || groupKey.size != 32) return
        val copy = groupKey.copyOf()
        sessionGroupKeys["$cleanUid|$cleanChatId|$epoch"] = copy
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val wrapped = wrapSecretOrNull(copy)
        val currentLatest = prefs.getInt("grp_latest_${cleanUid}_$cleanChatId", 0)
        prefs.edit().apply {
            if (wrapped != null) {
                putString("grpkey_${cleanUid}_${cleanChatId}_$epoch", wrapped)
            }
            if (epoch >= currentLatest) {
                putInt("grp_latest_${cleanUid}_$cleanChatId", epoch)
            }
        }.apply()
    }

    fun getGroupKey(
        context: Context,
        uid: String,
        chatId: String,
        epoch: Int
    ): ByteArray? {
        val cleanUid = uid.trim()
        val cleanChatId = chatId.trim()
        if (cleanUid.isBlank() || cleanChatId.isBlank() || epoch < 1) return null
        sessionGroupKeys["$cleanUid|$cleanChatId|$epoch"]?.let { return it.copyOf() }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getString("grpkey_${cleanUid}_${cleanChatId}_$epoch", null) ?: return null
        val unwrapped = unwrapSecret(stored)?.takeIf { it.size == 32 } ?: return null
        sessionGroupKeys["$cleanUid|$cleanChatId|$epoch"] = unwrapped
        return unwrapped.copyOf()
    }

    fun getLatestGroupKey(
        context: Context,
        uid: String,
        chatId: String
    ): Pair<Int, ByteArray>? {
        val cleanUid = uid.trim()
        val cleanChatId = chatId.trim()
        if (cleanUid.isBlank() || cleanChatId.isBlank()) return null
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val latestPrefEpoch = prefs.getInt("grp_latest_${cleanUid}_$cleanChatId", 0)
        if (latestPrefEpoch >= 1) {
            getGroupKey(context, cleanUid, cleanChatId, latestPrefEpoch)?.let {
                return latestPrefEpoch to it
            }
        }
        val prefix = "$cleanUid|$cleanChatId|"
        var bestEpoch = 0
        var bestKey: ByteArray? = null
        for ((k, v) in sessionGroupKeys) {
            if (k.startsWith(prefix)) {
                val ep = k.removePrefix(prefix).toIntOrNull() ?: 0
                if (ep > bestEpoch && v.size == 32) {
                    bestEpoch = ep
                    bestKey = v
                }
            }
        }
        return if (bestEpoch >= 1 && bestKey != null) bestEpoch to bestKey.copyOf() else null
    }

    fun clearSessionGroupKeysForTest() {
        sessionGroupKeys.clear()
    }

    fun isSafetyVerified(context: Context, uid: String, chatId: String): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("verified_${uid}_$chatId", false)

    fun setSafetyVerified(context: Context, uid: String, chatId: String, verified: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("verified_${uid}_$chatId", verified)
            .apply()
    }

    /**
     * Records a ciphertext fingerprint bound to [canonicalMsgId] and returns true ONLY if the
     * exact same ciphertext was previously seen under a different message ID (replay indicator).
     */
    fun recordAndDetectCipherReplay(
        context: Context,
        uid: String,
        chatId: String,
        payload: String,
        canonicalMsgId: String
    ): Boolean {
        val cleanPayload = payload.trim()
        if (!cleanPayload.startsWith(MSG_PREFIX_V2) || uid.isBlank() || chatId.isBlank() || canonicalMsgId.isBlank()) {
            return false
        }
        val payloadHash = MessageDigest.getInstance("SHA-256")
            .digest(cleanPayload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(java.util.Locale.US, it) }
            .take(24)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "replay_${uid}_$chatId"
        val existing = prefs.getString(key, null)
            ?.split('\n')
            ?.mapNotNull { line ->
                val sep = line.indexOf('|')
                if (sep <= 0) null else line.substring(0, sep) to line.substring(sep + 1)
            }
            ?.toMutableList()
            ?: mutableListOf()

        val match = existing.firstOrNull { it.first == payloadHash }
        if (match != null) {
            return match.second != canonicalMsgId
        }
        existing.add(0, payloadHash to canonicalMsgId)
        val bounded = existing.take(MAX_REPLAY_ENTRIES)
        prefs.edit()
            .putString(key, bounded.joinToString("\n") { "${it.first}|${it.second}" })
            .apply()
        return false
    }

    fun decryptChatTextOrFallback(
        context: Context,
        uid: String,
        rawText: String,
        encryptedPlaceholder: String,
        chatId: String? = null
    ): String {
        if (!isEncryptedMessage(rawText)) return rawText
        val pair = getOrCreateIdentityKeyPair(context, uid)
        val peerPub = chatId?.let { getPeerPublicKey(context, uid, it) }
        val prevPeerPub = chatId?.let { getPreviousPeerPublicKey(context, uid, it) }
        val peerHistory = chatId?.let { getPeerPublicKeyHistory(context, uid, it) }.orEmpty()
        return decryptMessage(
            myPrivateKey = pair.privateKey,
            payload = rawText,
            peerPubBase64 = peerPub,
            previousPeerPubBase64 = prevPeerPub,
            contextId = chatId.orEmpty(),
            historicalPeerPubsBase64 = peerHistory
        ) ?: encryptedPlaceholder
    }

    /**
     * Resolves push notification body safely:
     * - Returns null for key announcement packets (which must never trigger a user notification).
     * - Decrypts encrypted payloads on-device if possible, or substitutes [encryptedPlaceholder]
     *   so raw cipherstrings never leak in notifications.
     */
    fun resolveNotificationText(
        context: Context,
        uid: String?,
        chatId: String,
        rawText: String,
        encryptedPlaceholder: String
    ): String? {
        if (isKeyAnnouncement(rawText) || isGroupKeyEnvelope(rawText)) return null
        if (!isEncryptedMessage(rawText)) return rawText
        if (uid.isNullOrBlank() || chatId.isBlank()) {
            return encryptedPlaceholder
        }
        val clean = rawText.trim()
        if (clean.startsWith(GROUP_MSG_PREFIX)) {
            val epoch = parseGroupMessageEpoch(clean) ?: return encryptedPlaceholder
            val groupKey = getGroupKey(context, uid, chatId, epoch) ?: return encryptedPlaceholder
            return runCatching {
                decryptGroupMessage(groupKey, chatId, epoch, clean)
            }.getOrNull() ?: encryptedPlaceholder
        }
        return runCatching {
            decryptChatTextOrFallback(
                context = context,
                uid = uid,
                rawText = rawText,
                encryptedPlaceholder = encryptedPlaceholder,
                chatId = chatId
            )
        }.getOrDefault(encryptedPlaceholder)
    }

    private fun getOrCreateKeyStoreKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            gen.generateKey()
        }
    }.getOrNull()

    private fun wrapSecretOrNull(secret: ByteArray): String? {
        val ksKey = getOrCreateKeyStoreKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, ksKey)
            val iv = cipher.iv
            val ct = cipher.doFinal(secret)
            "ks1:" + encodeBase64Url(iv) + ":" + encodeBase64Url(ct)
        }.getOrNull()
    }

    private fun unwrapSecret(stored: String): ByteArray? {
        if (stored.startsWith("ks1:")) {
            val parts = stored.removePrefix("ks1:").split(':')
            if (parts.size != 2) return null
            val ksKey = getOrCreateKeyStoreKey() ?: return null
            return runCatching {
                val iv = decodeBase64Url(parts[0])
                val ct = decodeBase64Url(parts[1])
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, ksKey, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(ct)
            }.getOrNull()
        }
        return null
    }

    fun encodeBase64Url(data: ByteArray): String =
        Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    fun decodeBase64Url(text: String): ByteArray =
        Base64.decode(text, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
