package dev.macroid.protocol

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

data class ClipboardStamp(
    val timestamp: String,
    val sourceDeviceId: String,
    val sha256: String
)

enum class ClipboardLwwDecision { APPLY, DUPLICATE, STALE }

/**
 * Last-writer-wins: later timestamp wins; equal timestamps use
 * lexicographically greater [ClipboardStamp.sourceDeviceId].
 *
 * Timestamps are parsed as [Instant] so fractional seconds and `+00:00`
 * compare correctly. Lexicographic string order is not safe:
 * `"…00.500Z"` sorts before `"…00Z"`.
 */
object ClipboardLWW {
    fun decide(incoming: ClipboardStamp, current: ClipboardStamp?): ClipboardLwwDecision {
        if (current == null) return ClipboardLwwDecision.APPLY
        if (incoming.sha256 == current.sha256) return ClipboardLwwDecision.DUPLICATE
        val cmp = parseTimestamp(incoming.timestamp).compareTo(parseTimestamp(current.timestamp))
        if (cmp > 0) return ClipboardLwwDecision.APPLY
        if (cmp < 0) return ClipboardLwwDecision.STALE
        return if (incoming.sourceDeviceId > current.sourceDeviceId) {
            ClipboardLwwDecision.APPLY
        } else {
            ClipboardLwwDecision.STALE
        }
    }

    internal fun parseTimestamp(value: String): Instant {
        return try {
            Instant.parse(value)
        } catch (_: DateTimeParseException) {
            OffsetDateTime.parse(value).toInstant()
        }
    }
}
