package dev.macroid.transport

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Persistence seam for the paired [DeviceToken]. Production wiring uses
 * [EncryptedTokenStore] backed by the Android Keystore; tests use
 * [InMemoryTokenStore].
 *
 * Implementations MUST NOT log [DeviceToken.raw].
 */
interface TokenStore {
    fun save(token: DeviceToken)
    fun load(): DeviceToken?
    fun clear()
}

class InMemoryTokenStore : TokenStore {
    @Volatile
    private var token: DeviceToken? = null

    override fun save(token: DeviceToken) {
        this.token = token
    }

    override fun load(): DeviceToken? = token

    override fun clear() {
        token = null
    }

    override fun toString(): String = "InMemoryTokenStore(token=${if (token == null) "none" else "DeviceToken(***)"})"
}

/** Ciphertext-only blob persistence. Never store a plaintext [DeviceToken]. */
interface TokenBlobStore {
    fun read(): String?
    fun write(value: String?)
}

class InMemoryTokenBlobStore : TokenBlobStore {
    @Volatile
    private var value: String? = null

    override fun read(): String? = value

    override fun write(value: String?) {
        this.value = value
    }
}

class SharedPreferencesTokenBlobStore(
    private val prefs: SharedPreferences,
    private val key: String = EncryptedTokenStore.BLOB_KEY
) : TokenBlobStore {
    override fun read(): String? = prefs.getString(key, null)

    override fun write(value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }
}

/** AES-256-GCM helper used by [EncryptedTokenStore]. */
interface TokenCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

/**
 * AES-256-GCM with a 12-byte IV prefix. The authentication tag is appended by
 * the JCE provider, so a truncated or tampered blob fails decryption.
 */
class AesGcmTokenCipher(
    private val key: SecretKey,
    private val cipherFactory: () -> Cipher = { Cipher.getInstance(TRANSFORMATION) }
) : TokenCipher {
    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = cipherFactory()
        // Android Keystore rejects caller-supplied IVs when randomized
        // encryption is required. Let the provider generate the IV.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv != null && iv.size == IV_BYTES) { "Unexpected GCM IV length: ${iv?.size}" }
        val encrypted = cipher.doFinal(plaintext)
        return iv + encrypted
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > IV_BYTES) { "ciphertext too short" }
        val iv = ciphertext.copyOfRange(0, IV_BYTES)
        val payload = ciphertext.copyOfRange(IV_BYTES, ciphertext.size)
        val cipher = cipherFactory()
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(payload)
    }

    companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128

        fun softwareKey(raw: ByteArray = randomKeyBytes()): AesGcmTokenCipher {
            require(raw.size == 32) { "AES-256 key must be 32 bytes" }
            return AesGcmTokenCipher(SecretKeySpec(raw, "AES"))
        }

        private fun randomKeyBytes(): ByteArray {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return bytes
        }
    }
}

/**
 * Loads or creates a non-exportable AES-256-GCM key in `AndroidKeyStore`.
 */
class AndroidKeystoreAesGcmCipher(
    private val alias: String = EncryptedTokenStore.KEY_ALIAS
) : TokenCipher {
    private val delegate: AesGcmTokenCipher by lazy { AesGcmTokenCipher(loadOrCreateKey()) }

    override fun encrypt(plaintext: ByteArray): ByteArray = delegate.encrypt(plaintext)

    override fun decrypt(ciphertext: ByteArray): ByteArray = delegate.decrypt(ciphertext)

    private fun loadOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}

/**
 * Persists [DeviceToken] as AES-256-GCM ciphertext. SharedPreferences holds
 * only the Base64 blob; the wrapping key lives in the Android Keystore.
 */
class EncryptedTokenStore(
    private val blobs: TokenBlobStore,
    private val cipher: TokenCipher
) : TokenStore {
    @Synchronized
    override fun save(token: DeviceToken) {
        val encrypted = cipher.encrypt(token.raw.toByteArray(StandardCharsets.UTF_8))
        blobs.write(Base64.getEncoder().encodeToString(encrypted))
    }

    @Synchronized
    override fun load(): DeviceToken? {
        val encoded = blobs.read() ?: return null
        return try {
            val decrypted = cipher.decrypt(Base64.getDecoder().decode(encoded))
            DeviceToken(String(decrypted, StandardCharsets.UTF_8))
        } catch (_: GeneralSecurityException) {
            blobs.write(null)
            null
        } catch (_: IllegalArgumentException) {
            blobs.write(null)
            null
        }
    }

    @Synchronized
    override fun clear() {
        blobs.write(null)
    }

    override fun toString(): String =
        "EncryptedTokenStore(token=${if (blobs.read() == null) "none" else "DeviceToken(***)"})"

    companion object {
        const val PREFS = "macroid.tokens"
        const val BLOB_KEY = "device_token_blob"
        const val KEY_ALIAS = "dev.macroid.token.aes"

        fun create(context: Context): EncryptedTokenStore {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return EncryptedTokenStore(
                blobs = SharedPreferencesTokenBlobStore(prefs),
                cipher = AndroidKeystoreAesGcmCipher()
            )
        }

        fun inMemory(cipher: TokenCipher = AesGcmTokenCipher.softwareKey()): EncryptedTokenStore =
            EncryptedTokenStore(InMemoryTokenBlobStore(), cipher)
    }
}
