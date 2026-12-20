package dev.macroid.service

import dev.macroid.filedrop.FileDropEngine
import dev.macroid.filedrop.FileDropStorage
import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.FileDropOffer
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.MacroidSocketClient
import dev.macroid.transport.PairingClient
import dev.macroid.transport.PeerEndpoint
import dev.macroid.protocol.PairingRequest
import dev.macroid.protocol.PairingResponse
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RuntimeSessionCleanupTest {
    private lateinit var root: File
    private lateinit var engine: FileDropEngine

    @Before
    fun setUp() {
        root = Files.createTempDirectory("macroid-unpair").toFile()
        val downloads = File(root, "Downloads").also { it.mkdirs() }
        val temp = File(root, "tmp").also { it.mkdirs() }
        engine = FileDropEngine(FileDropStorage(downloads, temp))
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun unpairCancelsInboundAndOutboundFileDrops() {
        val source = File(root, "notes.txt").also { it.writeText("hello") }
        engine.beginSend(source, mimeType = "text/plain")
        engine.handleOffer(
            FileDropOffer(
                transferId = "11111111-1111-4111-8111-111111111101",
                filename = "from-mac.txt",
                byteLength = 5,
                sha256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            ),
            "My Mac",
        )
        var shizukuStopped = false
        val cancels = RuntimeSessionCleanup.unpairLocalResources(engine) {
            shizukuStopped = true
        }
        assertEquals(2, cancels.size)
        assertNull(engine.outboundProgress)
        assertNull(engine.pendingIncoming)
        assertNull(engine.inboundProgress)
        assertTrue(shizukuStopped)
    }

    @Test
    fun mediaCapabilitiesFollowSyncMediaFlag() {
        val withMedia = RuntimeSessionCleanup.localCapabilities(syncMedia = true)
        val withoutMedia = RuntimeSessionCleanup.localCapabilities(syncMedia = false)
        assertEquals(DeviceHello.V11_CAPABILITIES, withMedia)
        assertEquals(DeviceHello.V1_CAPABILITIES, withoutMedia)
        assertTrue(withMedia.contains("clipboard.image"))
        assertTrue(withMedia.contains("clipboard.html"))
        assertFalse(withoutMedia.contains("clipboard.image"))
        assertFalse(withoutMedia.contains("clipboard.html"))
        assertTrue(withMedia.contains("screen.view"))
        assertTrue(withoutMedia.contains("screen.view"))
        assertTrue(withMedia.contains("terminal.shell"))
        assertTrue(withoutMedia.contains("terminal.shell"))
        assertTrue(withMedia.contains("screen.control"))
        assertTrue(withoutMedia.contains("screen.control"))
    }

    @Test
    fun mediaToggleRenegotiatesOnlyWhenPairedAndChanged() {
        assertTrue(
            RuntimeSessionCleanup.shouldRenegotiateHello(
                paired = true,
                syncEnabled = true,
                paused = false,
                previousSyncMedia = true,
                nextSyncMedia = false,
            )
        )
        assertFalse(
            RuntimeSessionCleanup.shouldRenegotiateHello(
                paired = true,
                syncEnabled = true,
                paused = false,
                previousSyncMedia = true,
                nextSyncMedia = true,
            )
        )
        assertFalse(
            RuntimeSessionCleanup.shouldRenegotiateHello(
                paired = false,
                syncEnabled = true,
                paused = false,
                previousSyncMedia = true,
                nextSyncMedia = false,
            )
        )
    }

    @Test
    fun setSyncMediaReconnectSendsAFreshSession() = runBlocking {
        val socket = CountingSocketClient()
        val orchestrator = SyncOrchestrator(
            pairingClient = HealthyPairingClient(),
            socketClient = socket,
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
        )
        orchestrator.pair(PeerEndpoint("my-mac.tailnet.ts.net"), "482917", useTls = false)
        assertEquals(1, socket.connectCount)
        RuntimeSessionCleanup.renegotiateHello(orchestrator)
        assertEquals(2, socket.connectCount)
        assertEquals(1, socket.disconnectCount)
        assertEquals(ConnectionStatus.CONNECTED, orchestrator.status.value)
    }
}

private class HealthyPairingClient : PairingClient {
    override suspend fun health(endpoint: PeerEndpoint): Boolean = true

    override suspend fun pair(endpoint: PeerEndpoint, request: PairingRequest): PairingResponse {
        return PairingResponse(
            deviceToken = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA",
            peerDeviceId = "11111111-1111-4111-8111-111111111111",
            peerDeviceName = "My Mac",
            wsUrl = "ws://my-mac.tailnet.ts.net:17490/v1/ws",
        )
    }

    override suspend fun unpair(endpoint: PeerEndpoint, token: DeviceToken) = Unit
}

private class CountingSocketClient : MacroidSocketClient {
    var connectCount = 0
        private set
    var disconnectCount = 0
        private set

    override suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken) {
        connectCount += 1
    }

    override suspend fun send(envelope: dev.macroid.protocol.Envelope) = Unit

    override suspend fun disconnect() {
        disconnectCount += 1
    }
}
