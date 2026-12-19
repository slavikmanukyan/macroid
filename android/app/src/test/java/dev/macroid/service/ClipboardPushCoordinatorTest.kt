package dev.macroid.service

import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.protocol.ClipboardDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPushCoordinatorTest {
    @Test
    fun focusPushSendsChangedClipboardOnce() {
        val coordinator = ClipboardPushCoordinator()
        val first = coordinator.evaluateFocus("hello", autoSyncOnFocus = true)
        assertTrue(first is PushDecision.Send)
        val again = coordinator.evaluateFocus("hello", autoSyncOnFocus = true)
        assertEquals(PushDecision.Skip(SkipReason.UNCHANGED), again)
    }

    @Test
    fun focusDoesNotRestampWhenAutoSyncOff() {
        val coordinator = ClipboardPushCoordinator()
        val decision = coordinator.evaluateFocus("hello", autoSyncOnFocus = false)
        assertEquals(PushDecision.Skip(SkipReason.AUTO_SYNC_OFF), decision)
        val later = coordinator.evaluateFocus("hello", autoSyncOnFocus = true)
        assertEquals(PushDecision.Skip(SkipReason.UNCHANGED), later)
    }

    @Test
    fun remoteEchoIsSuppressedUntilDistinctLocalCopy() {
        val coordinator = ClipboardPushCoordinator()
        coordinator.noteRemoteApply(ClipboardDigest.snapshot("from-mac"))
        val echo = coordinator.evaluateExplicit("from-mac", ClipboardPushReason.NOTIFICATION_ACTION)
        assertEquals(PushDecision.Skip(SkipReason.REMOTE_ECHO), echo)
        val local = coordinator.evaluateExplicit("typed-on-phone", ClipboardPushReason.QUICK_SETTINGS_TILE)
        assertTrue(local is PushDecision.Send)
    }

    @Test
    fun explicitPushDedupesRapidDuplicateTriggers() {
        var now = 1_000L
        val coordinator = ClipboardPushCoordinator(clock = { now })
        val first = coordinator.evaluateExplicit("shared", ClipboardPushReason.SHARE_SHEET)
        assertTrue(first is PushDecision.Send)
        now += 100
        val duplicate = coordinator.evaluateExplicit("shared", ClipboardPushReason.SHARE_SHEET)
        assertEquals(PushDecision.Skip(SkipReason.DUPLICATE_TRIGGER), duplicate)
    }

    @Test
    fun oversizedClipboardIsSkipped() {
        val coordinator = ClipboardPushCoordinator(maxBytes = 4)
        val decision = coordinator.evaluateExplicit("hello", ClipboardPushReason.APP_FOCUS)
        assertEquals(PushDecision.Skip(SkipReason.TOO_LARGE), decision)
    }
}
