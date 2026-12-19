package dev.macroid.discovery

import dev.macroid.transport.PeerEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PeerStoreTest {
    @Test
    fun savesSelectsAndRemovesPeers() {
        val store = PersistentPeerStore.inMemory()
        val mac = PairedPeer(
            id = "mac-1",
            name = "My Mac",
            host = "my-mac.tailnet.ts.net.",
            port = 17490
        )
        store.save(mac)
        assertEquals("my-mac.tailnet.ts.net", store.get("mac-1")?.host)
        assertFalse(store.get("mac-1")!!.requiresTls)
        assertEquals("mac-1", store.selected()?.id)

        val second = PairedPeer(
            id = "mac-2",
            name = "Lab Mac",
            host = "100.64.0.10",
            port = 17490
        )
        store.save(second)
        assertEquals(2, store.all().size)
        assertTrue(store.select("mac-2"))
        assertEquals("100.64.0.10", store.selected()?.host)
        assertTrue(store.selected()!!.requiresTls)

        store.remove("mac-2")
        assertEquals(1, store.all().size)
        assertEquals("mac-1", store.selected()?.id)
        store.remove("mac-1")
        assertTrue(store.all().isEmpty())
        assertNull(store.selected())
        assertFalse(store.select("missing"))
    }

    @Test
    fun rejectsNonTailscalePeerOnSave() {
        val store = InMemoryPeerStore()
        try {
            store.save(PairedPeer(id = "bad", name = "LAN", host = "192.168.1.10"))
            fail("expected rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun manualHostConfigRoundTrip() {
        val config = StoredManualHostConfig.inMemory()
        assertNull(config.load())
        config.save(PeerEndpoint("my-mac.tailnet.ts.net.", 17490))
        assertEquals(PeerEndpoint("my-mac.tailnet.ts.net", 17490), config.load())
        try {
            config.save(PeerEndpoint("example.com", 17490))
            fail("expected rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
