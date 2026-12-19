package dev.macroid.protocol

import java.net.URI

/**
 * Runtime gate for `open_url`. Only absolute `http` / `https` URLs with a host
 * are accepted. `file:`, `javascript:`, `ssh:`, and custom schemes are rejected.
 */
object ActionUrl {
    fun isAllowed(raw: String): Boolean = canonicalHttpUrl(raw) != null

    fun canonicalHttpUrl(raw: String): String? {
        if (raw != raw.trim()) return null
        if (raw.isEmpty() || raw.toByteArray(Charsets.UTF_8).size > QuickActions.MAX_URL_BYTES) {
            return null
        }
        if (raw.any { it.isWhitespace() || it.code < 0x20 }) return null
        val lowered = raw.lowercase()
        if (!lowered.startsWith("http://") && !lowered.startsWith("https://")) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return raw
    }
}
