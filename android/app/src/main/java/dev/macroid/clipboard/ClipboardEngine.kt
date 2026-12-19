package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardAck
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardLwwDecision
import dev.macroid.protocol.ClipboardSnapshot
import dev.macroid.protocol.ClipboardStamp
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.MAX_CLIPBOARD_BYTES
import java.time.Instant

data class ClipboardOutbound(
    val update: ClipboardUpdate,
    val stamp: ClipboardStamp,
    val reason: ClipboardPushReason,
)

/**
 * Android clipboard watcher, writer, LWW stamp store, and push trigger.
 *
 * Loop prevention follows PROTOCOL.md §6.2: only [LoopGuard.lastRemoteAppliedHash]
 * suppresses an echo. Unchanged clipboard content observed again (for example
 * [ClipboardPushReason.APP_FOCUS] on resume) is not re-stamped.
 */
class ClipboardEngine(
    private val clipboard: ClipboardAccess,
    private val localDeviceId: String,
    private val clock: () -> Instant = Instant::now,
    private val maxClipboardBytes: Int = MAX_CLIPBOARD_BYTES,
    var syncSensitive: Boolean = false,
) : ClipboardSyncing, ClipboardPushTrigger {

    override var onLocalChange: ((ClipboardSnapshot) -> Unit)? = null
    var onOutbound: ((ClipboardOutbound) -> Unit)? = null

    override var excludedOriginPackages: Set<String> = ClipboardExclusions.passwordManagers

    private val loopGuard = LoopGuard()
    val lastRemoteAppliedHash: String?
        get() = loopGuard.lastRemoteAppliedHash

    var currentStamp: ClipboardStamp? = null
        private set

    var lastObservedHash: String? = null
        private set

    var lastOutbound: ClipboardOutbound? = null
        private set

    private val changeListener: () -> Unit = {
        evaluateLocalPush(ClipboardPushReason.AUTO_WATCH)
    }
    private var watching = false
    private var emittedOnLastPush = false

    /** True when the most recent local push minted a new outbound update. */
    val lastPushEmitted: Boolean
        get() = emittedOnLastPush

    @Synchronized
    override fun start() {
        if (watching) return
        watching = true
        clipboard.addChangeListener(changeListener)
    }

    @Synchronized
    override fun stop() {
        if (!watching) return
        watching = false
        clipboard.removeChangeListener(changeListener)
    }

    /**
     * Shared entry for Quick Settings, notification action, share sheet, and
     * app-focus / resume. Loop-guard, sensitive skip, no-restamp, and the
     * 1 MiB cap all live here so callers do not duplicate them.
     */
    @Synchronized
    override fun requestPush(reason: ClipboardPushReason) {
        emittedOnLastPush = false
        evaluateLocalPush(reason)
    }

    /**
     * Same policy as [requestPush], returning whether a new outbound update
     * was minted. Used by [ClipboardPushBus] so resume captures do not restamp.
     */
    @Synchronized
    fun tryRequestPush(reason: ClipboardPushReason): Boolean {
        requestPush(reason)
        return emittedOnLastPush
    }

    /**
     * Used when a caller already captured text (share sheet or the existing
     * [ClipboardPushBus] snapshot publish from app focus).
     */
    @Synchronized
    fun acceptCapturedText(
        text: String,
        reason: ClipboardPushReason,
        sensitive: Boolean = false,
        originPackage: String? = null,
    ) {
        tryAcceptCapturedText(text, reason, sensitive, originPackage)
    }

    @Synchronized
    fun tryAcceptCapturedText(
        text: String,
        reason: ClipboardPushReason,
        sensitive: Boolean = false,
        originPackage: String? = null,
    ): Boolean {
        emittedOnLastPush = false
        val live = runCatching { clipboard.read() }.getOrNull()
        // Share sheet and Shizuku AUTO_WATCH already captured the clip. Background
        // ClipboardManager reads are empty on Android 10+, so they must not veto
        // that captured text.
        val trustCaptured = reason == ClipboardPushReason.SHARE_SHEET ||
            reason == ClipboardPushReason.AUTO_WATCH
        if (!trustCaptured) {
            if (live != null && live.itemCount <= 0) return false
            if (live != null && live.sensitive && !syncSensitive) return false
        }
        emitLocalText(
            text = text,
            reason = reason,
            sensitive = sensitive || (
                !trustCaptured && live?.sensitive == true
            ),
            originPackage = originPackage ?: live?.originPackage,
        )
        return emittedOnLastPush
    }

    /**
     * Verifies inbound digest/length, writes the system clipboard, and records
     * [LoopGuard.lastRemoteAppliedHash] before the watcher can observe the write.
     */
    @Synchronized
    override fun write(snapshot: ClipboardSnapshot) {
        writeVerified(snapshot)
    }

    @Synchronized
    fun applyInbound(
        messageId: String,
        timestamp: String,
        sourceDeviceId: String,
        update: ClipboardUpdate,
    ): ClipboardAck {
        fun rejected(reason: String) = ClipboardAck(
            messageId = messageId,
            status = STATUS_REJECTED,
            reason = reason,
        )

        if (update.mimeType != MIME_TEXT_PLAIN) return rejected(REASON_UNSUPPORTED_MIME)

        val expected = ClipboardDigest.snapshot(update.text)
        if (expected.sha256 != update.sha256 || expected.byteLength != update.byteLength) {
            return rejected(REASON_HASH_MISMATCH)
        }
        if (update.byteLength > maxClipboardBytes || expected.byteLength > maxClipboardBytes) {
            return rejected(REASON_TOO_LARGE)
        }
        if (update.sensitive == true && !syncSensitive) {
            return rejected(REASON_SENSITIVE_BLOCKED)
        }
        if (ClipboardTimestamps.parseOrNull(timestamp) == null) {
            return rejected(REASON_INVALID_TIMESTAMP)
        }

        val incoming = ClipboardStamp(
            timestamp = timestamp,
            sourceDeviceId = sourceDeviceId,
            sha256 = update.sha256,
        )

        val localHash = currentLocalHash()
        if (localHash != null && localHash == update.sha256) {
            return ClipboardAck(messageId = messageId, status = STATUS_DUPLICATE)
        }

        val decision = ClipboardTimestamps.decideOrMalformed(incoming, currentStamp)
            ?: return rejected(REASON_INVALID_TIMESTAMP)

        return when (decision) {
            ClipboardLwwDecision.DUPLICATE ->
                ClipboardAck(messageId = messageId, status = STATUS_DUPLICATE)
            ClipboardLwwDecision.STALE -> rejected(REASON_STALE)
            ClipboardLwwDecision.APPLY -> {
                if (!writeVerified(
                        ClipboardSnapshot(update.text, update.sha256, update.byteLength),
                        sensitive = update.sensitive == true,
                    )
                ) {
                    rejected(REASON_HASH_MISMATCH)
                } else {
                    currentStamp = incoming
                    ClipboardAck(messageId = messageId, status = STATUS_APPLIED)
                }
            }
        }
    }

    /**
     * Current clipboard for `clipboard.request`. Replies keep the original
     * local-copy timestamp when the hash still matches [currentStamp].
     */
    @Synchronized
    fun snapshotForRequest(): ClipboardOutbound? {
        val state = clipboard.read()
        if (!state.hasPrimaryItem) return null
        if (state.sensitive && !syncSensitive) return null
        val text = state.text ?: return null
        val snapshot = ClipboardDigest.snapshot(text)
        if (snapshot.byteLength > maxClipboardBytes) return null
        val stamp = currentStamp?.takeIf { it.sha256 == snapshot.sha256 }
            ?: ClipboardStamp(
                timestamp = ClipboardTimestamps.formatUtc(clock()),
                sourceDeviceId = localDeviceId,
                sha256 = snapshot.sha256,
            )
        val update = ClipboardUpdate(
            text = snapshot.text,
            sha256 = snapshot.sha256,
            byteLength = snapshot.byteLength,
            originApp = state.originPackage,
            sensitive = if (state.sensitive) true else null,
        )
        return ClipboardOutbound(update, stamp, ClipboardPushReason.APP_FOCUS)
    }

    private fun evaluateLocalPush(reason: ClipboardPushReason) {
        val state = clipboard.read()
        if (state.itemCount <= 0) return
        if (state.sensitive && !syncSensitive) return
        val text = state.text ?: return
        emitLocalText(
            text = text,
            reason = reason,
            sensitive = state.sensitive,
            originPackage = state.originPackage,
        )
    }

    private fun emitLocalText(
        text: String,
        reason: ClipboardPushReason,
        sensitive: Boolean,
        originPackage: String?,
    ) {
        if (sensitive && !syncSensitive) return
        if (originPackage != null && originPackage in excludedOriginPackages) return

        val snapshot = ClipboardDigest.snapshot(text)
        if (snapshot.byteLength > maxClipboardBytes) {
            lastObservedHash = snapshot.sha256
            return
        }

        // Resume / repeated focus must not mint a fresh LWW timestamp.
        if (snapshot.sha256 == lastObservedHash) return

        if (!loopGuard.shouldEmitLocalChange(snapshot.sha256)) {
            lastObservedHash = snapshot.sha256
            return
        }

        lastObservedHash = snapshot.sha256
        val stamp = ClipboardStamp(
            timestamp = ClipboardTimestamps.formatUtc(clock()),
            sourceDeviceId = localDeviceId,
            sha256 = snapshot.sha256,
        )
        currentStamp = stamp
        val update = ClipboardUpdate(
            text = snapshot.text,
            sha256 = snapshot.sha256,
            byteLength = snapshot.byteLength,
            originApp = originPackage,
            sensitive = if (sensitive) true else null,
        )
        emittedOnLastPush = true
        val outbound = ClipboardOutbound(update, stamp, reason)
        lastOutbound = outbound
        onLocalChange?.invoke(snapshot)
        onOutbound?.invoke(outbound)
    }

    private fun writeVerified(snapshot: ClipboardSnapshot, sensitive: Boolean = false): Boolean {
        val expected = ClipboardDigest.snapshot(snapshot.text)
        if (expected.sha256 != snapshot.sha256) return false
        if (expected.byteLength != snapshot.byteLength) return false
        if (snapshot.byteLength > maxClipboardBytes) return false
        loopGuard.noteRemoteApply(snapshot)
        lastObservedHash = snapshot.sha256
        clipboard.writeText(snapshot.text, sensitive = sensitive)
        return true
    }

    private fun currentLocalHash(): String? {
        val state = runCatching { clipboard.read() }.getOrNull()
        if (state == null || state.itemCount <= 0 || state.sensitive) {
            return lastObservedHash ?: currentStamp?.sha256
        }
        val text = state.text ?: return lastObservedHash ?: currentStamp?.sha256
        return ClipboardDigest.sha256(text)
    }

    companion object {
        const val MIME_TEXT_PLAIN = "text/plain"
        const val STATUS_APPLIED = "applied"
        const val STATUS_DUPLICATE = "duplicate"
        const val STATUS_REJECTED = "rejected"
        const val REASON_HASH_MISMATCH = "hash_mismatch"
        const val REASON_TOO_LARGE = "too_large"
        const val REASON_UNSUPPORTED_MIME = "unsupported_mime"
        const val REASON_SENSITIVE_BLOCKED = "sensitive_blocked"
        const val REASON_STALE = "stale"
        const val REASON_INVALID_TIMESTAMP = "invalid_timestamp"
    }
}
