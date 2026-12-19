package dev.macroid.transport

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.PAIR_PATH
import dev.macroid.protocol.PairingQr
import dev.macroid.protocol.PairingRequest
import dev.macroid.protocol.PairingResponse
import dev.macroid.protocol.TailscaleHosts
import dev.macroid.protocol.WS_PATH

data class PeerEndpoint(
    val host: String,
    val port: Int = DEFAULT_PORT
) {
    /** Host prepared for URL construction. IPv6 literals are bracketed. */
    val urlHost: String get() = TailscaleHosts.urlHost(host)

    val httpBase: String get() = "http://$urlHost:$port"
    val wsUrl: String get() = "ws://$urlHost:$port$WS_PATH"
    val wssUrl: String get() = "wss://$urlHost:$port$WS_PATH"

    val isTailscaleHost: Boolean get() = TailscaleHosts.isTailscaleHost(host)

    /**
     * Android cleartext is domain-scoped to `*.ts.net`. CGNAT / ULA literals
     * cannot be opened with `ws://` under [network_security_config].
     */
    val androidCleartextAllowed: Boolean get() = TailscaleHosts.androidCleartextAllowed(host)
}

data class DeviceToken(val raw: String) {
    val authorizationHeader: String get() = "Bearer $raw"

    override fun toString(): String = "DeviceToken(***)"
}

/**
 * OkHttp WebSocket client seam. The transport agent owns the real implementation.
 * WebSocket upgrades MUST send `Authorization: Bearer <token>` and MUST NOT put
 * the token in a query string.
 */
interface MacroidSocketClient {
    suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken)
    suspend fun send(envelope: Envelope)
    suspend fun disconnect()
    fun bindExpectedPeer(deviceId: String?) {}
}

/**
 * HTTP pairing client (`POST/DELETE /v1/pair`, `GET /v1/health`, `GET /v1/capabilities`).
 */
interface PairingClient {
    suspend fun health(endpoint: PeerEndpoint): Boolean
    suspend fun pair(endpoint: PeerEndpoint, request: PairingRequest): PairingResponse
    suspend fun unpair(endpoint: PeerEndpoint, token: DeviceToken)
}

interface QrParser {
    fun parse(raw: String): PairingQr
}

const val PAIR_HTTP_PATH: String = PAIR_PATH
