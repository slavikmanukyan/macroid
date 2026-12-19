package dev.macroid.protocol

/**
 * Caps JSON nesting so a hostile peer cannot overflow the decoder stack.
 */
object JsonLimits {
    const val MAX_DEPTH = 32

    fun assertSafe(text: String, maxDepth: Int = MAX_DEPTH) {
        require(measuredDepth(text) <= maxDepth) { "JSON nesting exceeds $maxDepth" }
    }

    fun measuredDepth(text: String): Int {
        var depth = 0
        var maxSeen = 0
        var inString = false
        var escape = false
        for (ch in text) {
            if (inString) {
                if (escape) {
                    escape = false
                    continue
                }
                if (ch == '\\') {
                    escape = true
                    continue
                }
                if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> {
                    depth += 1
                    if (depth > maxSeen) maxSeen = depth
                }
                '}', ']' -> if (depth > 0) depth -= 1
            }
        }
        return maxSeen
    }
}
