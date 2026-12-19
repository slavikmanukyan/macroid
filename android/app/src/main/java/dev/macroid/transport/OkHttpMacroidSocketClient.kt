package dev.macroid.transport

import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.Heartbeat
import dev.macroid.protocol.MAX_FRAME_BYTES
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageRouter
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.PROTOCOL_VERSION
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class SocketSessionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    AUTH_REVOKED,
    DISCONNECTED
}

fun interface SocketStateListener {
    fun onState(state: SocketSessionState, error: TransportException?)
}

/**
 * OkHttp WebSocket client for `GET /v1/ws`.
 *
 * - Cleartext URLs are checked with [AndroidCleartext] / [PeerEndpoint.androidCleartextAllowed]
 * - Upgrade sends `Authorization: Bearer` only
 * - Incoming frames larger than [MAX_FRAME_BYTES] close `4420`
 * - Close `4401` stops reconnecting and surfaces [SocketSessionState.AUTH_REVOKED]
 * - Inbound envelopes go through [MessageRouter]; unknown types are ignored
 */
class OkHttpMacroidSocketClient(
    private val router: MessageRouter,
    private val localDeviceId: String,
    private val helloFactory: (() -> DeviceHello)? = null,
    private val connector: WebSocketConnector = OkHttpWebSocketConnector(OkHttpClients.webSocket()),
    private val reconnectPolicy: ReconnectPolicy = ReconnectPolicy(),
    private val cleartext: CleartextPolicy = AndroidCleartext,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val heartbeatIntervalMs: Long = HEARTBEAT_INTERVAL_MS,
    private val heartbeatTimeoutMs: Long = HEARTBEAT_TIMEOUT_MS,
    private val helloTimeoutMs: Long = HELLO_TIMEOUT_MS,
    private val connectTimeoutMs: Long = CONNECT_TIMEOUT_MS,
    private val stateListener: SocketStateListener? = null,
    private val maxFrameBytes: Int = MAX_FRAME_BYTES
) : MacroidSocketClient {

    private val mutex = Mutex()
    private val running = AtomicBoolean(false)
    private val userClosed = AtomicBoolean(false)
    private val authRevoked = AtomicBoolean(false)
    private val connected = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val lastHeardAtMs = AtomicLong(0L)
    private val socketRef = AtomicReference<WebSocket?>(null)
    private val stateRef = AtomicReference(SocketSessionState.IDLE)
    private val lastErrorRef = AtomicReference<TransportException?>(null)

    @Volatile
    private var wsUrl: String? = null

    @Volatile
    private var token: DeviceToken? = null

    @Volatile
    private var useTls: Boolean = false

    @Volatile
    private var endpoint: PeerEndpoint? = null

    private var reconnectJob: Job? = null
    private var heartbeatJob: Job? = null
    private var helloJob: Job? = null
    private var sessionWaiter: CompletableDeferred<Unit>? = null
    private val peerHelloReceived = AtomicBoolean(false)
    private val authenticatedPeerId = AtomicReference<String?>(null)

    @Volatile
    var expectedPeerDeviceId: String? = null

    override fun bindExpectedPeer(deviceId: String?) {
        expectedPeerDeviceId = deviceId
    }

    val sessionState: SocketSessionState get() = stateRef.get()
    val lastError: TransportException? get() = lastErrorRef.get()
    val isAuthRevoked: Boolean get() = authRevoked.get()
    val reconnectAttempt: Int get() = reconnectPolicy.attempt

    override suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken) {
        connect(endpoint, token, tls = false)
    }

    suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken, tls: Boolean) {
        val scheme = if (tls) "wss" else "ws"
        AndroidCleartext.requireEndpoint(endpoint, scheme)
        val url = if (tls) endpoint.wssUrl else endpoint.wsUrl
        connectUrl(url, token, endpoint, tls)
    }

    suspend fun connect(wsUrl: String, token: DeviceToken) {
        connectUrl(wsUrl, token, endpoint = null, tls = wsUrl.startsWith("wss://"))
    }

    private suspend fun connectUrl(
        url: String,
        token: DeviceToken,
        endpoint: PeerEndpoint?,
        tls: Boolean
    ) {
        cleartext.assertAllowed(url)
        AndroidCleartext.rejectQueryToken(url)
        mutex.withLock {
            disconnectLocked(notify = false)
            this.wsUrl = url
            this.token = token
            this.endpoint = endpoint
            this.useTls = tls
            userClosed.set(false)
            authRevoked.set(false)
            running.set(true)
            reconnectPolicy.reset()
            sessionWaiter = CompletableDeferred()
            setState(SocketSessionState.CONNECTING, null)
            openSocketLocked()
        }
        val waiter = sessionWaiter ?: throw TransportException.ConnectionFailed()
        try {
            withTimeout(connectTimeoutMs) { waiter.await() }
        } catch (error: Exception) {
            if (authRevoked.get()) throw TransportException.AuthRevoked()
            val last = lastErrorRef.get()
            if (last is TransportException.CleartextNotAllowed) throw last
            if (error is TransportException) throw error
            throw TransportException.ConnectionFailed(error)
        }
    }

    override suspend fun send(envelope: Envelope) {
        val socket = socketRef.get() ?: throw TransportException.NotConnected()
        if (!connected.get()) throw TransportException.NotConnected()
        val encoded = MacroidJson.format.encodeToString(Envelope.serializer(), envelope)
        val bytes = encoded.toByteArray(StandardCharsets.UTF_8).size
        if (bytes > maxFrameBytes) {
            throw TransportException.FrameTooLarge(bytes, maxFrameBytes)
        }
        if (!socket.send(encoded)) {
            throw TransportException.ConnectionFailed()
        }
    }

    override suspend fun disconnect() {
        mutex.withLock {
            disconnectLocked(notify = true)
        }
    }

    internal fun buildUpgradeRequest(url: String, token: DeviceToken): Request {
        cleartext.assertAllowed(url)
        AndroidCleartext.rejectQueryToken(url)
        return Request.Builder()
            .url(url)
            .header(OkHttpPairingClient.AUTHORIZATION, token.authorizationHeader)
            .build()
    }

    private fun openSocketLocked() {
        val url = wsUrl ?: return
        val deviceToken = token ?: return
        val gen = generation.incrementAndGet()
        connected.set(false)
        peerHelloReceived.set(false)
        authenticatedPeerId.set(null)
        socketRef.set(null)
        val request = buildUpgradeRequest(url, deviceToken)
        val listener = SessionListener(gen)
        // Publish the socket from onOpen so a synchronous open callback cannot
        // race sendHello against a null socketRef.
        val socket = connector.open(request, listener)
        socketRef.compareAndSet(null, socket)
    }

    private fun disconnectLocked(notify: Boolean) {
        userClosed.set(true)
        running.set(false)
        connected.set(false)
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        helloJob?.cancel()
        reconnectJob = null
        heartbeatJob = null
        helloJob = null
        socketRef.getAndSet(null)?.close(MacroidCloseCodes.NORMAL, "client disconnect")
        sessionWaiter?.cancel()
        sessionWaiter = null
        if (notify && !authRevoked.get()) {
            setState(SocketSessionState.DISCONNECTED, null)
        }
    }

    private fun onSocketOpen(gen: Int) {
        if (gen != generation.get() || !running.get()) return
        connected.set(true)
        reconnectPolicy.reset()
        lastHeardAtMs.set(nowMs())
        setState(SocketSessionState.CONNECTED, null)
        startHeartbeat(gen)
        sendHello(gen)
        sessionWaiter?.complete(Unit)
    }

    private fun onSocketText(gen: Int, webSocket: WebSocket, text: String) {
        if (gen != generation.get()) return
        val bytes = text.toByteArray(StandardCharsets.UTF_8).size
        if (bytes > maxFrameBytes) {
            lastErrorRef.set(TransportException.FrameTooLarge(bytes, maxFrameBytes))
            webSocket.close(MacroidCloseCodes.FRAME_TOO_LARGE, "frame too large")
            return
        }
        val envelope = try {
            MacroidJson.decodeEnvelope(text)
        } catch (_: Exception) {
            webSocket.close(MacroidCloseCodes.PROTOCOL_ERROR, "invalid envelope")
            return
        }
        if (envelope.version != PROTOCOL_VERSION) {
            webSocket.close(MacroidCloseCodes.PROTOCOL_ERROR, "unsupported version")
            return
        }
        if (!acceptAuthenticatedEnvelope(envelope, webSocket)) {
            return
        }
        lastHeardAtMs.set(nowMs())
        scope.launch {
            try {
                handleEnvelope(envelope)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val handlerError = TransportException.HandlerFailed()
                lastErrorRef.set(handlerError)
                stateListener?.onState(stateRef.get(), handlerError)
            }
        }
    }

    /**
     * PROTOCOL.md §3.3 / §5: first envelope MUST be `device.hello`, hello
     * `deviceId` MUST match `sourceDeviceId` and the paired Mac, and later
     * frames MUST keep that same `sourceDeviceId`.
     */
    private fun acceptAuthenticatedEnvelope(envelope: Envelope, webSocket: WebSocket): Boolean {
        if (!peerHelloReceived.get()) {
            if (envelope.type != MessageTypes.DEVICE_HELLO) {
                webSocket.close(MacroidCloseCodes.PROTOCOL_ERROR, "hello required")
                return false
            }
            val hello = try {
                MacroidJson.decodePayload<DeviceHello>(envelope.payload)
            } catch (_: Exception) {
                webSocket.close(MacroidCloseCodes.PROTOCOL_ERROR, "invalid hello")
                return false
            }
            if (hello.deviceId != envelope.sourceDeviceId) {
                webSocket.close(MacroidCloseCodes.UNAUTHORIZED, "hello device mismatch")
                return false
            }
            val expected = expectedPeerDeviceId
            if (expected != null && hello.deviceId != expected) {
                webSocket.close(MacroidCloseCodes.UNAUTHORIZED, "unpaired peer")
                return false
            }
            authenticatedPeerId.set(hello.deviceId)
            peerHelloReceived.set(true)
            return true
        }
        val peerId = authenticatedPeerId.get()
        if (peerId == null || envelope.sourceDeviceId != peerId) {
            webSocket.close(MacroidCloseCodes.UNAUTHORIZED, "source device mismatch")
            return false
        }
        return true
    }

    private fun onSocketBinary(gen: Int, webSocket: WebSocket) {
        if (gen != generation.get()) return
        webSocket.close(MacroidCloseCodes.PROTOCOL_ERROR, "binary frames reserved")
    }

    private fun onSocketClosed(gen: Int, code: Int) {
        if (gen != generation.get()) return
        connected.set(false)
        heartbeatJob?.cancel()
        helloJob?.cancel()
        socketRef.set(null)
        if (userClosed.get() || !running.get()) return
        if (MacroidCloseCodes.isAuthRevoked(code)) {
            authRevoked.set(true)
            running.set(false)
            val error = TransportException.AuthRevoked()
            lastErrorRef.set(error)
            sessionWaiter?.completeExceptionally(error)
            setState(SocketSessionState.AUTH_REVOKED, error)
            return
        }
        if (code == MacroidCloseCodes.FRAME_TOO_LARGE) {
            lastErrorRef.set(
                TransportException.FrameTooLarge(maxFrameBytes + 1, maxFrameBytes)
            )
        }
        scheduleReconnect()
    }

    private fun onSocketFailure(gen: Int, response: Response?, t: Throwable) {
        if (gen != generation.get()) return
        connected.set(false)
        heartbeatJob?.cancel()
        helloJob?.cancel()
        socketRef.set(null)
        if (response?.code == 401) {
            authRevoked.set(true)
            running.set(false)
            val error = TransportException.AuthRevoked()
            lastErrorRef.set(error)
            sessionWaiter?.completeExceptionally(error)
            setState(SocketSessionState.AUTH_REVOKED, error)
            return
        }
        val mapped = mapFailure(t)
        lastErrorRef.set(mapped)
        if (userClosed.get() || !running.get()) {
            sessionWaiter?.completeExceptionally(mapped)
            return
        }
        if (mapped is TransportException.CleartextNotAllowed) {
            running.set(false)
            sessionWaiter?.completeExceptionally(mapped)
            setState(SocketSessionState.DISCONNECTED, mapped)
            return
        }
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        if (!running.get() || userClosed.get() || authRevoked.get()) return
        setState(SocketSessionState.RECONNECTING, lastErrorRef.get())
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val delayMs = reconnectPolicy.nextDelayMs()
            sleeper(delayMs)
            if (!running.get() || userClosed.get() || authRevoked.get()) return@launch
            mutex.withLock {
                if (!running.get() || userClosed.get() || authRevoked.get()) return@withLock
                openSocketLocked()
            }
        }
    }

    private suspend fun handleEnvelope(envelope: Envelope) {
        when (envelope.type) {
            MessageTypes.PING -> {
                replyPong(envelope)
                router.dispatch(envelope)
            }
            MessageTypes.PONG -> router.dispatch(envelope)
            MessageTypes.DEVICE_HELLO -> {
                router.dispatch(envelope)
            }
            else -> router.dispatch(envelope)
        }
    }

    private fun replyPong(ping: Envelope) {
        val heartbeat = try {
            MacroidJson.decodePayload<Heartbeat>(ping.payload)
        } catch (_: Exception) {
            return
        }
        val payload = MacroidJson.format.encodeToJsonElement(
            Heartbeat.serializer(),
            Heartbeat(nonce = heartbeat.nonce, sentAt = utcNow())
        ).jsonObject
        val pong = Envelope(
            version = PROTOCOL_VERSION,
            id = newId(),
            type = MessageTypes.PONG,
            timestamp = utcNow(),
            sourceDeviceId = localDeviceId,
            payload = payload
        )
        scope.launch {
            try {
                send(pong)
            } catch (_: Exception) {
                // Socket may already be closing.
            }
        }
    }

    private fun sendHello(gen: Int) {
        val factory = helloFactory ?: return
        scope.launch {
            if (gen != generation.get() || !connected.get()) return@launch
            val hello = factory()
            val payload = MacroidJson.format.encodeToJsonElement(DeviceHello.serializer(), hello).jsonObject
            val envelope = Envelope(
                version = PROTOCOL_VERSION,
                id = newId(),
                type = MessageTypes.DEVICE_HELLO,
                timestamp = utcNow(),
                sourceDeviceId = localDeviceId,
                payload = payload
            )
            try {
                send(envelope)
            } catch (_: Exception) {
                return@launch
            }
            helloJob?.cancel()
            helloJob = scope.launch helloWait@{
                delay(helloTimeoutMs)
                if (gen != generation.get() || !connected.get()) return@helloWait
                if (!peerHelloReceived.get()) {
                    socketRef.get()?.close(MacroidCloseCodes.PROTOCOL_ERROR, "hello timeout")
                }
            }
        }
    }

    private fun startHeartbeat(gen: Int) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && gen == generation.get() && connected.get()) {
                delay(heartbeatIntervalMs)
                if (gen != generation.get() || !connected.get()) return@launch
                val silentFor = nowMs() - lastHeardAtMs.get()
                if (silentFor >= heartbeatTimeoutMs) {
                    lastErrorRef.set(TransportException.HeartbeatTimeout())
                    socketRef.get()?.close(MacroidCloseCodes.HEARTBEAT_TIMEOUT, "heartbeat timeout")
                    return@launch
                }
                sendPing()
            }
        }
    }

    private suspend fun sendPing() {
        val payload: JsonObject = MacroidJson.format.encodeToJsonElement(
            Heartbeat.serializer(),
            Heartbeat(nonce = newId(), sentAt = utcNow())
        ).jsonObject
        val ping = Envelope(
            version = PROTOCOL_VERSION,
            id = newId(),
            type = MessageTypes.PING,
            timestamp = utcNow(),
            sourceDeviceId = localDeviceId,
            payload = payload
        )
        try {
            send(ping)
        } catch (_: Exception) {
            // Heartbeat loop will notice a dead socket on the next tick.
        }
    }

    private fun mapFailure(t: Throwable): TransportException {
        if (t is TransportException) return t
        val text = t.message.orEmpty()
        if (text.contains("CLEARTEXT", ignoreCase = true)) {
            val host = endpoint?.host ?: wsUrl?.let {
                try {
                    AndroidCleartext.parse(it).host
                } catch (_: Exception) {
                    "this host"
                }
            } ?: "this host"
            return TransportException.CleartextNotAllowed(host, if (useTls) "wss" else "ws")
        }
        return TransportException.ConnectionFailed(t)
    }

    private fun setState(state: SocketSessionState, error: TransportException?) {
        stateRef.set(state)
        if (error != null) lastErrorRef.set(error)
        stateListener?.onState(state, error)
    }

    private inner class SessionListener(
        private val gen: Int
    ) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (gen == generation.get()) {
                socketRef.set(webSocket)
            }
            onSocketOpen(gen)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            onSocketText(gen, webSocket, text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            onSocketBinary(gen, webSocket)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            onSocketClosed(gen, code)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            onSocketFailure(gen, response, t)
        }
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 15_000L
        const val HEARTBEAT_TIMEOUT_MS = 45_000L
        const val HELLO_TIMEOUT_MS = 10_000L
        const val CONNECT_TIMEOUT_MS = 20_000L

        fun newId(): String = UUID.randomUUID().toString()

        fun utcNow(): String = Instant.now().toString().let { value ->
            if (value.endsWith("Z")) value else "${value}Z"
        }

        private fun nowMs(): Long = System.currentTimeMillis()
    }
}
