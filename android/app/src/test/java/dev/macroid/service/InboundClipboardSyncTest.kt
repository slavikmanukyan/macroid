package dev.macroid.service

import dev.macroid.clipboard.ClipboardEngine
import dev.macroid.clipboard.ClipboardMessageHandler
import dev.macroid.clipboard.FakeClipboardAccess
import dev.macroid.protocol.ClipboardAck
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.ui.MacroidStateHolder
import dev.macroid.ui.SyncedClipboardItem
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InboundClipboardSyncTest {
    private val phone = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val mac = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"

    @Test
    fun sensitiveInboundIsNotWrittenAndDoesNotEnterRecentItems() = runBlocking {
        val fixture = fixture(syncSensitive = false)
        fixture.handler.handle(
            updateEnvelope(
                text = "secret",
                timestamp = "2026-12-19T13:00:01.000Z",
                sensitive = true,
            )
        )

        assertEquals(0, fixture.clipboard.writes)
        assertTrue(fixture.holder.state.value.recentItems.isEmpty())
        assertEquals(ClipboardEngine.STATUS_REJECTED, fixture.lastAck()?.status)
        assertEquals(ClipboardEngine.REASON_SENSITIVE_BLOCKED, fixture.lastAck()?.reason)
    }

    @Test
    fun staleLwwInboundIsNotWrittenAndDoesNotEnterRecentItems() = runBlocking {
        val fixture = fixture(syncSensitive = false)
        fixture.handler.handle(
            updateEnvelope(
                text = "newer-from-mac",
                timestamp = "2026-12-19T13:00:05.000Z",
            )
        )
        assertEquals(1, fixture.clipboard.writes)
        assertEquals(listOf("newer-from-mac"), fixture.holder.state.value.recentItems.map { it.text })

        fixture.handler.handle(
            updateEnvelope(
                text = "stale-from-mac",
                timestamp = "2026-12-19T13:00:01.000Z",
                messageId = "550e8400-e29b-41d4-a716-446655440001",
            )
        )

        assertEquals(1, fixture.clipboard.writes)
        assertEquals("newer-from-mac", fixture.clipboard.text)
        assertEquals(listOf("newer-from-mac"), fixture.holder.state.value.recentItems.map { it.text })
        assertEquals(ClipboardEngine.STATUS_REJECTED, fixture.lastAck()?.status)
        assertEquals(ClipboardEngine.REASON_STALE, fixture.lastAck()?.reason)
    }

    @Test
    fun appliedInboundWritesClipboardAndRecordsRecentItem() = runBlocking {
        val fixture = fixture(syncSensitive = false)
        fixture.handler.handle(
            updateEnvelope(
                text = "from-mac",
                timestamp = "2026-12-19T13:00:01.000Z",
            )
        )

        assertEquals(1, fixture.clipboard.writes)
        assertEquals("from-mac", fixture.clipboard.text)
        assertEquals(listOf("from-mac"), fixture.holder.state.value.recentItems.map { it.text })
        assertEquals(ClipboardEngine.STATUS_APPLIED, fixture.lastAck()?.status)
    }

    @Test
    fun sensitiveInboundIsAppliedAndMarkedWhenOptedIn() = runBlocking {
        val fixture = fixture(syncSensitive = true)
        fixture.handler.handle(
            updateEnvelope(
                text = "secret",
                timestamp = "2026-12-19T13:00:01.000Z",
                sensitive = true,
            )
        )

        assertEquals(1, fixture.clipboard.writes)
        assertEquals("secret", fixture.clipboard.text)
        assertTrue(fixture.clipboard.sensitive)
        assertEquals(ClipboardEngine.STATUS_APPLIED, fixture.lastAck()?.status)
    }

    private fun fixture(syncSensitive: Boolean): Fixture {
        val clipboard = FakeClipboardAccess()
        val engine = ClipboardEngine(
            clipboard = clipboard,
            localDeviceId = phone,
            clock = { Instant.parse("2026-12-19T13:00:00.000Z") },
        )
        engine.syncSensitive = syncSensitive
        val holder = MacroidStateHolder()
        val coordinator = ClipboardPushCoordinator()
        val sent = mutableListOf<Envelope>()
        val handler = ClipboardMessageHandler(
            engine = engine,
            localDeviceId = phone,
            send = { sent += it },
            onApplied = { update ->
                coordinator.noteRemoteApply(ClipboardDigest.snapshot(update.text))
                holder.addRecent(
                    SyncedClipboardItem(
                        text = update.text,
                        sha256 = update.sha256,
                        direction = "in",
                    )
                )
            },
            clock = { Instant.parse("2026-12-19T13:00:02.000Z") },
            idFactory = { "11111111-1111-4111-8111-111111111111" },
        )
        return Fixture(clipboard, holder, sent, handler)
    }

    private fun updateEnvelope(
        text: String,
        timestamp: String,
        sensitive: Boolean? = null,
        messageId: String = "550e8400-e29b-41d4-a716-446655440000",
    ): Envelope {
        val snapshot = ClipboardDigest.snapshot(text)
        val update = ClipboardUpdate(
            text = snapshot.text,
            sha256 = snapshot.sha256,
            byteLength = snapshot.byteLength,
            sensitive = sensitive,
        )
        return Envelope(
            id = messageId,
            type = MessageTypes.CLIPBOARD_UPDATE,
            timestamp = timestamp,
            sourceDeviceId = mac,
            payload = MacroidJson.format
                .encodeToJsonElement(ClipboardUpdate.serializer(), update)
                .jsonObject,
        )
    }

    private data class Fixture(
        val clipboard: FakeClipboardAccess,
        val holder: MacroidStateHolder,
        val sent: MutableList<Envelope>,
        val handler: ClipboardMessageHandler,
    ) {
        fun lastAck(): ClipboardAck? {
            val envelope = sent.lastOrNull() ?: return null
            return MacroidJson.decodePayload(envelope.payload)
        }
    }
}
