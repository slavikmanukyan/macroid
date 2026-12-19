package dev.macroid.transport

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal const val FAKE_TOKEN = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
internal const val MAGIC_DNS = "my-mac.tailnet.ts.net"
internal const val LOCAL_DEVICE_ID = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
internal const val PEER_DEVICE_ID = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"

/**
 * Tiny HTTP/1.1 server for JVM unit tests. Android's unit-test compile
 * classpath does not include `com.sun.net.httpserver`, and MockWebServer is
 * not a Gradle dependency.
 */
internal class LocalHttpFixture(
    private val handler: (TestHttpExchange) -> Unit
) : AutoCloseable {
    private val server = ServerSocket()
    private val running = AtomicBoolean(true)
    private val executor = Executors.newCachedThreadPool()
    val port: Int
    val endpoint: PeerEndpoint
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return if (hostname == MAGIC_DNS) {
                    listOf(InetAddress.getByName("127.0.0.1"))
                } else {
                    Dns.SYSTEM.lookup(hostname)
                }
            }
        })
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    init {
        server.reuseAddress = true
        server.bind(InetSocketAddress("127.0.0.1", 0))
        port = server.localPort
        endpoint = PeerEndpoint(MAGIC_DNS, port)
        executor.execute {
            while (running.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                executor.execute { handle(socket) }
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            val input = BufferedInputStream(client.getInputStream())
            val headerBytes = readUntilHeadersEnd(input) ?: return
            val headerText = headerBytes.toString(StandardCharsets.US_ASCII)
            val lines = headerText.split("\r\n")
            val requestLine = lines.first().split(" ")
            val method = requestLine[0]
            val target = requestLine[1]
            val uri = URI(target)
            val headers = linkedMapOf<String, String>()
            for (line in lines.drop(1)) {
                if (line.isEmpty()) continue
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                headers[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
            val length = headers.entries.firstOrNull { it.key.equals("Content-Length", true) }?.value?.toIntOrNull() ?: 0
            val bodyBytes = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(bodyBytes, read, length - read)
                if (n < 0) break
                read += n
            }
            val body = bodyBytes.toString(StandardCharsets.UTF_8)
            requests += RecordedRequest(
                method = method,
                path = uri.path,
                query = uri.query,
                authorization = headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value,
                body = body
            )
            val exchange = TestHttpExchange(client, method, uri.path, uri.query, headers, body)
            handler(exchange)
        }
    }

    override fun close() {
        running.set(false)
        server.close()
        executor.shutdownNow()
    }
}

internal class TestHttpExchange(
    private val socket: Socket,
    val requestMethod: String,
    val path: String,
    val query: String?,
    val requestHeaders: Map<String, String>,
    val requestBody: String
) {
    fun respond(status: Int, body: String = "", headers: Map<String, String> = emptyMap()) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            409 -> "Conflict"
            429 -> "Too Many Requests"
            else -> "Error"
        }
        val out = StringBuilder()
        out.append("HTTP/1.1 $status $reason\r\n")
        headers.forEach { (key, value) -> out.append("$key: $value\r\n") }
        if (bytes.isNotEmpty()) {
            out.append("Content-Type: application/json\r\n")
        }
        out.append("Content-Length: ${bytes.size}\r\n")
        out.append("Connection: close\r\n\r\n")
        val headerBytes = out.toString().toByteArray(StandardCharsets.US_ASCII)
        socket.getOutputStream().write(headerBytes)
        if (bytes.isNotEmpty()) {
            socket.getOutputStream().write(bytes)
        }
        socket.getOutputStream().flush()
    }
}

internal data class RecordedRequest(
    val method: String,
    val path: String,
    val query: String?,
    val authorization: String?,
    val body: String
)

internal fun TestHttpExchange.respond(
    status: Int,
    body: String = "",
    headers: Map<String, String> = emptyMap()
) {
    this.respond(status, body, headers)
}

