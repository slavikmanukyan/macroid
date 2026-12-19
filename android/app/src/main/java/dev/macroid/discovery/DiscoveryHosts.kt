package dev.macroid.discovery

import dev.macroid.protocol.TailscaleHosts

/**
 * Discovery-owned Tailscale host checks.
 *
 * Protocol [TailscaleHosts] is the shared seam, but MagicDNS values from
 * Tailscale `DNSName` often include a trailing dot, and a prefix-only IPv6
 * check would accept malformed ULA strings. Discovery normalizes and
 * validates before any peer is stored or dialed.
 */
object DiscoveryHosts {
    private val pairingCodePattern = Regex("^[0-9]{6}$")
    private val uuidPattern =
        Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    private val dnsLabelPattern = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

    fun stripBrackets(host: String): String = TailscaleHosts.stripBrackets(host.trim())

    /**
     * Trim whitespace, IPv6 brackets, interface zone IDs, and a trailing DNS
     * root dot so `my-mac.tailnet.ts.net.` is treated as MagicDNS.
     */
    fun normalizeHost(host: String): String {
        var value = stripZoneId(stripBrackets(host)).trim()
        if (looksLikeDnsName(value)) {
            value = value.trimEnd('.').lowercase()
        } else if (value.contains(':')) {
            value = value.lowercase()
        }
        return value
    }

    fun isMagicDns(host: String): Boolean {
        val name = normalizeHost(host)
        if (name.isEmpty() || name.length > 253) return false
        if (!name.endsWith(".ts.net") || name == "ts.net") return false
        if (name.contains(':') || name.contains('/')) return false
        val labels = name.split('.')
        if (labels.size < 3) return false
        return labels.all { dnsLabelPattern.matches(it) }
    }

    fun isCgnatIpv4(host: String): Boolean = TailscaleHosts.isCgnatIpv4(normalizeHost(host))

    /**
     * Full IPv6 syntax check (RFC 4291 hex groups and a single `::`
     * compression) plus membership in Tailscale ULA `fd7a:115c:a1e0::/48`.
     */
    fun isTailscaleIpv6Ula(host: String): Boolean {
        val candidate = stripBrackets(host).trim()
        if (candidate.contains('%')) return false
        val groups = parseIpv6Groups(candidate.lowercase()) ?: return false
        return groups[0] == 0xfd7a && groups[1] == 0x115c && groups[2] == 0xa1e0
    }

    fun isTailscaleHost(host: String): Boolean {
        val normalized = normalizeHost(host)
        return isMagicDns(normalized) || isCgnatIpv4(normalized) || isTailscaleIpv6Ula(normalized)
    }

    /**
     * Android Network Security Config allows cleartext `ws://` only for
     * MagicDNS. CGNAT and ULA literals therefore require TLS (`wss://`).
     */
    fun requiresTlsOnAndroid(host: String): Boolean = !isMagicDns(host)

    fun androidCleartextAllowed(host: String): Boolean = isMagicDns(host)

    fun isPairingCode(code: String): Boolean = pairingCodePattern.matches(code)

    fun isDeviceId(value: String): Boolean = uuidPattern.matches(value)

    fun isValidPort(port: Int): Boolean = port in 1..65535

    fun requireTailscaleHost(host: String): String {
        require(!host.contains('%')) { "Host must not include an IPv6 zone ID" }
        val normalized = normalizeHost(host)
        require(isTailscaleHost(normalized)) { "Host is not a Tailscale MagicDNS, CGNAT, or ULA address" }
        return normalized
    }

    internal fun parseIpv6Groups(host: String): IntArray? {
        if (host.isEmpty() || host.any { it !in IPV6_CHARS }) return null
        if (host.contains('.')) return null

        val compression = host.indexOf("::")
        if (compression != host.lastIndexOf("::")) return null
        if (host.startsWith(":") && !host.startsWith("::")) return null
        if (host.endsWith(":") && !host.endsWith("::")) return null

        val left: String
        val right: String?
        if (compression >= 0) {
            left = host.substring(0, compression)
            right = host.substring(compression + 2)
        } else {
            left = host
            right = null
        }

        val leftGroups = parseHexGroups(left) ?: return null
        val rightGroups = if (right != null) parseHexGroups(right) ?: return null else emptyList()
        val filled = leftGroups.size + rightGroups.size

        val groups = IntArray(8)
        if (compression >= 0) {
            if (filled > 7) return null
            leftGroups.forEachIndexed { index, value -> groups[index] = value }
            val missing = 8 - filled
            rightGroups.forEachIndexed { index, value -> groups[leftGroups.size + missing + index] = value }
        } else {
            if (filled != 8) return null
            leftGroups.forEachIndexed { index, value -> groups[index] = value }
        }
        return groups
    }

    private fun parseHexGroups(part: String): List<Int>? {
        if (part.isEmpty()) return emptyList()
        val pieces = part.split(':')
        if (pieces.any { it.isEmpty() || it.length > 4 }) return null
        return pieces.map { piece ->
            if (piece.any { it !in HEX_CHARS }) return null
            piece.toInt(16)
        }
    }

    private fun stripZoneId(host: String): String {
        val zone = host.indexOf('%')
        return if (zone >= 0) host.substring(0, zone) else host
    }

    private fun looksLikeDnsName(host: String): Boolean =
        host.any { it.isLetter() } && !host.contains(':')

    private const val HEX_CHARS = "0123456789abcdefABCDEF"
    private const val IPV6_CHARS = "0123456789abcdefABCDEF:"
}
