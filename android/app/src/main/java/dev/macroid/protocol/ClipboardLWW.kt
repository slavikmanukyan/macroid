package dev.macroid.protocol

data class ClipboardStamp(
    val timestamp: String,
    val sourceDeviceId: String,
    val sha256: String
)

enum class ClipboardLwwDecision { APPLY, DUPLICATE, STALE }

/**
 * Last-writer-wins: later timestamp wins; equal timestamps use
 * lexicographically greater [ClipboardStamp.sourceDeviceId].
 * Timestamps are ISO-8601 strings so lexicographic order matches UTC order
 * when both use the same `Z` form.
 */
object ClipboardLWW {
    fun decide(incoming: ClipboardStamp, current: ClipboardStamp?): ClipboardLwwDecision {
        if (current == null) return ClipboardLwwDecision.APPLY
        if (incoming.sha256 == current.sha256) return ClipboardLwwDecision.DUPLICATE
        val cmp = incoming.timestamp.compareTo(current.timestamp)
        if (cmp > 0) return ClipboardLwwDecision.APPLY
        if (cmp < 0) return ClipboardLwwDecision.STALE
        return if (incoming.sourceDeviceId > current.sourceDeviceId) {
            ClipboardLwwDecision.APPLY
        } else {
            ClipboardLwwDecision.STALE
        }
    }
}
