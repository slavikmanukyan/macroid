package dev.macroid.transport

/** Application WebSocket close codes from PROTOCOL.md §3.3. */
object MacroidCloseCodes {
    const val NORMAL = 1000
    const val PROTOCOL_ERROR = 4400
    const val UNAUTHORIZED = 4401
    const val CAPABILITY_MISMATCH = 4403
    const val HEARTBEAT_TIMEOUT = 4408
    const val FRAME_TOO_LARGE = 4420

    fun shouldReconnect(code: Int): Boolean = code != UNAUTHORIZED

    fun isAuthRevoked(code: Int): Boolean = code == UNAUTHORIZED
}
