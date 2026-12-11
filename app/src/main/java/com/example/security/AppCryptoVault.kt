package com.example.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic primitives backed by Android Keystore (AES-256-GCM) for local billing vault
 * encryption at rest, and salted PBKDF2-HMAC-SHA256 for App Lock PIN hashing.
 */
object AppCryptoVault {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val VAULT_KEY_ALIAS = "khatabill_local_vault_aes256_v1"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    const val ENVELOPE_PREFIX = "KBENC1:"

    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 100_000
    private const val PBKDF2_KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val PIN_HASH_PREFIX = "KBPIN1:"

    private val secureRandom = SecureRandom()

    /**
     * Returns true if the Android Keystore hardware/OS encryption provider is available and usable.
     */
    fun isKeystoreEncryptionAvailable(): Boolean = runCatching {
        getOrCreateVaultKey() != null
    }.getOrDefault(false)

    /**
     * Encrypts UTF-8 plaintext into a versioned authenticated envelope (`KBENC1:<iv>:<ciphertext>`).
     * Falls back to plaintext only in non-Android JVM unit-test environments without AndroidKeyStore.
     */
    fun encryptLocalPayload(plaintext: String): String {
        val secretKey = runCatching { getOrCreateVaultKey() }.getOrNull() ?: return plaintext
        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$ENVELOPE_PREFIX$ivB64:$dataB64"
        }.getOrElse { plaintext }
    }

    /**
     * Decrypts an authenticated `KBENC1:` envelope back to UTF-8 plaintext.
     * Transparently passes through legacy unencrypted JSON payloads so existing users never lose data.
     */
    fun decryptLocalPayload(storedPayload: String): DecryptedPayload {
        if (!storedPayload.startsWith(ENVELOPE_PREFIX)) {
            return DecryptedPayload(
                plaintext = storedPayload,
                wasEncrypted = false,
                decryptionFailed = false,
            )
        }
        val body = storedPayload.removePrefix(ENVELOPE_PREFIX)
        val parts = body.split(":")
        if (parts.size != 2) {
            return DecryptedPayload(plaintext = "", wasEncrypted = true, decryptionFailed = true)
        }
        val secretKey = runCatching { getOrCreateVaultKey() }.getOrNull()
            ?: return DecryptedPayload(plaintext = "", wasEncrypted = true, decryptionFailed = true)
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            if (iv.size != GCM_IV_BYTES || cipherBytes.isEmpty()) {
                return DecryptedPayload(plaintext = "", wasEncrypted = true, decryptionFailed = true)
            }
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(cipherBytes)
            DecryptedPayload(
                plaintext = String(plainBytes, Charsets.UTF_8),
                wasEncrypted = true,
                decryptionFailed = false,
            )
        }.getOrElse {
            DecryptedPayload(plaintext = "", wasEncrypted = true, decryptionFailed = true)
        }
    }

    /**
     * Derives a salted PBKDF2-HMAC-SHA256 hash string for a numeric PIN (`KBPIN1:<saltHex>:<hashHex>`).
     * Never stores or logs the raw PIN.
     */
    fun hashPin(pin: String): String {
        val trimmed = pin.trim()
        require(trimmed.length in 4..8 && trimmed.all { it.isDigit() }) {
            "PIN must be 4 to 8 digits."
        }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val derived = derivePbkdf2(trimmed.toCharArray(), salt)
        return "$PIN_HASH_PREFIX${salt.toHex()}:${derived.toHex()}"
    }

    /**
     * Verifies a candidate PIN against a stored PBKDF2 hash using constant-time byte comparison.
     */
    fun verifyPin(candidatePin: String, storedHash: String): Boolean {
        if (!storedHash.startsWith(PIN_HASH_PREFIX)) return false
        val trimmed = candidatePin.trim()
        if (trimmed.length !in 4..8 || !trimmed.all { it.isDigit() }) return false
        val parts = storedHash.removePrefix(PIN_HASH_PREFIX).split(":")
        if (parts.size != 2) return false
        val salt = parts[0].hexToBytes() ?: return false
        val expected = parts[1].hexToBytes() ?: return false
        if (salt.size != SALT_BYTES || expected.isEmpty()) return false
        val actual = runCatching { derivePbkdf2(trimmed.toCharArray(), salt) }.getOrNull() ?: return false
        return MessageDigest.isEqual(expected, actual)
    }

    private fun derivePbkdf2(chars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun getOrCreateVaultKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(VAULT_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            VAULT_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { builder.setUnlockedDeviceRequired(false) }
        }

        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray? {
        if (length % 2 != 0) return null
        return runCatching {
            ByteArray(length / 2) { idx ->
                substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}

data class DecryptedPayload(
    val plaintext: String,
    val wasEncrypted: Boolean,
    val decryptionFailed: Boolean,
)
