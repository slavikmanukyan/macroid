package dev.macroid.discovery

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.TailscaleHosts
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
            TailscaleHosts.isMagicDns(dnsName) -> dnsName
            else -> tailscaleIps.firstOrNull { TailscaleHosts.isCgnatIpv4(it) } ?: hostname
        }

    fun toEndpoint(port: Int = DEFAULT_PORT): PeerEndpoint = PeerEndpoint(preferredHost, port)
}

/**
 * Tailscale peer discovery. v1 Android cannot query LocalAPI as reliably as
 * macOS; implementations SHOULD try:
 *  1. Manual MagicDNS host + QR pairing (required for Android cleartext `ws://`)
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
