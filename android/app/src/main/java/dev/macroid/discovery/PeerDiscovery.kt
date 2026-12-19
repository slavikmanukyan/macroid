package dev.macroid.discovery

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.transport.PeerEndpoint

data class TailscalePeer(
    val hostname: String,
    val dnsName: String,
    val tailscaleIps: List<String>,
    val online: Boolean,
    val os: String? = null
) {
    val preferredHost: String
        get() = when {
            dnsName.endsWith(".ts.net") -> dnsName
            else -> tailscaleIps.firstOrNull { it.startsWith("100.") } ?: hostname
        }

    fun toEndpoint(port: Int = DEFAULT_PORT): PeerEndpoint = PeerEndpoint(preferredHost, port)
}

/**
 * Tailscale peer discovery. v1 Android cannot query LocalAPI as reliably as
 * macOS; implementations SHOULD try:
 *  1. Manual MagicDNS / CGNAT host + QR pairing (always available)
 *  2. Tailscale Android intents / status extras when present
 */
interface PeerDiscovery {
    suspend fun peers(): List<TailscalePeer>
}

interface ManualHostConfig {
    fun save(endpoint: PeerEndpoint)
    fun load(): PeerEndpoint?
}

/** Placeholder until the discovery agent implements Tailscale integration. */
class ManualOnlyDiscovery : PeerDiscovery {
    override suspend fun peers(): List<TailscalePeer> = emptyList()
}
