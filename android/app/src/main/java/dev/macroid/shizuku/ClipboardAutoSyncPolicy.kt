package dev.macroid.shizuku

import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.MAX_CLIPBOARD_BYTES
import dev.macroid.service.ClipboardPushCoordinator
import dev.macroid.service.PushDecision
import dev.macroid.service.SkipReason

data class AutoSyncClip(
    val text: String?,
    val sensitive: Boolean,
    val itemCount: Int = if (text.isNullOrEmpty()) 0 else 1,
)

/**
 * Policy for Shizuku-captured clipboard updates before they enter the existing
 * `clipboard.update` push path. Echo suppression, size bounds, and the
 * sensitive-clip filter all live here so the UserService stays a dumb pipe.
 */
class ClipboardAutoSyncPolicy(
    private val coordinator: ClipboardPushCoordinator,
    private val maxBytes: Int = MAX_CLIPBOARD_BYTES,
    private val syncSensitive: () -> Boolean = { false },
) {
    fun evaluate(clip: AutoSyncClip): PushDecision {
        if (clip.itemCount <= 0) {
            return PushDecision.Skip(SkipReason.EMPTY)
        }
        val text = clip.text
        if (text.isNullOrEmpty()) {
            return PushDecision.Skip(SkipReason.EMPTY)
        }
        if (clip.sensitive && !syncSensitive()) {
            return PushDecision.Skip(SkipReason.SENSITIVE)
        }
        val bytes = text.toByteArray(Charsets.UTF_8).size
        if (bytes > maxBytes) {
            return PushDecision.Skip(SkipReason.TOO_LARGE)
        }
        ClipboardDigest.snapshot(text)
        return coordinator.evaluateAutoWatch(text)
    }

    fun reason(): ClipboardPushReason = ClipboardPushReason.AUTO_WATCH
}
