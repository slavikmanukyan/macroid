package dev.macroid.shizuku

import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.MAX_CLIPBOARD_BYTES
import dev.macroid.service.ClipboardPushCoordinator
import dev.macroid.service.PushDecision
import dev.macroid.service.SkipReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardAutoSyncPolicyTest {
    @Test
    fun forwardsOrdinaryTextThroughAutoWatch() {
        val policy = ClipboardAutoSyncPolicy(ClipboardPushCoordinator())
        val decision = policy.evaluate(AutoSyncClip("hello", sensitive = false))
        assertTrue(decision is PushDecision.Send)
        val send = decision as PushDecision.Send
        assertEquals("hello", send.snapshot.text)
        assertEquals(ClipboardPushReason.AUTO_WATCH, send.reason)
        assertEquals(ClipboardDigest.snapshot("hello").sha256, send.snapshot.sha256)
    }

    @Test
    fun sensitiveClipsAreSkippedUnlessOptedIn() {
        var syncSensitive = false
        val policy = ClipboardAutoSyncPolicy(
            coordinator = ClipboardPushCoordinator(),
            syncSensitive = { syncSensitive },
        )
        val blocked = policy.evaluate(AutoSyncClip("otp-code", sensitive = true))
        assertEquals(PushDecision.Skip(SkipReason.SENSITIVE), blocked)

        syncSensitive = true
        val allowed = policy.evaluate(AutoSyncClip("otp-code", sensitive = true))
        assertTrue(allowed is PushDecision.Send)
    }

    @Test
    fun remoteEchoIsSuppressedUntilADistinctLocalCopy() {
        val coordinator = ClipboardPushCoordinator()
        val policy = ClipboardAutoSyncPolicy(coordinator)
        coordinator.noteRemoteApply(ClipboardDigest.snapshot("from-mac"))
        val echo = policy.evaluate(AutoSyncClip("from-mac", sensitive = false))
        assertTrue(echo is PushDecision.Skip)
        val echoReason = (echo as PushDecision.Skip).reason
        assertTrue(echoReason == SkipReason.UNCHANGED || echoReason == SkipReason.REMOTE_ECHO)

        val local = policy.evaluate(AutoSyncClip("typed-on-phone", sensitive = false))
        assertTrue(local is PushDecision.Send)
    }

    @Test
    fun oversizedUtf8PayloadIsRejected() {
        val policy = ClipboardAutoSyncPolicy(
            coordinator = ClipboardPushCoordinator(),
            maxBytes = MAX_CLIPBOARD_BYTES,
        )
        val tooLarge = "a".repeat(MAX_CLIPBOARD_BYTES + 1)
        val decision = policy.evaluate(AutoSyncClip(tooLarge, sensitive = false))
        assertEquals(PushDecision.Skip(SkipReason.TOO_LARGE), decision)
        assertEquals(1_048_576, MAX_CLIPBOARD_BYTES)
    }

    @Test
    fun emptyAndUnchangedClipsAreSkipped() {
        val policy = ClipboardAutoSyncPolicy(ClipboardPushCoordinator())
        assertEquals(
            PushDecision.Skip(SkipReason.EMPTY),
            policy.evaluate(AutoSyncClip(null, sensitive = false, itemCount = 0)),
        )
        assertTrue(policy.evaluate(AutoSyncClip("same", sensitive = false)) is PushDecision.Send)
        assertEquals(
            PushDecision.Skip(SkipReason.UNCHANGED),
            policy.evaluate(AutoSyncClip("same", sensitive = false)),
        )
    }

    @Test
    fun utf8ByteLengthIsUsedForTheSizeCap() {
        val policy = ClipboardAutoSyncPolicy(
            coordinator = ClipboardPushCoordinator(maxBytes = 8),
            maxBytes = 8,
        )
        // "café ☕" is 9 UTF-8 bytes.
        val decision = policy.evaluate(AutoSyncClip("café ☕", sensitive = false))
        assertEquals(PushDecision.Skip(SkipReason.TOO_LARGE), decision)
        assertEquals(9, "café ☕".toByteArray(Charsets.UTF_8).size)
    }
}
