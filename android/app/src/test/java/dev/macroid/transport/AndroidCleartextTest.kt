package dev.macroid.transport

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AndroidCleartextTest {
    @Test
    fun magicDnsCleartextIsAllowed() {
        AndroidCleartext.requireAllowed("http://my-mac.tailnet.ts.net:17490/v1/health")
        AndroidCleartext.requireAllowed("ws://my-mac.tailnet.ts.net:17490/v1/ws")
        AndroidCleartext.requireEndpoint(PeerEndpoint("my-mac.tailnet.ts.net"), "http")
        AndroidCleartext.requireEndpoint(PeerEndpoint("my-mac.tailnet.ts.net"), "ws")
    }

    @Test
    fun cgnatCleartextIsRejectedWithTypedError() {
        val endpoint = PeerEndpoint("100.64.0.10")
        assertFalse(endpoint.androidCleartextAllowed)
        try {
            AndroidCleartext.requireEndpoint(endpoint, "http")
            fail("expected CleartextNotAllowed")
        } catch (error: TransportException.CleartextNotAllowed) {
            assertEquals("100.64.0.10", error.host)
            assertEquals("http", error.scheme)
            assertTrue(error.message!!.contains("MagicDNS"))
            assertTrue(error.message!!.contains("*.ts.net"))
            assertTrue(error.message!!.contains("wss://"))
            assertFalse(error.message!!.contains("CLEARTEXT communication not permitted"))
        }
        try {
            AndroidCleartext.requireAllowed("ws://100.64.0.10:17490/v1/ws")
            fail("expected CleartextNotAllowed")
        } catch (error: TransportException.CleartextNotAllowed) {
            assertEquals("100.64.0.10", error.host)
            assertEquals("ws", error.scheme)
        }
    }

    @Test
    fun ipv6UlaCleartextIsRejectedAndUrlsStayBracketed() {
        val endpoint = PeerEndpoint("fd7a:115c:a1e0::1")
        assertEquals("http://[fd7a:115c:a1e0::1]:17490", endpoint.httpBase)
        assertEquals("ws://[fd7a:115c:a1e0::1]:17490/v1/ws", endpoint.wsUrl)
        assertFalse(endpoint.androidCleartextAllowed)
        try {
            AndroidCleartext.requireAllowed(endpoint.httpBase + "/v1/health")
            fail("expected CleartextNotAllowed")
        } catch (error: TransportException.CleartextNotAllowed) {
            assertEquals("fd7a:115c:a1e0::1", error.host)
        }
        try {
            AndroidCleartext.requireEndpoint(endpoint, "ws")
            fail("expected CleartextNotAllowed")
        } catch (error: TransportException.CleartextNotAllowed) {
            assertEquals("ws", error.scheme)
            assertTrue(error.message!!.contains("MagicDNS"))
        }
    }

    @Test
    fun tlsIsAllowedForNonMagicDnsTailscaleHosts() {
        AndroidCleartext.requireAllowed("https://100.64.0.10:17490/v1/health")
        AndroidCleartext.requireAllowed("wss://[fd7a:115c:a1e0::1]:17490/v1/ws")
        AndroidCleartext.requireEndpoint(PeerEndpoint("100.64.0.10"), "wss")
    }

    @Test
    fun tlsRejectsNonTailscaleHosts() {
        try {
            AndroidCleartext.requireAllowed("https://example.com:17490/v1/health")
            fail("expected NotTailscaleHost")
        } catch (error: TransportException.NotTailscaleHost) {
            assertEquals("example.com", error.host)
        }
        try {
            AndroidCleartext.requireAllowed("wss://example.com:17490/v1/ws")
            fail("expected NotTailscaleHost")
        } catch (error: TransportException.NotTailscaleHost) {
            assertEquals("example.com", error.host)
        }
        try {
            AndroidCleartext.requireEndpoint(PeerEndpoint("example.com"), "wss")
            fail("expected NotTailscaleHost")
        } catch (error: TransportException.NotTailscaleHost) {
            assertEquals("example.com", error.host)
        }
    }

    @Test
    fun pairingClientRejectsCgnatBeforeOpeningASocket() = runBlocking {
        val store = InMemoryTokenStore()
        val client = OkHttpPairingClient(store)
        try {
            client.health(PeerEndpoint("100.64.0.10"))
            fail("expected CleartextNotAllowed")
        } catch (error: TransportException.CleartextNotAllowed) {
            assertEquals("100.64.0.10", error.host)
            assertTrue(error.message!!.contains("MagicDNS"))
        }
    }

    @Test
    fun socketClientRejectsIpv6CleartextBeforeOpeningASocket() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = OkHttpMacroidSocketClient(
            router = dev.macroid.protocol.MessageRouter(),
            localDeviceId = LOCAL_DEVICE_ID,
            connector = connector
        )
        try {
            client.connect(PeerEndpoint("fd7a:115c:a1e0::1"), DeviceToken(FAKE_TOKEN))
            fail("expected CleartextNotAllowed")
        } catch (error: TransportException.CleartextNotAllowed) {
            assertEquals("fd7a:115c:a1e0::1", error.host)
            assertEquals(0, connector.openCount.get())
        }
        client.disconnect()
    }

    @Test
    fun queryStringTokenIsRejected() {
        try {
            AndroidCleartext.rejectQueryToken(
                "ws://my-mac.tailnet.ts.net:17490/v1/ws?access_token=$FAKE_TOKEN"
            )
            fail("expected QueryTokenForbidden")
        } catch (error: TransportException.QueryTokenForbidden) {
            assertFalse(error.message!!.contains(FAKE_TOKEN))
        }
    }
}
