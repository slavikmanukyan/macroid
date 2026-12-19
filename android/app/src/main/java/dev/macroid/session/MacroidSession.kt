package dev.macroid.session

import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageRouter
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.MacroidSocketClient
import dev.macroid.transport.PeerEndpoint

/**
 * Owns the WebSocket session and the namespace [MessageRouter].
 * Feature agents register [MessageHandling] implementations here.
 *
 * [helloFactory] is the `device.hello` payload Android must send within 10s of
 * WebSocket connect. [dev.macroid.transport.MacroidTransport] wires the same
 * factory into the OkHttp socket so the first envelope is hello.
 */
class MacroidSession(
    private val client: MacroidSocketClient,
    val router: MessageRouter = MessageRouter(),
    val helloFactory: (() -> DeviceHello)? = null
) {
    fun register(handler: MessageHandling) = router.register(handler)

    suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken) {
        client.connect(endpoint, token)
    }

    suspend fun onEnvelope(envelope: Envelope) {
        router.dispatch(envelope)
    }

    suspend fun send(envelope: Envelope) {
        client.send(envelope)
    }

    suspend fun disconnect() {
        client.disconnect()
    }
}