private fun readUntilHeadersEnd(input: BufferedInputStream): ByteArray? {
    val buffer = ByteArrayOutputStream()
    var match = 0
    while (true) {
        val next = input.read()
        if (next < 0) return if (buffer.size() == 0) null else buffer.toByteArray()
        buffer.write(next)
        match = when {
            next == '\r'.code && (match == 0 || match == 2) -> match + 1
            next == '\n'.code && (match == 1 || match == 3) -> match + 1
            else -> 0
        }
        if (match == 4) return buffer.toByteArray()
    }
}

internal class FakeWebSocket(
    private val request: Request,
    private val listener: WebSocketListener,
    private val onSend: (String) -> Unit = {},
) : WebSocket {
    val sent = CopyOnWriteArrayList<String>()
    private val sentSignals = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    @Volatile var closeCode: Int? = null
    @Volatile var closeReason: String? = null

    override fun request(): Request = request
    override fun queueSize(): Long = 0L
    override fun send(text: String): Boolean {
        if (closeCode != null) return false
        sent += text
        sentSignals.trySend(text)
        onSend(text)
        return true
    }

    suspend fun awaitSent(
        timeoutMs: Long = 15_000L,
        predicate: (String) -> Boolean,
    ): String {
        sent.firstOrNull(predicate)?.let { return it }
        return kotlinx.coroutines.withTimeout(timeoutMs) {
            while (true) {
                val text = sentSignals.receive()
                if (predicate(text)) return@withTimeout text
            }
            error("unreachable")
        }
    }
    override fun send(bytes: ByteString): Boolean = false
    override fun close(code: Int, reason: String?): Boolean {
        if (closeCode != null) return true
        closeCode = code
        closeReason = reason
        listener.onClosing(this, code, reason ?: "")
        listener.onClosed(this, code, reason ?: "")
        return true
    }
    override fun cancel() {
        closeCode = MacroidCloseCodes.NORMAL
    }
}

internal class FakeWebSocketConnector(
    private val autoOpen: Boolean = true
) : WebSocketConnector {
    val requests = CopyOnWriteArrayList<Request>()
    val sockets = CopyOnWriteArrayList<FakeWebSocket>()
    val openCount = AtomicInteger(0)
    @Volatile var lastListener: WebSocketListener? = null
    @Volatile var lastSocket: FakeWebSocket? = null

    val deviceHello = kotlinx.coroutines.CompletableDeferred<String>()

    override fun open(request: Request, listener: WebSocketListener): WebSocket {
        requests += request
        lastListener = listener
        val socket = FakeWebSocket(request, listener) { text ->
            if (text.contains("\"type\":\"device.hello\"")) {
                deviceHello.complete(text)
            }
        }
        sockets += socket
        lastSocket = socket
        openCount.incrementAndGet()
        if (autoOpen) {
            listener.onOpen(socket, switchingProtocols(request))
        }
        return socket
    }

    suspend fun awaitDeviceHello(timeoutMs: Long = 15_000L): String {
        return kotlinx.coroutines.withTimeout(timeoutMs) { deviceHello.await() }
    }

    fun openNow() {
        val socket = lastSocket ?: error("no socket")
        val listener = lastListener ?: error("no listener")
        listener.onOpen(socket, switchingProtocols(socket.request()))
    }

    fun deliver(text: String) {
        val socket = lastSocket ?: error("no socket")
        lastListener?.onMessage(socket, text)
    }

    fun peerClose(code: Int, reason: String = "") {
        val socket = lastSocket ?: error("no socket")
        lastListener?.onClosed(socket, code, reason)
    }

    fun fail(error: Throwable, response: Response? = null) {
        val socket = lastSocket ?: error("no socket")
        lastListener?.onFailure(socket, error, response)
    }
}

internal fun switchingProtocols(request: Request): Response {
    return Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(101)
        .message("Switching Protocols")
        .build()
}

internal fun unauthorizedUpgrade(request: Request): Response {
    return Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(401)
        .message("Unauthorized")
        .build()
}

internal suspend fun waitUntil(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (condition()) return
        kotlinx.coroutines.delay(10)
    }
    throw AssertionError("condition not met within ${timeoutMs}ms")
}
