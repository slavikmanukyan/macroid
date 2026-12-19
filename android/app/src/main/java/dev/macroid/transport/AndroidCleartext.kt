package dev.macroid.transport

import dev.macroid.protocol.TailscaleHosts
import java.net.URI

/**
 * Enforces the Android cleartext policy on every HTTP and WebSocket URL.
 *
 * `network_security_config` can allow cleartext only by domain, so `http://`
 * and `ws://` are permitted solely for MagicDNS (`*.ts.net`). TLS (`https://`,
 * `wss://`) is allowed for any Tailscale host. Call this before opening a
 * socket so callers see [TransportException.CleartextNotAllowed] instead of
 * OkHttp's opaque `CLEARTEXT communication not permitted` failure.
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

    /**
     * Uses [PeerEndpoint.androidCleartextAllowed] for endpoint-based dials so
     * CGNAT and IPv6 ULA literals fail before OkHttp runs.
     */
    fun requireEndpoint(endpoint: PeerEndpoint, scheme: String) {
        val normalized = scheme.lowercase()
        if (normalized == "https" || normalized == "wss") return
        if (normalized != "http" && normalized != "ws") {
            throw TransportException.InvalidUrl("$normalized://${endpoint.urlHost}")
        }
        if (!endpoint.androidCleartextAllowed) {
            throw TransportException.CleartextNotAllowed(
                TailscaleHosts.stripBrackets(endpoint.host),
                normalized
            )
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
