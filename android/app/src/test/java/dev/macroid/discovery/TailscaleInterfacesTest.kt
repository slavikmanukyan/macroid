package dev.macroid.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleInterfacesTest {
    @Test
    fun detectsCgnatAndUlaAddresses() {
        val status = TailscaleInterfaces.fromAddresses(
            listOf("192.168.1.10", "100.64.0.10", "fd7a:115c:a1e0::1", "100.63.0.10")
        )
        assertTrue(status.active)
        assertEquals(listOf("100.64.0.10"), status.ipv4)
        assertEquals(listOf("fd7a:115c:a1e0::1"), status.ipv6)
    }

    @Test
    fun inactiveWithoutTailscaleAddresses() {
        val status = TailscaleInterfaces.fromAddresses(listOf("127.0.0.1", "10.0.0.2", "fd7a:115c:a1e0:"))
        assertFalse(status.active)
        assertTrue(status.ipv4.isEmpty())
        assertTrue(status.ipv6.isEmpty())
    }

    @Test
    fun localDetectDoesNotThrow() {
        val status = TailscaleInterfaces.detectLocal()
        if (!status.active) {
            assertTrue(status.ipv4.isEmpty())
            assertTrue(status.ipv6.isEmpty())
        }
    }
}
