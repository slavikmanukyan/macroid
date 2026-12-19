package dev.macroid.transport

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.PAIR_PATH
import dev.macroid.protocol.PairingQr
import dev.macroid.protocol.PairingRequest
import dev.macroid.protocol.PairingResponse
import dev.macroid.protocol.WS_PATH

data class PeerEndpoint(
    val host: String,
    val port: Int = DEFAULT_PORT
) {
    val httpBase: String get() = "http://$host:$port"
    val wsUrl: String get() = "ws://$host:$port$WS_PATH"
}

data class DeviceToken(val raw: String) {
    val authorizationHeader: String get() = "Bearer $raw"
}

/**
 * OkHttp WebSocket client seam. The transport agent owns the real implementation.
 */
interface MacroidSocketClient {
    suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken)
    suspend fun send(envelope: Envelope)
    suspend fun disconnect()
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
