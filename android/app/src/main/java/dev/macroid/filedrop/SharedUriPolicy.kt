package dev.macroid.filedrop

/**
 * Share-sheet and picker URIs must be `content://`. `file://` would let another
 * app point Macroid at its own private storage and exfiltrate those bytes to
 * the paired Mac.
 */
object SharedUriPolicy {
    fun isAllowedScheme(scheme: String?): Boolean =
        scheme.equals("content", ignoreCase = true)

    fun isAllowed(scheme: String?, path: String?): Boolean {
        if (!isAllowedScheme(scheme)) return false
        if (path.isNullOrBlank()) return true
        if (path.contains('\u0000')) return false
        val segments = path.split('/', '\\')
        return segments.none { it == ".." }
    }
}
