package com.walid.chat.core.sync

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Protects sensitive offline outbox payloads and local sync metadata at rest
 * using AndroidKeyStore AES-256-GCM (hardware-backed when supported by device).
 *
 * Zero hardcoded keys: when AndroidKeyStore is unavailable (e.g. headless JVM/Robolectric
 * test runners), generates a per-process ephemeral 256-bit AES key in memory so
 * database rows remain encrypted rather than plaintext.
 */
object LocalStorageCipher {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEYSTORE_ALIAS = "imi_local_outbox_wrap_v1"
    private const val PREFIX_KEYSTORE = "lsc1:"
    private const val PREFIX_EPHEMERAL = "eph1:"
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    @Volatile
    private var ephemeralProcessKey: SecretKey? = null

    fun seal(ownerUid: String, recordId: String, plaintext: String): String {
        val aad = buildAad(ownerUid, recordId)
        val plainBytes = plaintext.toByteArray(Charsets.UTF_8)

        val ksKey = getOrCreateKeyStoreKey()
        if (ksKey != null) {
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, ksKey)
                cipher.updateAAD(aad)
                val ct = cipher.doFinal(plainBytes)
                return PREFIX_KEYSTORE + encodeB64(cipher.iv) + ":" + encodeB64(ct)
            }
        }

        val ephKey = getOrCreateEphemeralKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, ephKey)
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(plainBytes)
        return PREFIX_EPHEMERAL + encodeB64(cipher.iv) + ":" + encodeB64(ct)
    }

    fun unseal(ownerUid: String, recordId: String, stored: String): String? {
        val aad = buildAad(ownerUid, recordId)
        return when {
            stored.startsWith(PREFIX_KEYSTORE) -> {
                val parts = stored.removePrefix(PREFIX_KEYSTORE).split(':')
                if (parts.size != 2) return null
                val key = getOrCreateKeyStoreKey() ?: return null
                decryptParts(key, parts[0], parts[1], aad)
            }
            stored.startsWith(PREFIX_EPHEMERAL) -> {
                val parts = stored.removePrefix(PREFIX_EPHEMERAL).split(':')
                if (parts.size != 2) return null
                val key = getOrCreateEphemeralKey()
                decryptParts(key, parts[0], parts[1], aad)
            }
            else -> null
        }
    }

    fun isCiphertextEnvelope(value: String): Boolean =
        value.startsWith(PREFIX_KEYSTORE) || value.startsWith(PREFIX_EPHEMERAL)

    private fun decryptParts(key: SecretKey, ivB64: String, ctB64: String, aad: ByteArray): String? =
        runCatching {
            val iv = decodeB64(ivB64)
            val ct = decodeB64(ctB64)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad)
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()

    private fun buildAad(ownerUid: String, recordId: String): ByteArray =
        "imi-outbox-v1:${ownerUid.trim()}:${recordId.trim()}".toByteArray(Charsets.UTF_8)

    private fun getOrCreateKeyStoreKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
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

    private fun getOrCreateEphemeralKey(): SecretKey {
        ephemeralProcessKey?.let { return it }
        return synchronized(this) {
            ephemeralProcessKey ?: KeyGenerator.getInstance("AES").apply {
                init(256, secureRandom)
            }.generateKey().also { ephemeralProcessKey = it }
        }
    }

    private fun encodeB64(data: ByteArray): String =
        Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun decodeB64(text: String): ByteArray =
        Base64.decode(text, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
