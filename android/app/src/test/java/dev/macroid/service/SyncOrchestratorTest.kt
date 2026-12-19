package dev.macroid.service

import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.clipboard.ClipboardWriting
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardSnapshot
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.PairingRequest
import dev.macroid.protocol.PairingResponse
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.MacroidSocketClient
import dev.macroid.transport.PairingClient
import dev.macroid.transport.PeerEndpoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SyncOrchestratorTest {
    @Test
    fun pairConnectsAndPushSendsClipboardUpdate() = runBlocking {
        val pairing = FakePairingClient(healthy = true)
        val socket = FakeSocketClient()
        val writer = RecordingWriter()
        val orchestrator = orchestrator(pairing, socket, writer)

        orchestrator.pair(PeerEndpoint("my-mac.tailnet.ts.net"), "482917", useTls = false)
        assertEquals(ConnectionStatus.CONNECTED, orchestrator.status.value)

        val snapshot = ClipboardDigest.snapshot("hello")
        assertTrue(orchestrator.push(snapshot, ClipboardPushReason.QUICK_SETTINGS_TILE))
        assertEquals(1, socket.sent.size)
        assertEquals("clipboard.update", socket.sent.single().type)
    }

    @Test
    fun unreachableHealthMarksUnreachable() = runBlocking {
        val orchestrator = orchestrator(
            FakePairingClient(healthy = false),
            FakeSocketClient(),
            RecordingWriter()
        )
        val error = runCatching {
            orchestrator.pair(PeerEndpoint("my-mac.tailnet.ts.net"), "482917", useTls = false)
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(ConnectionStatus.UNREACHABLE, orchestrator.status.value)
    }

    @Test
    fun pauseDisconnectsAndResumeReconnects() = runBlocking {
        val socket = FakeSocketClient()
        val orchestrator = orchestrator(FakePairingClient(healthy = true), socket, RecordingWriter())
        orchestrator.pair(PeerEndpoint("my-mac.tailnet.ts.net"), "482917", useTls = false)
        orchestrator.setPaused(true)
        assertEquals(ConnectionStatus.PAUSED, orchestrator.status.value)
        assertTrue(socket.disconnected)
        assertFalse(orchestrator.push(ClipboardDigest.snapshot("hello"), ClipboardPushReason.APP_FOCUS))
        orchestrator.setPaused(false)
        assertEquals(ConnectionStatus.CONNECTED, orchestrator.status.value)
    }

    @Test
    fun inboundSnapshotWritesClipboard() {
        val writer = RecordingWriter()
        val coordinator = ClipboardPushCoordinator()
        val orchestrator = SyncOrchestrator(
            pairingClient = FakePairingClient(healthy = true),
            socketClient = FakeSocketClient(),
            clipboardWriter = writer,
            coordinator = coordinator,
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        )
        val snapshot = ClipboardDigest.snapshot("from-mac")
        orchestrator.applyInbound(snapshot)
        assertEquals("from-mac", writer.last?.text)
        assertEquals(snapshot.sha256, coordinator.remoteAppliedHash)
    }

    private fun orchestrator(
        pairing: PairingClient,
        socket: MacroidSocketClient,
        writer: ClipboardWriting
    ) = SyncOrchestrator(
        pairingClient = pairing,
        socketClient = socket,
        clipboardWriter = writer,
        coordinator = ClipboardPushCoordinator(),
        localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    )
}

private class FakePairingClient(
    private val healthy: Boolean
) : PairingClient {
    override suspend fun health(endpoint: PeerEndpoint): Boolean = healthy

    override suspend fun pair(endpoint: PeerEndpoint, request: PairingRequest): PairingResponse {
        return PairingResponse(
            deviceToken = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA",
            peerDeviceId = "11111111-1111-4111-8111-111111111111",
            peerDeviceName = "My Mac",
            wsUrl = "ws://my-mac.tailnet.ts.net:17490/v1/ws"
        )
    }

    override suspend fun unpair(endpoint: PeerEndpoint, token: DeviceToken) = Unit
}

private class FakeSocketClient : MacroidSocketClient {
    val sent = mutableListOf<Envelope>()
    var disconnected = false

    override suspend fun connect(endpoint: PeerEndpoint, token: DeviceToken) {
        disconnected = false
    }

    override suspend fun send(envelope: Envelope) {
        sent += envelope
    }

    override suspend fun disconnect() {
        disconnected = true
    }
}

private class RecordingWriter : ClipboardWriting {
    var last: ClipboardSnapshot? = null
    override fun write(snapshot: ClipboardSnapshot) {
        last = snapshot
    }
}
