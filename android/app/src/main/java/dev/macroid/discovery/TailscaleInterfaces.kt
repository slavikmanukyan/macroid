package dev.macroid.discovery

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.net.SocketException

data class TailscaleLinkStatus(
    val active: Boolean,
    val ipv4: List<String> = emptyList(),
    val ipv6: List<String> = emptyList(),
    val interfaceNames: List<String> = emptyList()
)

/**
 * Detects whether this device currently has a Tailscale address on a local
 * interface (`100.64.0.0/10` or `fd7a:115c:a1e0::/48`).
 */
object TailscaleInterfaces {
    fun detectLocal(): TailscaleLinkStatus {
        return try {
            val snapshots = mutableListOf<InterfaceAddressSnapshot>()
            val interfaces = NetworkInterface.getNetworkInterfaces()
                ?: return TailscaleLinkStatus(active = false)
            for (nic in interfaces) {
                if (!nic.isUp) continue
                val addresses = nic.inetAddresses.toList().mapNotNull { address ->
                    when (address) {
                        is Inet4Address -> address.hostAddress
                        is Inet6Address -> address.hostAddress
                        else -> null
                    }
                }
                snapshots += InterfaceAddressSnapshot(nic.name, addresses)
            }
            fromInterfaces(snapshots)
        } catch (_: SocketException) {
            TailscaleLinkStatus(active = false)
        }
    }

    fun fromAddresses(addresses: Iterable<String>): TailscaleLinkStatus =
        fromInterfaces(listOf(InterfaceAddressSnapshot(name = "injected", addresses = addresses.toList())))

    fun fromInterfaces(interfaces: List<InterfaceAddressSnapshot>): TailscaleLinkStatus {
        val ipv4 = linkedSetOf<String>()
        val ipv6 = linkedSetOf<String>()
        val names = linkedSetOf<String>()
        for (nic in interfaces) {
            var matched = false
            for (raw in nic.addresses) {
                val withoutZone = raw.substringBefore('%')
                val host = DiscoveryHosts.normalizeHost(withoutZone)
                when {
                    DiscoveryHosts.isCgnatIpv4(host) -> {
                        ipv4 += host
                        matched = true
                    }
                    DiscoveryHosts.isTailscaleIpv6Ula(host) -> {
                        ipv6 += host
                        matched = true
                    }
                }
            }
            if (matched) names += nic.name
        }
        return TailscaleLinkStatus(
            active = ipv4.isNotEmpty() || ipv6.isNotEmpty(),
            ipv4 = ipv4.toList(),
            ipv6 = ipv6.toList(),
            interfaceNames = names.toList()
        )
    }
}

data class InterfaceAddressSnapshot(
    val name: String,
    val addresses: List<String>
)
