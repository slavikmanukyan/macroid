package dev.macroid.service

import dev.macroid.protocol.Envelope
import dev.macroid.protocol.PairingRequest
import dev.macroid.protocol.PairingResponse
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.MacroidSocketClient
import dev.macroid.transport.PairingClient
import dev.macroid.transport.PeerEndpoint
import java.io.IOException

/**
 * Stand-in used until the transport module registers a real [PairingClient].
 * Failures surface as unreachable so the pairing UI can explain the miss.
 */
class UnavailablePairingClient : PairingClient {
    override suspend fun health(endpoint: PeerEndpoint): Boolean = false

    override suspend fun pair(endpoint: PeerEndpoint, request: PairingRequest): PairingResponse {
        throw IOException("tailnet unreachable")
    }

    override suspend fun unpair(endpoint: PeerEndpoint, token: DeviceToken) {
        // Nothing stored remotely when transport is unavailable.
    }
}

class UnavailableSocketClient : MacroidSocketClient {
    override suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken) {
        throw IOException("tailnet unreachable")
    }

    override suspend fun send(envelope: Envelope) {
        throw IOException("socket unavailable")
    }

    override suspend fun disconnect() = Unit
}

/**
 * Optional registration point for the transport agent. Service and UI code
 * depend only on the public client interfaces stubbed on main.
 */
object MacroidClientRegistry {
    @Volatile
    var pairingClient: PairingClient? = null

    @Volatile
    var socketClient: MacroidSocketClient? = null

    fun pairing(): PairingClient = pairingClient ?: UnavailablePairingClient()

    fun socket(): MacroidSocketClient = socketClient ?: UnavailableSocketClient()
}
