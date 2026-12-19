package dev.macroid.discovery

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleStatusParserTest {
    private val parser = TailscaleStatusParser()

    @Test
    fun trimsDnsNameTrailingDotAndPrefersMagicDns() {
        val peers = parser.parsePeers(STATUS_JSON)
        assertEquals(1, peers.size)
        val peer = peers.single()
        assertEquals("my-mac.tailnet.ts.net", peer.dnsName)
        assertEquals("my-mac.tailnet.ts.net", peer.preferredHost)
        assertEquals(listOf("100.64.0.10", "fd7a:115c:a1e0::10"), peer.tailscaleIps)
        assertTrue(peer.online)
    }

    @Test
    fun dropsMalformedAddressesFromStatus() {
        val peers = parser.parsePeers(STATUS_WITH_BAD_IPS)
        assertEquals(listOf("100.64.0.10"), peers.single().tailscaleIps)
    }

    @Test
    fun androidDiscoveryUsesStatusThenManualFallback() = runBlocking {
        val store = PersistentPeerStore.inMemory()
        val manual = StoredManualHostConfig.inMemory()
        manual.save(dev.macroid.transport.PeerEndpoint("my-mac.tailnet.ts.net", 17490))

        val fromStatus = AndroidPeerDiscovery(
            store = store,
            manual = manual,
            statusJson = { STATUS_JSON },
            linkStatus = { TailscaleLinkStatus(active = true, ipv4 = listOf("100.64.0.10")) }
        )
        assertTrue(fromStatus.isTailscaleActive())
        assertEquals("my-mac.tailnet.ts.net", fromStatus.peers().single().preferredHost)

        val fallback = AndroidPeerDiscovery(
            store = store,
            manual = manual,
            statusJson = { null },
            linkStatus = { TailscaleLinkStatus(active = false) }
        )
        assertEquals("my-mac.tailnet.ts.net", fallback.peers().single().preferredHost)
    }

    companion object {
        private val STATUS_JSON = """
            {
              "Self": {
                "HostName": "my-phone",
                "DNSName": "my-phone.tailnet.ts.net.",
                "TailscaleIPs": ["100.64.0.10"],
                "Online": true,
                "OS": "android"
              },
              "Peer": {
                "nodekey:example": {
                  "HostName": "my-mac",
                  "DNSName": "my-mac.tailnet.ts.net.",
                  "TailscaleIPs": ["100.64.0.10", "fd7a:115c:a1e0::10"],
                  "Online": true,
                  "OS": "macOS"
                }
              }
            }
        """.trimIndent()

        private val STATUS_WITH_BAD_IPS = """
            {
              "Peer": {
                "nodekey:example": {
                  "HostName": "my-mac",
                  "DNSName": "my-mac.local",
                  "TailscaleIPs": ["100.63.0.10", "100.64.0.999", "fd7a:115c:a1e0:", "100.64.0.10"],
                  "Online": true
                }
              }
            }
        """.trimIndent()
    }
}
