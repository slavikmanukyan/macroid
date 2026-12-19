package dev.macroid.notifications

import dev.macroid.protocol.MAX_NOTIFICATION_TEXT_CHARS
import dev.macroid.protocol.REDACTED_NOTIFICATION_TEXT

data class RedactedBody(
    val text: String,
    val redacted: Boolean
)

/**
 * Privacy by default: message bodies stay on the phone unless the user
 * explicitly enables full notification text.
 */
object NotificationRedactor {
    fun body(original: String, fullTextEnabled: Boolean): RedactedBody {
        if (!fullTextEnabled) {
            return RedactedBody(text = REDACTED_NOTIFICATION_TEXT, redacted = true)
        }
        return RedactedBody(text = truncate(original, MAX_NOTIFICATION_TEXT_CHARS), redacted = false)
    }

    fun truncate(value: String, maxChars: Int): String {
        if (value.length <= maxChars) return value
        return value.take(maxChars)
    }
}
