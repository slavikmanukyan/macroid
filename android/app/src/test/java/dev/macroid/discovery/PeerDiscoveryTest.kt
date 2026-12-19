package dev.macroid.discovery

import org.junit.Assert.assertEquals
import org.junit.Test

class PeerDiscoveryTest {
    @Test
    fun prefersMagicDns() {
        val peer = TailscalePeer(
            hostname = "my-mac",
            dnsName = "my-mac.tailnet.ts.net",
            tailscaleIps = listOf("100.64.0.10"),
            online = true,
            os = "macOS"
        )
        assertEquals("my-mac.tailnet.ts.net", peer.preferredHost)
    }

    @Test
    fun fallsBackToStrictCgnatNotLoosePrefix() {
        val peer = TailscalePeer(
            hostname = "my-mac",
            dnsName = "my-mac.local",
            tailscaleIps = listOf("100.63.0.10", "100.64.0.999", "100.64.0.10"),
            online = true,
            os = "macOS"
        )
        assertEquals("100.64.0.10", peer.preferredHost)
    }
}
