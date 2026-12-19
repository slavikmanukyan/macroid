package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardLWW
import dev.macroid.protocol.ClipboardLwwDecision
import dev.macroid.protocol.ClipboardStamp
import java.time.DateTimeException
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Safe timestamp helpers for clipboard LWW.
 *
 * [dev.macroid.protocol.ClipboardLWW.parseTimestamp] currently rethrows
 * [DateTimeParseException] when both [Instant] and offset parsing fail.
 * Clipboard apply MUST catch that and reject with a structured ack instead
 * of letting the exception escape the message handler.
 */
object ClipboardTimestamps {
    fun parseOrNull(value: String): Instant? {
        return try {
            ClipboardLWW.parseTimestamp(value)
        } catch (_: DateTimeParseException) {
            null
        } catch (_: DateTimeException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /**
     * Runs LWW, returning `null` when either stamp cannot be parsed.
     */
    fun decideOrMalformed(
        incoming: ClipboardStamp,
        current: ClipboardStamp?,
    ): ClipboardLwwDecision? {
        if (parseOrNull(incoming.timestamp) == null) return null
        if (current != null && parseOrNull(current.timestamp) == null) return null
        return try {
            ClipboardLWW.decide(incoming, current)
        } catch (_: DateTimeParseException) {
            null
        } catch (_: DateTimeException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    fun formatUtc(instant: Instant): String = DateTimeFormatter.ISO_INSTANT.format(instant)
}
