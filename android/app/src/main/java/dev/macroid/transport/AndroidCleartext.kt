package dev.macroid.transport

import dev.macroid.protocol.TailscaleHosts
import java.net.URI

/**
 * Enforces the Android cleartext policy on every HTTP and WebSocket URL.
 *
 * Every URL host MUST be a Tailscale host: MagicDNS (`*.ts.net`), CGNAT
 * (`100.64.0.0/10`), or Tailscale IPv6 ULA. `network_security_config` can
 * allow cleartext only by domain, so `http://` and `ws://` are permitted
 * solely for MagicDNS. TLS (`https://`, `wss://`) still requires a Tailscale
 * host. Call this before opening a socket so callers see a typed error
 * instead of OkHttp's opaque `CLEARTEXT communication not permitted` failure.
 */
fun interface CleartextPolicy {
    fun assertAllowed(url: String)
}

object AndroidCleartext : CleartextPolicy {
    override fun assertAllowed(url: String) {
        requireAllowed(url)
    }

    fun requireAllowed(url: String) {
        val parsed = parse(url)
        requireTailscaleHost(parsed.host)
        when (parsed.scheme) {
            "https", "wss" -> return
            "http", "ws" -> {
                if (!TailscaleHosts.androidCleartextAllowed(parsed.host)) {
                    throw TransportException.CleartextNotAllowed(parsed.host, parsed.scheme)
                }
            }
            else -> throw TransportException.InvalidUrl(url)
        }
    }

    fun requireTailscaleHost(host: String) {
        val normalized = TailscaleHosts.stripBrackets(host)
        if (!TailscaleHosts.isTailscaleHost(normalized)) {
            throw TransportException.NotTailscaleHost(normalized)
        }
    }

    /**
     * Uses [PeerEndpoint.androidCleartextAllowed] for endpoint-based dials so
     * CGNAT and IPv6 ULA literals fail before OkHttp runs. TLS dials still
     * require a Tailscale host.
     */
    fun requireEndpoint(endpoint: PeerEndpoint, scheme: String) {
        val normalized = scheme.lowercase()
        val host = TailscaleHosts.stripBrackets(endpoint.host)
        requireTailscaleHost(host)
        if (normalized == "https" || normalized == "wss") return
        if (normalized != "http" && normalized != "ws") {
            throw TransportException.InvalidUrl("$normalized://${endpoint.urlHost}")
        }
        if (!endpoint.androidCleartextAllowed) {
            throw TransportException.CleartextNotAllowed(host, normalized)
        }
    }

    fun parse(url: String): ParsedUrl {
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            throw TransportException.InvalidUrl(url)
        }
        val scheme = uri.scheme?.lowercase() ?: throw TransportException.InvalidUrl(url)
        val host = uri.host ?: throw TransportException.InvalidUrl(url)
        return ParsedUrl(
            scheme = scheme,
            host = TailscaleHosts.stripBrackets(host),
            query = uri.rawQuery
        )
    }

    fun rejectQueryToken(url: String) {
        val query = parse(url).query ?: return
        if (query.isNotEmpty()) {
            throw TransportException.QueryTokenForbidden()
        }
    }

    data class ParsedUrl(
        val scheme: String,
        val host: String,
        val query: String?
    )
}
