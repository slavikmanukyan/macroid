package dev.macroid.protocol

/**
 * Tailscale host checks shared by discovery and transport.
 *
 * CGNAT is `100.64.0.0/10` (`100.64`–`100.127`) with every octet in `0–255`.
 * Android cleartext `http://` / `ws://` is allowed only for MagicDNS (`*.ts.net`)
 * because `network_security_config` cannot express CIDR ranges.
 */
object TailscaleHosts {
    fun isCgnatIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { parseOctet(it) ?: return false }
        return octets[0] == 100 && octets[1] in 64..127
    }

    fun isTailscaleIpv6Ula(host: String): Boolean {
        val trimmed = stripBrackets(host).lowercase()
        return trimmed.startsWith("fd7a:115c:a1e0:")
    }

    fun isMagicDns(host: String): Boolean {
        val lowered = host.lowercase()
        return lowered.endsWith(".ts.net") && lowered != "ts.net" && !lowered.contains(':')
    }

    fun isTailscaleHost(host: String): Boolean =
        isMagicDns(host) || isCgnatIpv4(host) || isTailscaleIpv6Ula(host)

    /** Wrap IPv6 literals containing `:` in `[...]` when not already bracketed. */
    fun urlHost(host: String): String {
        if (host.startsWith('[') && host.endsWith(']')) return host
        if (host.contains(':')) return "[$host]"
        return host
    }

    fun stripBrackets(host: String): String {
        if (host.startsWith('[') && host.endsWith(']') && host.length >= 2) {
            return host.substring(1, host.length - 1)
        }
        return host
    }

    /**
     * Android Network Security Config permits cleartext only by domain.
     * MagicDNS (`*.ts.net`) is required for `ws://`; `wss://` on `*.ts.net` also works.
     */
    fun androidCleartextAllowed(host: String): Boolean = isMagicDns(stripBrackets(host))

    private fun parseOctet(part: String): Int? {
        if (part.isEmpty() || part.any { !it.isDigit() }) return null
        if (part.length > 1 && part.startsWith('0')) return null
        val value = part.toIntOrNull() ?: return null
        return value.takeIf { it in 0..255 }
    }
}
