package dev.macroid.transport

import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.InvalidAlgorithmParameterException
import java.security.Key
import java.security.Provider
import java.security.SecureRandom
import java.security.spec.AlgorithmParameterSpec
import javax.crypto.Cipher
import javax.crypto.CipherSpi
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EncryptedTokenStoreTest {
    private val fakeToken = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"

    @Test
    fun encryptedStoreRoundTripSurvivesReloadWithoutPlaintextBlob() {
        val blobs = InMemoryTokenBlobStore()
        val cipher = AesGcmTokenCipher.softwareKey()
        val store: TokenStore = EncryptedTokenStore(blobs, cipher)

        assertNull(store.load())
        store.save(DeviceToken(fakeToken))

        val blob = blobs.read()
        assertTrue(blob != null && blob.isNotBlank())
        assertFalse(blob!!.contains(fakeToken))
        assertFalse(blob.contains("macroid_"))
        assertEquals(fakeToken, store.load()?.raw)

        val reloaded: TokenStore = EncryptedTokenStore(blobs, cipher)
        assertEquals(fakeToken, reloaded.load()?.raw)

        store.clear()
        assertNull(store.load())
        assertNull(blobs.read())
        assertFalse(store.toString().contains(fakeToken))
    }

    @Test
    fun tamperedCiphertextIsRejectedAndCleared() {
        val blobs = InMemoryTokenBlobStore()
        val store = EncryptedTokenStore(blobs, AesGcmTokenCipher.softwareKey())
        store.save(DeviceToken(fakeToken))
        blobs.write("AAAA" + blobs.read())
        assertNull(store.load())
        assertNull(blobs.read())
    }

    @Test
    fun unrelatedLoadFailureDoesNotWipeStoredBlob() {
        val blobs = InMemoryTokenBlobStore()
        blobs.write("c3RvcmVkLWJsb2I=")
        val store = EncryptedTokenStore(
            blobs,
            object : TokenCipher {
                override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
                override fun decrypt(ciphertext: ByteArray): ByteArray {
                    throw IllegalStateException("transient store fault")
                }
            }
        )
        try {
            store.load()
            fail("expected transient failure")
        } catch (error: IllegalStateException) {
            assertEquals("transient store fault", error.message)
        }
        assertEquals("c3RvcmVkLWJsb2I=", blobs.read())
    }

    @Test
    fun cryptoFailureWipesCorruptBlob() {
        val blobs = InMemoryTokenBlobStore()
        blobs.write("c3RvcmVkLWJsb2I=")
        val store = EncryptedTokenStore(
            blobs,
            object : TokenCipher {
                override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
                override fun decrypt(ciphertext: ByteArray): ByteArray {
                    throw GeneralSecurityException("bad tag")
                }
            }
        )
        assertNull(store.load())
        assertNull(blobs.read())
    }

    @Test
    fun encryptUsesProviderGeneratedIvAndRejectsCallerIvInit() {
        val keyBytes = ByteArray(32) { index -> (index + 1).toByte() }
        val key = SecretKeySpec(keyBytes, "AES")
        val recorder = KeystoreLikeGcmCipher(key)
        val tokenCipher = AesGcmTokenCipher(key) { recorder.cipher }

        val first = tokenCipher.encrypt("hello".toByteArray())
        val second = tokenCipher.encrypt("hello".toByteArray())

        assertTrue(recorder.encryptInitWithoutParams >= 2)
        assertEquals(0, recorder.encryptInitWithCallerIv)
        assertEquals(AesGcmTokenCipher.IV_BYTES, first.copyOfRange(0, AesGcmTokenCipher.IV_BYTES).size)
        assertFalse(
            first.copyOfRange(0, AesGcmTokenCipher.IV_BYTES)
                .contentEquals(second.copyOfRange(0, AesGcmTokenCipher.IV_BYTES))
        )
        assertArrayEquals("hello".toByteArray(), tokenCipher.decrypt(first))

        try {
            recorder.cipher.init(
                Cipher.ENCRYPT_MODE,
                key,
                GCMParameterSpec(AesGcmTokenCipher.TAG_BITS, ByteArray(AesGcmTokenCipher.IV_BYTES))
            )
            fail("caller-supplied IV must be rejected on ENCRYPT_MODE")
        } catch (error: InvalidAlgorithmParameterException) {
            assertTrue(error.message!!.contains("Caller-provided IV not permitted"))
        }
    }

    @Test
    fun softwareEncryptProducesDistinctProviderIvs() {
        val cipher = AesGcmTokenCipher.softwareKey()
        val first = cipher.encrypt("same-bytes".toByteArray())
        val second = cipher.encrypt("same-bytes".toByteArray())
        val iv1 = first.copyOfRange(0, AesGcmTokenCipher.IV_BYTES)
        val iv2 = second.copyOfRange(0, AesGcmTokenCipher.IV_BYTES)
        assertFalse(iv1.contentEquals(iv2))
        assertArrayEquals("same-bytes".toByteArray(), cipher.decrypt(first))
        assertArrayEquals("same-bytes".toByteArray(), cipher.decrypt(second))
        assertNotNull(iv1)
    }

    @Test
    fun inMemoryStoreKeepsTokenOutOfPlaintextPrefsContract() {
        val store: TokenStore = InMemoryTokenStore()
        assertNull(store.load())
        store.save(DeviceToken(fakeToken))
        assertEquals(fakeToken, store.load()?.raw)
        store.clear()
        assertNull(store.load())
        assertFalse(store.toString().contains(fakeToken))
    }
}

