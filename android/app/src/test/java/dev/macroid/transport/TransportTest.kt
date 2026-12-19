package dev.macroid.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportTest {
    @Test
    fun magicDnsUrls() {
        val endpoint = PeerEndpoint("my-mac.tailnet.ts.net")
        assertEquals("http://my-mac.tailnet.ts.net:17490", endpoint.httpBase)
        assertEquals("ws://my-mac.tailnet.ts.net:17490/v1/ws", endpoint.wsUrl)
        assertEquals("wss://my-mac.tailnet.ts.net:17490/v1/ws", endpoint.wssUrl)
        assertTrue(endpoint.androidCleartextAllowed)
    }

    @Test
    fun ipv6UlaUrlsAreBracketed() {
        val endpoint = PeerEndpoint("fd7a:115c:a1e0::1")
        assertEquals("http://[fd7a:115c:a1e0::1]:17490", endpoint.httpBase)
        assertEquals("ws://[fd7a:115c:a1e0::1]:17490/v1/ws", endpoint.wsUrl)
        assertEquals("wss://[fd7a:115c:a1e0::1]:17490/v1/ws", endpoint.wssUrl)
        assertFalse(endpoint.androidCleartextAllowed)
    }

    @Test
    fun alreadyBracketedIpv6IsNotDoubleWrapped() {
        val endpoint = PeerEndpoint("[fd7a:115c:a1e0::1]")
        assertEquals("ws://[fd7a:115c:a1e0::1]:17490/v1/ws", endpoint.wsUrl)
    }

    @Test
    fun cgnatLiteralIsProtocolHostButNotAndroidCleartext() {
        val endpoint = PeerEndpoint("100.64.0.10")
        assertTrue(endpoint.isTailscaleHost)
        assertFalse(endpoint.androidCleartextAllowed)
        assertFalse(PeerEndpoint("100.64.0.999").isTailscaleHost)
        assertFalse(PeerEndpoint("100.63.0.10").isTailscaleHost)
    }

    @Test
    fun deviceTokenRedactsRawSecret() {
        val raw = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
        val token = DeviceToken(raw)
        assertEquals("DeviceToken(***)", token.toString())
        assertFalse(token.toString().contains(raw))
        assertFalse(token.toString().contains("macroid_"))
        assertEquals("Bearer $raw", token.authorizationHeader)
    }
}
