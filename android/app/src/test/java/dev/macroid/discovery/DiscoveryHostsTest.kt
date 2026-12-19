package dev.macroid.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryHostsTest {
    @Test
    fun trimsTrailingDotOnMagicDns() {
        assertEquals("my-mac.tailnet.ts.net", DiscoveryHosts.normalizeHost("my-mac.tailnet.ts.net."))
        assertTrue(DiscoveryHosts.isMagicDns("my-mac.tailnet.ts.net."))
        assertTrue(DiscoveryHosts.isMagicDns("MY-MAC.TAILNET.TS.NET."))
        assertFalse(DiscoveryHosts.requiresTlsOnAndroid("my-mac.tailnet.ts.net."))
    }

    @Test
    fun rejectsNonMagicDnsNames() {
        assertFalse(DiscoveryHosts.isMagicDns("ts.net"))
        assertFalse(DiscoveryHosts.isMagicDns("example.com"))
        assertFalse(DiscoveryHosts.isMagicDns("my-mac.local"))
        assertFalse(DiscoveryHosts.isMagicDns("my-mac.tailnet.ts.net.example.com"))
        assertFalse(DiscoveryHosts.isMagicDns("my-mac..tailnet.ts.net"))
    }

    @Test
    fun acceptsStrictCgnatBounds() {
        assertTrue(DiscoveryHosts.isCgnatIpv4("100.64.0.0"))
        assertTrue(DiscoveryHosts.isCgnatIpv4("100.64.0.10"))
        assertTrue(DiscoveryHosts.isCgnatIpv4("100.127.255.255"))
        assertTrue(DiscoveryHosts.requiresTlsOnAndroid("100.64.0.10"))
        assertFalse(DiscoveryHosts.androidCleartextAllowed("100.64.0.10"))
    }

    @Test
    fun rejectsLooseCgnatAndBadOctets() {
        assertFalse(DiscoveryHosts.isCgnatIpv4("100.63.0.10"))
        assertFalse(DiscoveryHosts.isCgnatIpv4("100.128.0.10"))
        assertFalse(DiscoveryHosts.isCgnatIpv4("100.64.0.999"))
        assertFalse(DiscoveryHosts.isCgnatIpv4("100.64.00.10"))
        assertFalse(DiscoveryHosts.isCgnatIpv4("100.64.0"))
        assertFalse(DiscoveryHosts.isCgnatIpv4("10.0.0.1"))
        assertFalse(DiscoveryHosts.isCgnatIpv4("192.168.1.10"))
    }

    @Test
    fun acceptsValidTailscaleIpv6Ula() {
        assertTrue(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0::1"))
        assertTrue(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0::10"))
        assertTrue(DiscoveryHosts.isTailscaleIpv6Ula("[fd7a:115c:a1e0::1]"))
        assertTrue(DiscoveryHosts.isTailscaleIpv6Ula("FD7A:115C:A1E0:0:0:0:0:1"))
        assertTrue(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0::"))
        assertTrue(DiscoveryHosts.requiresTlsOnAndroid("fd7a:115c:a1e0::1"))
    }

    @Test
    fun rejectsMalformedIpv6EvenWithTailscalePrefix() {
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0:"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0:::1"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0::1::2"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0:zzzz::1"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0:1:2:3:4:5:6:7"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0::1%tun0"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e1::1"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("fd7a:115c:a1e0:gggg::1"))
        assertFalse(DiscoveryHosts.isTailscaleIpv6Ula("::1"))
    }

    @Test
    fun pairingCodeAndPortRules() {
        assertTrue(DiscoveryHosts.isPairingCode("000042"))
        assertTrue(DiscoveryHosts.isPairingCode("482917"))
        assertFalse(DiscoveryHosts.isPairingCode("48291"))
        assertFalse(DiscoveryHosts.isPairingCode("4829177"))
        assertFalse(DiscoveryHosts.isPairingCode("48291a"))
        assertTrue(DiscoveryHosts.isValidPort(17490))
        assertFalse(DiscoveryHosts.isValidPort(0))
        assertFalse(DiscoveryHosts.isValidPort(65536))
    }
}