/**
 * JVM stand-in for Android Keystore AES-GCM: ENCRYPT_MODE rejects a
 * caller-supplied IV and requires the provider to generate [Cipher.iv].
 */
private class KeystoreLikeGcmCipher(
    private val expectedKey: SecretKey
) {
    private val spi = KeystoreLikeGcmSpi(expectedKey) { encryptInitWithoutParams += 1 }
    val cipher: Cipher = object : Cipher(spi, KeystoreLikeProvider, AesGcmTokenCipher.TRANSFORMATION) {}

    var encryptInitWithoutParams: Int = 0
        private set
    val encryptInitWithCallerIv: Int
        get() = spi.encryptInitWithCallerIv
}

private object KeystoreLikeProvider : Provider("MacroidKeystoreLike", 1.0, "test")

private class KeystoreLikeGcmSpi(
    private val expectedKey: SecretKey,
    private val onEncryptWithoutParams: () -> Unit
) : CipherSpi() {
    private val delegate: Cipher = Cipher.getInstance(AesGcmTokenCipher.TRANSFORMATION)
    var encryptInitWithCallerIv: Int = 0
        private set

    override fun engineSetMode(mode: String?) = Unit

    override fun engineSetPadding(padding: String?) = Unit

    override fun engineGetBlockSize(): Int = delegate.blockSize

    override fun engineGetOutputSize(inputLen: Int): Int = delegate.getOutputSize(inputLen)

    override fun engineGetIV(): ByteArray? = delegate.iv

    override fun engineGetParameters(): AlgorithmParameters? = delegate.parameters

    override fun engineInit(opmode: Int, key: Key?, random: SecureRandom?) {
        require(key === expectedKey || key?.encoded.contentEquals(expectedKey.encoded))
        if (opmode == Cipher.ENCRYPT_MODE) {
            onEncryptWithoutParams()
        }
        delegate.init(opmode, key, random)
    }

    override fun engineInit(
        opmode: Int,
        key: Key?,
        params: AlgorithmParameterSpec?,
        random: SecureRandom?
    ) {
        if (opmode == Cipher.ENCRYPT_MODE) {
            encryptInitWithCallerIv += 1
            throw InvalidAlgorithmParameterException("Caller-provided IV not permitted")
        }
        delegate.init(opmode, key, params, random)
    }

    override fun engineInit(
        opmode: Int,
        key: Key?,
        params: AlgorithmParameters?,
        random: SecureRandom?
    ) {
        if (opmode == Cipher.ENCRYPT_MODE) {
            encryptInitWithCallerIv += 1
            throw InvalidAlgorithmParameterException("Caller-provided IV not permitted")
        }
        delegate.init(opmode, key, params, random)
    }

    override fun engineUpdate(
        input: ByteArray?,
        inputOffset: Int,
        inputLen: Int,
        output: ByteArray?,
        outputOffset: Int
    ): Int = delegate.update(input, inputOffset, inputLen, output, outputOffset)

    override fun engineUpdate(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray =
        delegate.update(input, inputOffset, inputLen)

    override fun engineDoFinal(
        input: ByteArray?,
        inputOffset: Int,
        inputLen: Int,
        output: ByteArray?,
        outputOffset: Int
    ): Int = delegate.doFinal(input, inputOffset, inputLen, output, outputOffset)

    override fun engineDoFinal(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray =
        delegate.doFinal(input, inputOffset, inputLen)
}
