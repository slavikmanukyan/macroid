package dev.macroid.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
