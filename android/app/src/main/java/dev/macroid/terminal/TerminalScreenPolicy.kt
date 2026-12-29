package dev.macroid.terminal

/** Small decisions behind the terminal screen, kept free of Compose so they can be tested. */
object TerminalScreenPolicy {
    /** Characters that take two or three taps to reach on a phone keyboard, most used first. */
    val symbols: List<String> =
        listOf("-", "/", "|", "~", "$", "\"", "'", ">", "&", "*", "_", "=", ";", "\\", "(", ")", "[", "]", "{", "}", "`", "<")

    /**
     * Whether the output should stay pinned to its end. Moving up lets go and reaching the end takes
     * hold again. The end moving away by itself, from new output or the keyboard, changes nothing.
     */
    fun follows(following: Boolean, previous: Int, position: Int, end: Int, slack: Int): Boolean = when {
        position >= end - slack -> true
        position < previous -> false
        else -> following
    }

    /** History to offer, newest first. What is being typed narrows it, unless nothing matches. */
    fun historyMatches(history: List<String>, typed: String): List<String> {
        val newest = history.asReversed().distinct()
        val query = typed.trim()
        if (query.isEmpty()) return newest
        return newest.filter { it.contains(query, ignoreCase = true) }.ifEmpty { newest }
    }

    /** Shortens a path from the front, because the folder you are in is at the end. */
    fun shortPath(path: String, maxChars: Int = 34): String {
        val home = Regex("^/Users/(?!Shared(/|$))[^/]+").replace(path, "~")
        if (home.length <= maxChars) return home
        val parts = home.split('/').filter { it.isNotEmpty() }
        var tail = parts.last()
        for (part in parts.dropLast(1).asReversed()) {
            if (part.length + tail.length + 3 > maxChars) break
            tail = "$part/$tail"
        }
        return "…/$tail"
    }
}
