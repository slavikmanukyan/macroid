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
        get() {
            val dns = DiscoveryHosts.normalizeHost(dnsName)
            if (DiscoveryHosts.isMagicDns(dns)) return dns
            tailscaleIps.firstOrNull { DiscoveryHosts.isCgnatIpv4(it) }?.let { return DiscoveryHosts.normalizeHost(it) }
            tailscaleIps.firstOrNull { DiscoveryHosts.isTailscaleIpv6Ula(it) }?.let { return DiscoveryHosts.normalizeHost(it) }
            return hostname
        }

    val requiresTlsOnAndroid: Boolean
        get() = DiscoveryHosts.requiresTlsOnAndroid(preferredHost)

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

/** Placeholder kept for callers that only have a manual host. */
class ManualOnlyDiscovery(
    private val manual: ManualHostConfig? = null
) : PeerDiscovery {
    override suspend fun peers(): List<TailscalePeer> {
        val endpoint = manual?.load() ?: return emptyList()
        return listOf(endpoint.toManualPeer())
    }
}

/**
 * Android discovery: Tailscale status JSON when available, otherwise the
 * selected / manual MagicDNS peer. Local interface detection tells the UI
 * whether the Tailscale VPN is up.
 */
class AndroidPeerDiscovery(
    private val store: PeerStore,
    private val manual: ManualHostConfig,
    private val statusParser: TailscaleStatusParser = TailscaleStatusParser(),
    private val statusJson: suspend () -> String? = { null },
    private val linkStatus: () -> TailscaleLinkStatus = { TailscaleInterfaces.detectLocal() }
) : PeerDiscovery {
    fun tailscaleLink(): TailscaleLinkStatus = linkStatus()

    fun isTailscaleActive(): Boolean = tailscaleLink().active

    override suspend fun peers(): List<TailscalePeer> {
        val status = statusJson()
        if (!status.isNullOrBlank()) {
            val parsed = statusParser.parsePeers(status)
            if (parsed.isNotEmpty()) return parsed
        }

        val configured = linkedMapOf<String, TailscalePeer>()
        store.selected()?.let { peer -> configured[peer.host] = peer.toTailscalePeer() }
        store.all().forEach { peer -> configured.putIfAbsent(peer.host, peer.toTailscalePeer()) }
        manual.load()?.let { endpoint ->
            configured.putIfAbsent(endpoint.host, endpoint.toManualPeer())
        }
        return configured.values.toList()
    }
}

internal fun PeerEndpoint.toManualPeer(): TailscalePeer {
    val host = DiscoveryHosts.normalizeHost(host)
    return TailscalePeer(
        hostname = host,
        dnsName = if (DiscoveryHosts.isMagicDns(host)) host else "",
        tailscaleIps = listOfNotNull(
            host.takeIf { DiscoveryHosts.isCgnatIpv4(it) || DiscoveryHosts.isTailscaleIpv6Ula(it) }
        ),
        online = true,
        os = "macOS"
    )
}

internal fun PairedPeer.toTailscalePeer(): TailscalePeer = toEndpoint().toManualPeer().copy(
    hostname = name.ifBlank { host }
)
