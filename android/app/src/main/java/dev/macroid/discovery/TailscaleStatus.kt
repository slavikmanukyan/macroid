package dev.macroid.discovery

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses `tailscale status --json` / LocalAPI status documents.
 *
 * Tailscale emits `DNSName` with a trailing root dot; that dot is stripped
 * before MagicDNS validation so peers do not fall back to CGNAT.
 */
class TailscaleStatusParser(
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    fun parsePeers(raw: String, onlineOnly: Boolean = false): List<TailscalePeer> {
        val root = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            throw DiscoveryException("Tailscale status JSON is not valid")
        }
        val peers = root["Peer"] as? JsonObject ?: return emptyList()
        return peers.values.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            parsePeer(obj)
        }.filter { peer -> !onlineOnly || peer.online }
            .sortedBy { it.hostname.lowercase() }
    }

    fun parseSelf(raw: String): TailscalePeer? {
        val root = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            throw DiscoveryException("Tailscale status JSON is not valid")
        }
        val self = root["Self"] as? JsonObject ?: return null
        return parsePeer(self)
    }

    private fun parsePeer(obj: JsonObject): TailscalePeer? {
        val hostname = obj.string("HostName")?.trim().orEmpty()
        val dnsName = DiscoveryHosts.normalizeHost(obj.string("DNSName").orEmpty())
        val ips = obj.stringList("TailscaleIPs").map { DiscoveryHosts.normalizeHost(it) }
            .filter { DiscoveryHosts.isCgnatIpv4(it) || DiscoveryHosts.isTailscaleIpv6Ula(it) }
        if (hostname.isEmpty() && dnsName.isEmpty() && ips.isEmpty()) return null
        val online = obj["Online"]?.jsonPrimitive?.booleanOrNull ?: false
        val os = obj.string("OS")
        return TailscalePeer(
            hostname = hostname.ifEmpty { dnsName.ifEmpty { ips.firstOrNull().orEmpty() } },
            dnsName = dnsName,
            tailscaleIps = ips,
            online = online,
            os = os
        )
    }

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.stringList(key: String): List<String> {
        val array = this[key] as? JsonArray ?: return emptyList()
        return array.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }
    }
}
