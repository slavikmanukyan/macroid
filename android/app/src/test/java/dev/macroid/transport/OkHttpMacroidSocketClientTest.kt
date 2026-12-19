package dev.macroid.transport

import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MAX_FRAME_BYTES
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageRouter
import dev.macroid.protocol.MessageTypes
import kotlinx.coroutines.CancellationException
import dev.macroid.session.MacroidSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class OkHttpMacroidSocketClientTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clients = mutableListOf<OkHttpMacroidSocketClient>()

    @After
    fun tearDown() = runBlocking {
        clients.forEach { it.disconnect() }
        scope.cancel()
    }

    @Test
    fun upgradeSendsBearerHeaderAndNeverQueryToken() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val request = connector.requests.single()
        assertEquals("Bearer $FAKE_TOKEN", request.header("Authorization"))
        assertNull(request.url.query)
        assertFalse(request.url.toString().contains("access_token"))
        assertFalse(request.url.toString().contains(FAKE_TOKEN))
        assertEquals("/v1/ws", request.url.encodedPath)
        assertEquals(MAGIC_DNS, request.url.host)
    }

    @Test
    fun reconnectUsesBackoffAndResetsAfterHealthyOpen() = runBlocking {
        val delays = CopyOnWriteArrayList<Long>()
        val connector = FakeWebSocketConnector()
        val policy = ReconnectPolicy(jitterRatio = 0.0)
        val client = newClient(
            connector = connector,
            policy = policy,
            sleeper = { ms -> delays += ms }
        )
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        assertEquals(SocketSessionState.CONNECTED, client.sessionState)
        assertEquals(0, client.reconnectAttempt)

        connector.peerClose(1006, "dropped")
        waitUntil { connector.openCount.get() == 2 }
        assertEquals(listOf(1_000L), delays.toList())
        assertEquals(SocketSessionState.CONNECTED, client.sessionState)
        assertEquals(0, client.reconnectAttempt)

        connector.peerClose(1006, "dropped")
        waitUntil { connector.openCount.get() == 3 }
        assertEquals(listOf(1_000L, 1_000L), delays.toList())
    }

    @Test
    fun close4401StopsReconnectAndSurfacesAuthRevoked() = runBlocking {
        val delays = CopyOnWriteArrayList<Long>()
        val connector = FakeWebSocketConnector()
        val client = newClient(
            connector = connector,
            sleeper = { ms -> delays += ms }
        )
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        connector.peerClose(MacroidCloseCodes.UNAUTHORIZED, "revoked")
        waitUntil { client.sessionState == SocketSessionState.AUTH_REVOKED }
        kotlinx.coroutines.delay(50)
        assertEquals(1, connector.openCount.get())
        assertTrue(delays.isEmpty())
        assertTrue(client.isAuthRevoked)
        assertTrue(client.lastError is TransportException.AuthRevoked)
        assertFalse(MacroidCloseCodes.shouldReconnect(MacroidCloseCodes.UNAUTHORIZED))
    }

    @Test
    fun oversizedIncomingFrameCloses4420() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector, maxFrameBytes = 64)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val socket = connector.sockets.single()
        connector.deliver("x".repeat(65))
        waitUntil { socket.closeCode == MacroidCloseCodes.FRAME_TOO_LARGE }
        assertEquals(MacroidCloseCodes.FRAME_TOO_LARGE, socket.closeCode)
        assertTrue(client.lastError is TransportException.FrameTooLarge)
        assertEquals(MAX_FRAME_BYTES, 2_621_440)
    }

    @Test
    fun messageRouterDispatchesClipboardAndIgnoresUnknownTypes() = runBlocking {
        val received = CopyOnWriteArrayList<String>()
        val router = MessageRouter()
        router.register(object : MessageHandling {
            override val namespace: String = "clipboard"
            override suspend fun handle(envelope: Envelope) {
                received += envelope.type
            }
        })
        val connector = FakeWebSocketConnector()
        val client = newClient(connector, router = router)
        val session = MacroidSession(client, router)
        session.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))

        connector.deliver(helloJson())
        connector.deliver(clipboardUpdateJson())
        connector.deliver(clipboardAckJson())
        connector.deliver(unknownTypeJson())
        waitUntil { received.size == 2 }
        assertEquals(
            setOf(MessageTypes.CLIPBOARD_UPDATE, MessageTypes.CLIPBOARD_ACK),
            received.toSet()
        )
        session.disconnect()
    }

    @Test
    fun pingIsAnsweredWithPong() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val socket = connector.sockets.single()
        connector.deliver(helloJson())
        connector.deliver(pingJson())
        waitUntil { socket.sent.any { it.contains("\"type\":\"pong\"") } }
        val pong = socket.sent.first { it.contains("\"type\":\"pong\"") }
        val envelope = MacroidJson.decodeEnvelope(pong)
        assertEquals(MessageTypes.PONG, envelope.type)
        assertEquals(LOCAL_DEVICE_ID, envelope.sourceDeviceId)
        assertTrue(pong.contains("33333333-3333-4333-8333-333333333333"))
    }

    @Test
    fun throwingHandlerDoesNotCrashTheClient() = runBlocking {
        val router = MessageRouter()
        router.register(object : MessageHandling {
            override val namespace: String = "clipboard"
            override suspend fun handle(envelope: Envelope) {
                throw IllegalStateException("handler boom")
            }
        })
        val connector = FakeWebSocketConnector()
        val client = newClient(connector, router = router)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        connector.deliver(helloJson())
        connector.deliver(clipboardUpdateJson())
        waitUntil { client.lastError is TransportException.HandlerFailed }
        assertEquals(SocketSessionState.CONNECTED, client.sessionState)
        assertTrue(client.lastError is TransportException.HandlerFailed)
        assertFalse(client.lastError!!.message!!.contains("hello"))
    }

    @Test
    fun connectSendsDeviceHelloWhenFactoryIsWired() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(
            connector = connector,
            helloFactory = {
                DeviceHello(
                    deviceId = LOCAL_DEVICE_ID,
                    deviceName = "Android",
                    platform = "android",
                    appVersion = "0.1.0",
                    capabilities = DeviceHello.V1_CAPABILITIES
                )
            }
        )
        val session = MacroidSession(
            client = client,
            helloFactory = {
                DeviceHello(
                    deviceId = LOCAL_DEVICE_ID,
                    deviceName = "Android",
                    platform = "android",
                    appVersion = "0.1.0",
                    capabilities = DeviceHello.V1_CAPABILITIES
                )
            }
        )
        session.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val helloJson = connector.awaitDeviceHello()
        val hello = MacroidJson.decodeEnvelope(helloJson)
        assertEquals(MessageTypes.DEVICE_HELLO, hello.type)
        assertEquals(LOCAL_DEVICE_ID, hello.sourceDeviceId)
        session.disconnect()
    }

    @Test
    fun connectSendsDeviceHelloWhenOpenCallbackRunsBeforeSocketRefIsStored() = runBlocking {
        val immediateScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val connector = FakeWebSocketConnector()
        val client = OkHttpMacroidSocketClient(
            router = MessageRouter(),
            localDeviceId = LOCAL_DEVICE_ID,
            helloFactory = {
                DeviceHello(
                    deviceId = LOCAL_DEVICE_ID,
                    deviceName = "Android",
                    platform = "android",
                    appVersion = "0.1.0",
                    capabilities = DeviceHello.V1_CAPABILITIES
                )
            },
            connector = connector,
            reconnectPolicy = ReconnectPolicy(jitterRatio = 0.0),
            scope = immediateScope,
            sleeper = { },
            heartbeatIntervalMs = 60_000L,
            heartbeatTimeoutMs = 120_000L
        )
        clients += client
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val helloJson = connector.awaitDeviceHello()
        val hello = MacroidJson.decodeEnvelope(helloJson)
        assertEquals(MessageTypes.DEVICE_HELLO, hello.type)
        assertEquals(LOCAL_DEVICE_ID, hello.sourceDeviceId)
        client.disconnect()
        immediateScope.cancel()
    }

    @Test
    fun cancelledHandlerDoesNotSurfaceHandlerFailed() = runBlocking {
        val router = MessageRouter()
        router.register(object : MessageHandling {
            override val namespace: String = "clipboard"
            override suspend fun handle(envelope: Envelope) {
                throw CancellationException("session cancelled")
            }
        })
        val connector = FakeWebSocketConnector()
        val client = newClient(connector, router = router)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        connector.deliver(helloJson())
        connector.deliver(clipboardUpdateJson())
        kotlinx.coroutines.delay(50)
        assertEquals(SocketSessionState.CONNECTED, client.sessionState)
        assertFalse(client.lastError is TransportException.HandlerFailed)
    }

    @Test
    fun connectRejectsNonTailscaleWssUrl() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        try {
            client.connect("wss://example.com:17490/v1/ws", DeviceToken(FAKE_TOKEN))
            fail("expected NotTailscaleHost")
        } catch (error: TransportException.NotTailscaleHost) {
            assertEquals("example.com", error.host)
            assertEquals(0, connector.openCount.get())
        }
    }

    @Test
    fun connectRejectsQueryTokenUrl() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        try {
            client.connect(
                "ws://my-mac.tailnet.ts.net:17490/v1/ws?access_token=$FAKE_TOKEN",
                DeviceToken(FAKE_TOKEN)
            )
            fail("expected QueryTokenForbidden")
        } catch (error: TransportException.QueryTokenForbidden) {
            assertEquals(0, connector.openCount.get())
            assertFalse(error.message!!.contains(FAKE_TOKEN))
        }
    }

    private fun newClient(
        connector: FakeWebSocketConnector,
        router: MessageRouter = MessageRouter(),
        policy: ReconnectPolicy = ReconnectPolicy(jitterRatio = 0.0),
        sleeper: suspend (Long) -> Unit = { },
        maxFrameBytes: Int = MAX_FRAME_BYTES,
        helloFactory: (() -> DeviceHello)? = null
    ): OkHttpMacroidSocketClient {
        val client = OkHttpMacroidSocketClient(
            router = router,
            localDeviceId = LOCAL_DEVICE_ID,
            helloFactory = helloFactory,
            connector = connector,
            reconnectPolicy = policy,
            scope = scope,
            sleeper = sleeper,
            heartbeatIntervalMs = 60_000L,
            heartbeatTimeoutMs = 120_000L,
            maxFrameBytes = maxFrameBytes
        )
        clients += client
        return client
    }

    @Test
    fun clipboardBeforeHelloCloses4400() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val socket = connector.sockets.single()
        connector.deliver(clipboardUpdateJson())
        waitUntil { socket.closeCode == MacroidCloseCodes.PROTOCOL_ERROR }
        assertEquals(MacroidCloseCodes.PROTOCOL_ERROR, socket.closeCode)
    }

    @Test
    fun mismatchedHelloDeviceIdCloses4401() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        client.bindExpectedPeer(PEER_DEVICE_ID)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val socket = connector.sockets.single()
        connector.deliver(helloJson(deviceId = LOCAL_DEVICE_ID))
        waitUntil { socket.closeCode == MacroidCloseCodes.UNAUTHORIZED }
        assertEquals(MacroidCloseCodes.UNAUTHORIZED, socket.closeCode)
    }

    @Test
    fun spoofedSourceDeviceIdAfterHelloCloses4401() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val socket = connector.sockets.single()
        connector.deliver(helloJson())
        connector.deliver(pingJson(sourceDeviceId = LOCAL_DEVICE_ID))
        waitUntil { socket.closeCode == MacroidCloseCodes.UNAUTHORIZED }
        assertEquals(MacroidCloseCodes.UNAUTHORIZED, socket.closeCode)
    }

    @Test
    fun deeplyNestedJsonCloses4400() = runBlocking {
        val connector = FakeWebSocketConnector()
        val client = newClient(connector)
        client.connect(PeerEndpoint(MAGIC_DNS), DeviceToken(FAKE_TOKEN))
        val socket = connector.sockets.single()
        val nested = "{\"a\":".repeat(40) + "1" + "}".repeat(40)
        connector.deliver(nested)
        waitUntil { socket.closeCode == MacroidCloseCodes.PROTOCOL_ERROR }
        assertEquals(MacroidCloseCodes.PROTOCOL_ERROR, socket.closeCode)
    }

    private fun helloJson(deviceId: String = PEER_DEVICE_ID): String = """
        {"version":1,"id":"550e8400-e29b-41d4-a716-446655440010","type":"device.hello",
         "timestamp":"2026-12-19T13:00:00.000Z",
         "sourceDeviceId":"$deviceId",
         "payload":{"deviceId":"$deviceId","deviceName":"My Mac","platform":"macos",
           "appVersion":"0.1.0","protocolVersion":1,
           "capabilities":["clipboard.text"]}}
    """.trimIndent().replace("\n", "")

    private fun clipboardUpdateJson(): String = """
        {"version":1,"id":"550e8400-e29b-41d4-a716-446655440020","type":"clipboard.update",
         "timestamp":"2026-12-19T13:00:01.000Z",
         "sourceDeviceId":"$PEER_DEVICE_ID",
         "payload":{"mimeType":"text/plain","text":"hello",
           "sha256":"2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
           "byteLength":5}}
    """.trimIndent().replace("\n", "")

    private fun clipboardAckJson(): String = """
        {"version":1,"id":"550e8400-e29b-41d4-a716-446655440021","type":"clipboard.ack",
         "timestamp":"2026-12-19T13:00:01.020Z",
         "sourceDeviceId":"$PEER_DEVICE_ID",
         "payload":{"messageId":"550e8400-e29b-41d4-a716-446655440020","status":"applied"}}
    """.trimIndent().replace("\n", "")

    private fun unknownTypeJson(): String {
        val envelope = Envelope(
            id = "550e8400-e29b-41d4-a716-446655440099",
            type = "notification.post",
            timestamp = "2026-12-19T13:00:02.000Z",
            sourceDeviceId = PEER_DEVICE_ID,
            payload = buildJsonObject { put("title", "ignored") }
        )
        return MacroidJson.format.encodeToString(Envelope.serializer(), envelope)
    }

    private fun pingJson(sourceDeviceId: String = PEER_DEVICE_ID): String = """
        {"version":1,"id":"550e8400-e29b-41d4-a716-446655440000","type":"ping",
         "timestamp":"2026-12-19T13:00:00.000Z",
         "sourceDeviceId":"$sourceDeviceId",
         "payload":{"nonce":"33333333-3333-4333-8333-333333333333",
           "sentAt":"2026-12-19T13:00:00.000Z"}}
    """.trimIndent().replace("\n", "")
}
