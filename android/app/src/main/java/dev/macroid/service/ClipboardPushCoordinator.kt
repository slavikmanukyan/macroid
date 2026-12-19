package dev.macroid.service

import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.clipboard.LoopGuard
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardSnapshot
import dev.macroid.protocol.MAX_CLIPBOARD_BYTES

/**
 * Decides whether a clipboard snapshot should be sent to the paired Mac.
 *
 * Focus checks skip unchanged content so a later copy timestamp is not minted
 * for the same bytes. Explicit tile / notification / share pushes still go
 * through [LoopGuard] so a remote-apply echo is not bounced back.
 */
class ClipboardPushCoordinator(
    private val loopGuard: LoopGuard = LoopGuard(),
    private val maxBytes: Int = MAX_CLIPBOARD_BYTES,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    var lastFocusHash: String? = null
        private set

    private var lastExplicitKey: String? = null
    private var lastExplicitAtMs: Long = 0L

    val remoteAppliedHash: String?
        get() = loopGuard.lastRemoteAppliedHash

    fun noteRemoteApply(snapshot: ClipboardSnapshot) {
        loopGuard.noteRemoteApply(snapshot)
        lastFocusHash = snapshot.sha256
    }

    fun evaluateFocus(text: String?, autoSyncOnFocus: Boolean): PushDecision {
        if (text == null) return PushDecision.Skip(SkipReason.EMPTY)
        val snapshot = ClipboardDigest.snapshot(text)
        if (!autoSyncOnFocus) {
            lastFocusHash = snapshot.sha256
            return PushDecision.Skip(SkipReason.AUTO_SYNC_OFF)
        }
        if (snapshot.sha256 == lastFocusHash) {
            return PushDecision.Skip(SkipReason.UNCHANGED)
        }
        lastFocusHash = snapshot.sha256
        return evaluateOutbound(snapshot, ClipboardPushReason.APP_FOCUS, explicit = false)
    }

    /**
     * Background Shizuku watcher. Unchanged hashes are skipped so a later
     * classification callback does not mint a new copy timestamp.
     */
    fun evaluateAutoWatch(text: String?): PushDecision {
        if (text == null) return PushDecision.Skip(SkipReason.EMPTY)
        val snapshot = ClipboardDigest.snapshot(text)
        if (snapshot.sha256 == lastFocusHash) {
            return PushDecision.Skip(SkipReason.UNCHANGED)
        }
        lastFocusHash = snapshot.sha256
        return evaluateOutbound(snapshot, ClipboardPushReason.AUTO_WATCH, explicit = false)
    }

    fun evaluateExplicit(text: String?, reason: ClipboardPushReason): PushDecision {
        if (text == null) return PushDecision.Skip(SkipReason.EMPTY)
        val snapshot = ClipboardDigest.snapshot(text)
        val key = "${snapshot.sha256}:${reason.name}"
        val now = clock()
        if (key == lastExplicitKey && now - lastExplicitAtMs < EXPLICIT_DEDUPE_MS) {
            return PushDecision.Skip(SkipReason.DUPLICATE_TRIGGER)
        }
        lastExplicitKey = key
        lastExplicitAtMs = now
        lastFocusHash = snapshot.sha256
        return evaluateOutbound(snapshot, reason, explicit = true)
    }

    private fun evaluateOutbound(
        snapshot: ClipboardSnapshot,
        reason: ClipboardPushReason,
        explicit: Boolean
    ): PushDecision {
        if (snapshot.byteLength > maxBytes) {
            return PushDecision.Skip(SkipReason.TOO_LARGE)
        }
        if (!explicit && snapshot.text.isEmpty()) {
            return PushDecision.Skip(SkipReason.EMPTY)
        }
        if (!loopGuard.shouldEmitLocalChange(snapshot.sha256)) {
            return PushDecision.Skip(SkipReason.REMOTE_ECHO)
        }
        return PushDecision.Send(snapshot, reason)
    }

    companion object {
        const val EXPLICIT_DEDUPE_MS = 750L
    }
}

sealed class PushDecision {
    data class Send(val snapshot: ClipboardSnapshot, val reason: ClipboardPushReason) : PushDecision()
    data class Skip(val reason: SkipReason) : PushDecision()
}

enum class SkipReason {
    EMPTY,
    UNCHANGED,
    AUTO_SYNC_OFF,
    TOO_LARGE,
    REMOTE_ECHO,
    DUPLICATE_TRIGGER,
    NOT_PAIRED,
    PAUSED,
    SYNC_OFF,
    SENSITIVE
}
