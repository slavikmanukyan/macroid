package dev.macroid.service

import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostClipboardCopyTest {
    @Test
    fun copyHostRecordsDigestAndSuppressesEcho() {
        val coordinator = ClipboardPushCoordinator()
        var written: ClipboardSnapshot? = null
        val host = "my-mac.tailnet.ts.net"

        val copied = HostClipboardCopy.copy(
            host = host,
            write = { written = it },
            coordinator = coordinator
        )

        assertTrue(copied)
        assertEquals(host, written?.text)
        assertEquals(ClipboardDigest.snapshot(host).sha256, written?.sha256)
        assertEquals(ClipboardDigest.snapshot(host).sha256, coordinator.remoteAppliedHash)
        assertEquals(
            PushDecision.Skip(SkipReason.UNCHANGED),
            coordinator.evaluateFocus(host, autoSyncOnFocus = true)
        )
        assertEquals(
            PushDecision.Skip(SkipReason.UNCHANGED),
            coordinator.evaluateAutoWatch(host)
        )
        assertEquals(
            PushDecision.Skip(SkipReason.REMOTE_ECHO),
            coordinator.evaluateExplicit(host, ClipboardPushReason.QUICK_SETTINGS_TILE)
        )
    }

    @Test
    fun blankHostIsIgnored() {
        val coordinator = ClipboardPushCoordinator()
        var writes = 0

        assertFalse(
            HostClipboardCopy.copy(
                host = "   ",
                write = { writes += 1 },
                coordinator = coordinator
            )
        )
        assertFalse(
            HostClipboardCopy.copy(
                host = null,
                write = { writes += 1 },
                coordinator = coordinator
            )
        )
        assertEquals(0, writes)
        assertNull(coordinator.remoteAppliedHash)
    }
}
