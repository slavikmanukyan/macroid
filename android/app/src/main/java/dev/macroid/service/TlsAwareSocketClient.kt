package dev.macroid.service

import dev.macroid.protocol.Envelope
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.MacroidSocketClient
import dev.macroid.transport.OkHttpMacroidSocketClient
import dev.macroid.transport.PeerEndpoint

/**
 * Forwards [MacroidSocketClient] calls and selects `wss://` when the paired
 * session enabled TLS. The public interface `connect` defaults to cleartext.
 */
class TlsAwareSocketClient(
    private val inner: OkHttpMacroidSocketClient,
    private val tlsEnabled: () -> Boolean,
) : MacroidSocketClient {
    override suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken) {
        inner.connect(endpoint, token, tlsEnabled())
    }

    override suspend fun send(envelope: Envelope) {
        inner.send(envelope)
    }

    override suspend fun disconnect() {
        inner.disconnect()
    }

    override fun bindExpectedPeer(deviceId: String?) {
        inner.bindExpectedPeer(deviceId)
    }
}
