package dev.macroid.service

import dev.macroid.i18n.XmlStringCatalog
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.MacroidUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuntimeCopyTest {
    private val strings = XmlStringCatalog.resolver()

    @Test
    fun resolvesFeedbackAndSkipMessages() {
        assertEquals("Clipboard is empty", RuntimeCopy.skipMessage(strings, SkipReason.EMPTY))
        assertEquals("Clipboard is larger than 1 MiB", RuntimeCopy.skipMessage(strings, SkipReason.TOO_LARGE))
        assertNull(RuntimeCopy.skipMessage(strings, SkipReason.UNCHANGED))
        assertEquals("Pair with a Mac before pushing", RuntimeCopy.pairBeforePush(strings))
        assertEquals("Media transfer cancelled", RuntimeCopy.mediaTransferCancelled(strings))
        assertEquals("Could not reach the paired Mac", RuntimeCopy.peerUnreachable(strings))
        assertEquals(
            "Incoming file notes.txt needs confirmation.",
            RuntimeCopy.incomingFileNeedsConfirmation(strings, "notes.txt")
        )
        assertEquals("Saved photo.png to Downloads", RuntimeCopy.savedToDownloads(strings, "photo.png"))
    }

    @Test
    fun resolvesTailscaleHints() {
        assertEquals(
            "Tailscale does not look connected on this phone. Open Tailscale and confirm both devices are on the same tailnet.",
            RuntimeCopy.tailscaleHint(strings, tailscaleUp = false, ConnectionStatus.UNPAIRED, host = null)
        )
        assertEquals(
            "Tailscale is up, but MagicDNS did not resolve or the Mac did not answer. Confirm Macroid is running on the Mac.",
            RuntimeCopy.tailscaleHint(strings, tailscaleUp = true, ConnectionStatus.UNREACHABLE, host = "my-mac.tailnet.ts.net")
        )
        assertEquals(
            "Keep Tailscale connected. Android cleartext ws:// needs a MagicDNS host such as my-mac.tailnet.ts.net.",
            RuntimeCopy.tailscaleHint(strings, tailscaleUp = true, ConnectionStatus.UNPAIRED, host = null)
        )
        assertEquals(
            "Dialing my-mac.tailnet.ts.net over the tailnet.",
            RuntimeCopy.tailscaleHint(
                strings,
                tailscaleUp = true,
                ConnectionStatus.CONNECTING,
                host = "my-mac.tailnet.ts.net"
            )
        )
        assertEquals(
            "Keep Tailscale connected while Macroid syncs.",
            RuntimeCopy.tailscaleHint(strings, tailscaleUp = true, ConnectionStatus.CONNECTED, host = null)
        )
    }

    @Test
    fun resolvesNotificationStatusText() {
        assertEquals(
            "Sync off",
            RuntimeCopy.notificationStatusText(strings, MacroidUiState(syncEnabled = false))
        )
        assertEquals(
            "Paused",
            RuntimeCopy.notificationStatusText(strings, MacroidUiState(paused = true))
        )
        assertEquals(
            "Connected to Studio Mac · Auto-sync",
            RuntimeCopy.notificationStatusText(
                strings,
                MacroidUiState(
                    connection = ConnectionStatus.CONNECTED,
                    peerName = "Studio Mac",
                    shizukuStatus = ShizukuAutoSyncStatus.ACTIVE
                )
            )
        )
        assertEquals(
            "Waiting for my-mac.tailnet.ts.net",
            RuntimeCopy.notificationStatusText(
                strings,
                MacroidUiState(
                    connection = ConnectionStatus.DISCONNECTED,
                    pairedHost = "my-mac.tailnet.ts.net"
                )
            )
        )
        assertEquals(
            "Not paired",
            RuntimeCopy.notificationStatusText(strings, MacroidUiState())
        )
    }
}
