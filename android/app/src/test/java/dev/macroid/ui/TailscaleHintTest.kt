package dev.macroid.ui

import dev.macroid.service.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleHintTest {
    @Test
    fun showsHintWhenTailscaleIsDown() {
        val hint = TailscaleHint.message(tailscaleUp = false, status = ConnectionStatus.CONNECTED)
        assertEquals(TailscaleHint.TAILSCALE_DOWN, hint)
        assertTrue(TailscaleHint.isVisible(hint))
    }

    @Test
    fun showsHintWhenConnectionIsUnreachable() {
        val hint = TailscaleHint.message(tailscaleUp = true, status = ConnectionStatus.UNREACHABLE)
        assertEquals(TailscaleHint.UNREACHABLE, hint)
        assertTrue(TailscaleHint.isVisible(hint))
    }

    @Test
    fun hidesDialingCopyWhileConnected() {
        val hint = TailscaleHint.message(tailscaleUp = true, status = ConnectionStatus.CONNECTED)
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
            val hint = TailscaleHint.message(tailscaleUp = true, status = status)
            assertEquals(status.name, "", hint)
            assertFalse(TailscaleHint.isVisible(hint))
        }
    }
}
