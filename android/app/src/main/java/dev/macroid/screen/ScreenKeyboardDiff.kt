package dev.macroid.screen

/**
 * Diffs two keyboard-bar drafts so IME replacements stay in sync with the Mac.
 * Common prefix is measured in Unicode code points so surrogate pairs stay intact.
 */
object ScreenKeyboardDiff {
    data class Edit(
        val backspaces: Int,
        val inserted: String
    )

    fun diff(previous: String, next: String): Edit {
        val prefixChars = commonPrefixCharCount(previous, next)
        val removed = previous.substring(charIndexAfterCodePoints(previous, prefixChars))
        val inserted = next.substring(charIndexAfterCodePoints(next, prefixChars))
        return Edit(
            backspaces = removed.codePointCount(0, removed.length),
            inserted = inserted
        )
    }

    private fun commonPrefixCharCount(left: String, right: String): Int {
        val leftPoints = left.codePoints().toArray()
        val rightPoints = right.codePoints().toArray()
        val limit = minOf(leftPoints.size, rightPoints.size)
        var matched = 0
        while (matched < limit && leftPoints[matched] == rightPoints[matched]) {
            matched += 1
        }
        return matched
    }

    private fun charIndexAfterCodePoints(text: String, codePointCount: Int): Int {
        if (codePointCount <= 0) return 0
        return text.offsetByCodePoints(0, codePointCount)
    }
}
