package dev.macroid.screen

/** One key press for the Mac: a named [key] or literal [text]. */
data class ScreenKeystroke(
    val key: String? = null,
    val text: String? = null,
    val modifiers: List<String> = emptyList()
)

/**
 * Turns edits of a hidden text field into key presses, so any phone keyboard can type on the Mac.
 *
 * The field always starts with [ANCHOR]. An empty field reports nothing when Backspace is
 * pressed; deleting the anchor is how that press is noticed.
 */
object ScreenKeyboardInput {
    const val ANCHOR = "\u200B"

    /** Long enough for any composing word. Past this the field starts over at the next space. */
    private const val RESET_LENGTH = 120
    private const val MAX_TEXT_CHARS = 64

    /** Modifiers apply to the first press only: Command with a swiped word is one shortcut, not five. */
    fun strokes(previous: String, next: String, modifiers: List<String> = emptyList()): List<ScreenKeystroke> {
        val edit = ScreenKeyboardDiff.diff(previous, next)
        val strokes = MutableList(edit.backspaces) { ScreenKeystroke(key = "Backspace") }
        var inserted = edit.inserted.replace(ANCHOR, "")
        if (strokes.isEmpty() && modifiers.isNotEmpty() && inserted.isNotEmpty()) {
            val end = inserted.offsetByCodePoints(0, 1)
            val first = inserted.substring(0, end)
            strokes += ScreenKeystroke(key = if (first == "\n") "Enter" else first)
            inserted = inserted.substring(end)
        }
        inserted.split("\n").forEachIndexed { index, line ->
            if (index > 0) strokes += ScreenKeystroke(key = "Enter")
            chunks(line).forEach { strokes += ScreenKeystroke(text = it) }
        }
        if (modifiers.isNotEmpty() && strokes.isNotEmpty()) {
            strokes[0] = strokes[0].copy(modifiers = modifiers)
        }
        return strokes
    }

    fun shouldReset(text: String): Boolean =
        !text.startsWith(ANCHOR) || text.endsWith("\n") || (text.length > RESET_LENGTH && text.last().isWhitespace())

    private fun chunks(text: String): List<String> = buildList {
        var start = 0
        while (start < text.length) {
            var end = minOf(start + MAX_TEXT_CHARS, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end -= 1
            add(text.substring(start, end))
            start = end
        }
    }
}
