package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardAck
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardLwwDecision
import dev.macroid.protocol.ClipboardSnapshot
import dev.macroid.protocol.ClipboardStamp
import dev.macroid.protocol.ClipboardImage
import dev.macroid.protocol.ClipboardImageAssembler
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.MAX_CLIPBOARD_BYTES
import dev.macroid.protocol.MAX_CLIPBOARD_HTML_BYTES
import dev.macroid.protocol.MAX_CLIPBOARD_IMAGE_BYTES
import dev.macroid.protocol.MAX_CLIPBOARD_IMAGE_DIMENSION
import dev.macroid.protocol.PreparedClipboardImage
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
    var syncMedia: Boolean = true,
    var maxImageBytes: Int = MAX_CLIPBOARD_IMAGE_BYTES,
) : ClipboardSyncing, ClipboardPushTrigger {

    override var onLocalChange: ((ClipboardSnapshot) -> Unit)? = null
    var onOutbound: ((ClipboardOutbound) -> Unit)? = null
    var onImageOutbound: ((PreparedClipboardImage, ClipboardPushReason) -> Unit)? = null

    override var excludedOriginPackages: Set<String> = ClipboardExclusions.passwordManagers

    private val loopGuard = LoopGuard()
    private val imageAssembler = ClipboardImageAssembler()
    val lastRemoteAppliedHash: String?
        get() = loopGuard.lastRemoteAppliedHash

    var currentStamp: ClipboardStamp? = null
        private set

    var lastObservedHash: String? = null
        private set

    var lastOutbound: ClipboardOutbound? = null
        private set

    /**
     * Production hook so clipboard-change evaluation can await an off-main
     * image decode. Tests leave this null and keep the synchronous [read] path.
     */
    var asyncLocalChange: ((ClipboardPushReason) -> Unit)? = null

    private val changeListener: () -> Unit = {
        val async = asyncLocalChange
        if (async != null) {
            async(ClipboardPushReason.AUTO_WATCH)
        } else {
            evaluateLocalPush(ClipboardPushReason.AUTO_WATCH, clipboard.read())
        }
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
        evaluateLocalPush(reason, clipboard.read())
    }

    /**
     * Same policy as [requestPush], awaiting [ClipboardAccess.readSnapshot] so
     * image decode never blocks the caller thread.
     */
    suspend fun requestPushAwaitingImage(reason: ClipboardPushReason) {
        val state = clipboard.readSnapshot()
        synchronized(this) {
            emittedOnLastPush = false
            evaluateLocalPush(reason, state)
        }
    }

    /**
     * The user pressed push. Unlike [requestPushAwaitingImage] this sends an image that was already
     * seen, because seeing it does not mean the Mac got it. Only the echo of the Mac's own image is
     * held back, in which case this returns false.
     */
    @Synchronized
    fun pushImageExplicitly(image: PreparedClipboardImage, reason: ClipboardPushReason): Boolean {
        emittedOnLastPush = false
        lastObservedHash = null
        emitLocalImage(image, reason)
        return emittedOnLastPush
    }

    /** An image never reached the Mac, so the next focus check should offer it again. */
    @Synchronized
    fun forgetUnsentImage(sha256: String) {
        if (lastObservedHash == sha256) lastObservedHash = null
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

    suspend fun tryRequestPushAwaitingImage(reason: ClipboardPushReason): Boolean {
        requestPushAwaitingImage(reason)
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
            html = live?.html,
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
        if (syncMedia) {
            if (!richTextValid(update.html, update.htmlSha256, update.htmlByteLength) ||
                !richTextValid(update.rtf, update.rtfSha256, update.rtfByteLength)
            ) {
                return rejected(REASON_HASH_MISMATCH)
            }
            if ((update.htmlByteLength ?: 0) > MAX_CLIPBOARD_HTML_BYTES ||
                (update.rtfByteLength ?: 0) > MAX_CLIPBOARD_HTML_BYTES
            ) {
                return rejected(REASON_TOO_LARGE)
            }
            val combined = update.byteLength + (update.htmlByteLength ?: 0) + (update.rtfByteLength ?: 0)
            if (combined > dev.macroid.protocol.MAX_FRAME_BYTES) {
                return rejected(REASON_TOO_LARGE)
            }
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
                        html = if (syncMedia) update.html else null,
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
        val update = ClipboardUpdate.utf8Text(
            text = snapshot.text,
            originApp = state.originPackage,
            sensitive = if (state.sensitive) true else null,
            html = if (syncMedia) state.html?.takeIf {
                ClipboardDigest.snapshot(it).byteLength <= MAX_CLIPBOARD_HTML_BYTES
            } else null,
        )
        return ClipboardOutbound(update, stamp, ClipboardPushReason.APP_FOCUS)
    }

    suspend fun snapshotImageForRequest(): PreparedClipboardImage? {
        if (!syncMedia) return null
        val state = clipboard.readSnapshot()
        synchronized(this) {
            if (!state.hasPrimaryItem) return null
            if (state.sensitive && !syncSensitive) return null
            return preparedImage(state)
        }
    }

    suspend fun applyInboundImage(
        messageId: String,
        timestamp: String,
        sourceDeviceId: String,
        image: ClipboardImage,
    ): ClipboardAck {
        fun rejected(reason: String) = ClipboardAck(messageId, STATUS_REJECTED, reason)
        if (!syncMedia) return rejected(REASON_UNSUPPORTED_MIME)
        if (image.sensitive == true && !syncSensitive) return rejected(REASON_SENSITIVE_BLOCKED)
        if (image.byteLength > maxImageBytes) return rejected(REASON_TOO_LARGE)
        if (image.width > MAX_CLIPBOARD_IMAGE_DIMENSION || image.height > MAX_CLIPBOARD_IMAGE_DIMENSION) {
            return rejected(REASON_TOO_LARGE)
        }
        if (ClipboardTimestamps.parseOrNull(timestamp) == null) {
            return rejected(REASON_INVALID_TIMESTAMP)
        }
        val transfer = try {
            imageAssembler.ingest(image, timestamp, sourceDeviceId)
        } catch (_: Exception) {
            return rejected(REASON_HASH_MISMATCH)
        }
        if (!transfer.isComplete) {
            return ClipboardAck(messageId, STATUS_APPLIED)
        }
        val bytes = try {
            transfer.assembled()
        } catch (_: Exception) {
            return rejected(REASON_HASH_MISMATCH)
        }
        if (AndroidClipboardAccess.detectMime(bytes) != transfer.mimeType) {
            return rejected(REASON_UNSUPPORTED_MIME)
        }
        val local = clipboard.readSnapshot().image
        synchronized(this) {
            if (local != null && ClipboardDigest.sha256(local.bytes) == transfer.sha256) {
                return ClipboardAck(messageId, STATUS_DUPLICATE)
            }
            val incoming = ClipboardStamp(timestamp, sourceDeviceId, transfer.sha256)
            val decision = ClipboardTimestamps.decideOrMalformed(incoming, currentStamp)
                ?: return rejected(REASON_INVALID_TIMESTAMP)
            return when (decision) {
                ClipboardLwwDecision.DUPLICATE -> ClipboardAck(messageId, STATUS_DUPLICATE)
                ClipboardLwwDecision.STALE -> rejected(REASON_STALE)
                ClipboardLwwDecision.APPLY -> {
                    loopGuard.noteRemoteApply(transfer.sha256)
                    lastObservedHash = transfer.sha256
                    clipboard.writeImage(bytes, transfer.mimeType, sensitive = transfer.sensitive == true)
                    currentStamp = incoming
                    ClipboardAck(messageId, STATUS_APPLIED)
                }
            }
        }
    }

    @Synchronized
    fun cancelImageTransfer(transferId: String) {
        imageAssembler.cancel(transferId)
    }

    private fun evaluateLocalPush(reason: ClipboardPushReason, state: LocalClipboardState) {
        if (state.itemCount <= 0) return
        if (state.sensitive && !syncSensitive) return
        if (syncMedia) {
            val image = preparedImage(state)
            if (image != null) {
                emitLocalImage(image, reason)
                return
            }
        }
        val text = state.text ?: return
        emitLocalText(
            text = text,
            reason = reason,
            sensitive = state.sensitive,
            originPackage = state.originPackage,
            html = state.html,
        )
    }

    private fun emitLocalText(
        text: String,
        reason: ClipboardPushReason,
        sensitive: Boolean,
        originPackage: String?,
        html: String? = null,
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
        val richHtml = if (syncMedia) html?.takeIf {
            ClipboardDigest.snapshot(it).byteLength <= MAX_CLIPBOARD_HTML_BYTES
        } else null
        val update = ClipboardUpdate.utf8Text(
            text = snapshot.text,
            originApp = originPackage,
            sensitive = if (sensitive) true else null,
            html = richHtml,
        )
        emittedOnLastPush = true
        val outbound = ClipboardOutbound(update, stamp, reason)
        lastOutbound = outbound
        onLocalChange?.invoke(snapshot)
        onOutbound?.invoke(outbound)
    }

    private fun writeVerified(
        snapshot: ClipboardSnapshot,
        sensitive: Boolean = false,
        html: String? = null,
    ): Boolean {
        val expected = ClipboardDigest.snapshot(snapshot.text)
        if (expected.sha256 != snapshot.sha256) return false
        if (expected.byteLength != snapshot.byteLength) return false
        if (snapshot.byteLength > maxClipboardBytes) return false
        loopGuard.noteRemoteApply(snapshot)
        lastObservedHash = snapshot.sha256
        clipboard.writeText(snapshot.text, sensitive = sensitive, html = html)
        return true
    }

    private fun preparedImage(state: LocalClipboardState): PreparedClipboardImage? {
        val image = state.image ?: return null
        if (image.bytes.isEmpty() || image.bytes.size > maxImageBytes) return null
        return PreparedClipboardImage(
            bytes = image.bytes,
            mimeType = image.mimeType,
            width = image.width,
            height = image.height,
            sha256 = ClipboardDigest.sha256(image.bytes),
        )
    }

    private fun emitLocalImage(image: PreparedClipboardImage, reason: ClipboardPushReason) {
        if (image.sha256 == lastObservedHash) return
        if (!loopGuard.shouldEmitLocalChange(image.sha256)) {
            lastObservedHash = image.sha256
            return
        }
        lastObservedHash = image.sha256
        currentStamp = ClipboardStamp(
            timestamp = ClipboardTimestamps.formatUtc(clock()),
            sourceDeviceId = localDeviceId,
            sha256 = image.sha256,
        )
        emittedOnLastPush = true
        onImageOutbound?.invoke(image, reason)
    }

    private fun richTextValid(text: String?, sha256: String?, byteLength: Int?): Boolean {
        if (text == null && sha256 == null && byteLength == null) return true
        if (text == null || sha256 == null || byteLength == null) return false
        val snapshot = ClipboardDigest.snapshot(text)
        return snapshot.sha256 == sha256 &&
            snapshot.byteLength == byteLength &&
            snapshot.byteLength <= MAX_CLIPBOARD_HTML_BYTES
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
