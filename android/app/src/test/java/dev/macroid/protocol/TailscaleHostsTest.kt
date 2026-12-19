package dev.macroid.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleHostsTest {
    @Test
    fun acceptsCgnatRange() {
        assertTrue(TailscaleHosts.isCgnatIpv4("100.64.0.10"))
        assertTrue(TailscaleHosts.isCgnatIpv4("100.127.255.255"))
        assertTrue(TailscaleHosts.isCgnatIpv4("100.64.0.0"))
    }

    @Test
    fun rejectsLoosePrefixAndBadOctets() {
        assertFalse(TailscaleHosts.isCgnatIpv4("100.63.0.10"))
        assertFalse(TailscaleHosts.isCgnatIpv4("100.128.0.10"))
        assertFalse(TailscaleHosts.isCgnatIpv4("100.64.0.999"))
        assertFalse(TailscaleHosts.isCgnatIpv4("100.64.0"))
        assertFalse(TailscaleHosts.isCgnatIpv4("10.0.0.1"))
        assertFalse(TailscaleHosts.isCgnatIpv4("100.64.00.10"))
    }

    @Test
    fun bracketsIpv6UlaHosts() {
        assertEquals("[fd7a:115c:a1e0::1]", TailscaleHosts.urlHost("fd7a:115c:a1e0::1"))
        assertEquals("[fd7a:115c:a1e0::1]", TailscaleHosts.urlHost("[fd7a:115c:a1e0::1]"))
        assertEquals("my-mac.tailnet.ts.net", TailscaleHosts.urlHost("my-mac.tailnet.ts.net"))
    }

    @Test
    fun androidCleartextRequiresMagicDns() {
        assertTrue(TailscaleHosts.androidCleartextAllowed("my-mac.tailnet.ts.net"))
        assertFalse(TailscaleHosts.androidCleartextAllowed("100.64.0.10"))
        assertFalse(TailscaleHosts.androidCleartextAllowed("fd7a:115c:a1e0::1"))
    }
}
