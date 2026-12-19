package dev.macroid.ui

import dev.macroid.i18n.XmlStringCatalog
import dev.macroid.service.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleHintTest {
    private val strings = XmlStringCatalog.resolver()

    @Test
    fun showsHintWhenTailscaleIsDown() {
        val hint = TailscaleHint.message(strings, tailscaleUp = false, status = ConnectionStatus.CONNECTED)
        assertEquals(
            "Tailscale does not look connected on this phone. Open Tailscale and confirm both devices are on the same tailnet.",
            hint
        )
        assertTrue(TailscaleHint.isVisible(hint))
    }

    @Test
    fun showsHintWhenConnectionIsUnreachable() {
        val hint = TailscaleHint.message(strings, tailscaleUp = true, status = ConnectionStatus.UNREACHABLE)
        assertEquals(
            "Tailscale is up, but MagicDNS did not resolve or the Mac did not answer. Confirm Macroid is running on the Mac.",
            hint
        )
        assertTrue(TailscaleHint.isVisible(hint))
    }

    @Test
    fun hidesDialingCopyWhileConnected() {
        val hint = TailscaleHint.message(strings, tailscaleUp = true, status = ConnectionStatus.CONNECTED)
        assertEquals("", hint)
        assertFalse(TailscaleHint.isVisible(hint))
        assertFalse(hint.contains("Dialing"))
    }

    @Test
    fun hidesHintForConnectingPausedAndUnpairedWhenTailscaleIsUp() {
        listOf(
            ConnectionStatus.CONNECTING,
            ConnectionStatus.PAUSED,
            ConnectionStatus.DISCONNECTED,
            ConnectionStatus.UNPAIRED,
        ).forEach { status ->
            val hint = TailscaleHint.message(strings, tailscaleUp = true, status = status)
            assertEquals(status.name, "", hint)
            assertFalse(TailscaleHint.isVisible(hint))
        }
    }
}
