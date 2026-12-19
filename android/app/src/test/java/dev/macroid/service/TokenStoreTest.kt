package dev.macroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TokenStoreTest {
    @Test
    fun inMemoryStoreKeepsTokenOutOfPlaintextPrefsContract() {
        val store: TokenStore = InMemoryTokenStore()
        assertNull(store.read())
        store.write("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA")
        assertEquals("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA", store.read())
        store.clear()
        assertNull(store.read())
    }
}
