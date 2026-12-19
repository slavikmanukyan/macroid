package dev.macroid.transport

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Opens a WebSocket. Tests substitute a fake connector. */
fun interface WebSocketConnector {
    fun open(request: Request, listener: WebSocketListener): WebSocket
}

class OkHttpWebSocketConnector(
    private val client: OkHttpClient
) : WebSocketConnector {
    override fun open(request: Request, listener: WebSocketListener): WebSocket {
        return client.newWebSocket(request, listener)
    }
}
