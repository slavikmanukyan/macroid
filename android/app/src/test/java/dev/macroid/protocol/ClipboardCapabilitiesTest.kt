package dev.macroid.protocol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardCapabilitiesTest {
    @Test
    fun mediaRequiresBothPeers() {
        assertTrue(
            ClipboardCapabilities.imageEnabled(
                DeviceHello.V11_CAPABILITIES,
                DeviceHello.V11_CAPABILITIES,
            )
        )
        assertFalse(
            ClipboardCapabilities.imageEnabled(
                DeviceHello.V11_CAPABILITIES,
                DeviceHello.V1_CAPABILITIES,
            )
        )
        assertFalse(
            ClipboardCapabilities.htmlEnabled(
                DeviceHello.V1_CAPABILITIES,
                DeviceHello.V11_CAPABILITIES,
            )
        )
        assertTrue(
            ClipboardCapabilities.htmlEnabled(
                DeviceHello.V11_CAPABILITIES,
                DeviceHello.V11_CAPABILITIES,
            )
        )
    }
}
