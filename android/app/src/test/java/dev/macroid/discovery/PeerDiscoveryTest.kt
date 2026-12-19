package dev.macroid.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        assertFalse(peer.requiresTlsOnAndroid)
    }

    @Test
    fun trimsTrailingDotBeforeMagicDnsPreference() {
        val peer = TailscalePeer(
            hostname = "my-mac",
            dnsName = "my-mac.tailnet.ts.net.",
            tailscaleIps = listOf("100.64.0.10"),
            online = true,
            os = "macOS"
        )
        assertEquals("my-mac.tailnet.ts.net", peer.preferredHost)
        assertTrue(DiscoveryHosts.isMagicDns(peer.dnsName))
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
        assertTrue(peer.requiresTlsOnAndroid)
    }

    @Test
    fun fallsBackToValidatedIpv6UlaWhenCgnatMissing() {
        val peer = TailscalePeer(
            hostname = "my-mac",
            dnsName = "my-mac.local",
            tailscaleIps = listOf("fd7a:115c:a1e0:not-an-address", "fd7a:115c:a1e0::10"),
            online = true,
            os = "macOS"
        )
        assertEquals("fd7a:115c:a1e0::10", peer.preferredHost)
        assertTrue(peer.requiresTlsOnAndroid)
    }
}
