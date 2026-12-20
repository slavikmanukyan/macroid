package dev.macroid.transport

import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.MessageRouter
import dev.macroid.session.MacroidSession
import okhttp3.OkHttpClient

/**
 * Wires the OkHttp clients to [MacroidSession] and a shared [MessageRouter].
 *
 * Feature modules register handlers on [session]; inbound WebSocket envelopes
 * are dispatched through that same router. Unknown `type` values are ignored.
 */
class MacroidTransport(
    val pairing: OkHttpPairingClient,
    val socket: OkHttpMacroidSocketClient,
    val session: MacroidSession,
    val tokenStore: TokenStore
) {
    companion object {
        fun create(
            tokenStore: TokenStore = InMemoryTokenStore(),
            localDeviceId: String,
            helloFactory: (() -> DeviceHello)? = null,
            router: MessageRouter = MessageRouter(),
            httpClient: OkHttpClient = OkHttpClients.http(),
            webSocketClient: OkHttpClient = OkHttpClients.webSocket(),
            cleartext: CleartextPolicy = AndroidCleartext,
            socketStateListener: SocketStateListener? = null
        ): MacroidTransport {
            val pairing = OkHttpPairingClient(
                tokenStore = tokenStore,
                httpClient = OkHttpClients.harden(httpClient),
                cleartext = cleartext
            )
            val socket = OkHttpMacroidSocketClient(
                router = router,
                localDeviceId = localDeviceId,
                helloFactory = helloFactory,
                connector = OkHttpWebSocketConnector(OkHttpClients.harden(webSocketClient)),
                cleartext = cleartext,
                stateListener = socketStateListener
            )
            val session = MacroidSession(client = socket, router = router, helloFactory = helloFactory)
            return MacroidTransport(
                pairing = pairing,
                socket = socket,
                session = session,
                tokenStore = tokenStore
            )
        }
    }
}
