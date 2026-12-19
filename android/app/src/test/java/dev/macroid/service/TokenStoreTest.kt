package dev.macroid.service

import dev.macroid.transport.AesGcmTokenCipher
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.EncryptedTokenStore
import dev.macroid.transport.InMemoryTokenBlobStore
import dev.macroid.transport.InMemoryTokenStore
import dev.macroid.transport.TokenStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TokenStoreTest {
    @Test
    fun inMemoryStoreKeepsTokenOutOfPlaintextPrefsContract() {
        val store: TokenStore = InMemoryTokenStore()
        assertNull(store.load())
        store.save(DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"))
        assertEquals("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA", store.load()?.raw)
        store.clear()
        assertNull(store.load())
    }

    @Test
    fun encryptedStoreContractHidesPlaintextToken() {
        val blobs = InMemoryTokenBlobStore()
        val store: TokenStore = EncryptedTokenStore(blobs, AesGcmTokenCipher.softwareKey())
        val token = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
        store.save(DeviceToken(token))
        assertEquals(token, store.load()?.raw)
        assertFalse(blobs.read().orEmpty().contains(token))
        store.clear()
        assertNull(store.load())
    }
}
