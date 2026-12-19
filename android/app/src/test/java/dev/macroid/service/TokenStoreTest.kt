package dev.macroid.service

import dev.macroid.transport.DeviceToken
import dev.macroid.transport.InMemoryTokenStore
import dev.macroid.transport.TokenStore
import org.junit.Assert.assertEquals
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
}
