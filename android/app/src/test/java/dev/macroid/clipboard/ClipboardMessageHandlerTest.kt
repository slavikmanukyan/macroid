package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardAck
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardMessageHandlerTest {
    private val phone = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val mac = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"

    @Test
    fun malformedTimestampProducesRejectedAckWithoutThrowing() = runBlocking {
        val clipboard = FakeClipboardAccess()
        val engine = ClipboardEngine(
            clipboard = clipboard,
            localDeviceId = phone,
            clock = { Instant.parse("2026-12-19T13:00:00.000Z") },
        )
        val sent = mutableListOf<Envelope>()
        val handler = ClipboardMessageHandler(
            engine = engine,
            localDeviceId = phone,
            send = { sent += it },
            clock = { Instant.parse("2026-12-19T13:00:01.000Z") },
            idFactory = { "11111111-1111-4111-8111-111111111111" },
        )

        val update = utf8("from-mac")
        val payload = MacroidJson.format
            .encodeToJsonElement(ClipboardUpdate.serializer(), update)
            .jsonObject
        handler.handle(
            Envelope(
                id = "550e8400-e29b-41d4-a716-446655440000",
                type = MessageTypes.CLIPBOARD_UPDATE,
                timestamp = "not-a-timestamp",
                sourceDeviceId = mac,
                payload = payload,
            )
        )

        assertEquals(1, sent.size)
        assertEquals(MessageTypes.CLIPBOARD_ACK, sent.single().type)
        val ack = MacroidJson.decodePayload<ClipboardAck>(sent.single().payload)
        assertEquals(ClipboardEngine.STATUS_REJECTED, ack.status)
        assertEquals(ClipboardEngine.REASON_INVALID_TIMESTAMP, ack.reason)
        assertEquals(0, clipboard.writes)
    }

    @Test
    fun tooLargeInboundAcksTooLarge() = runBlocking {
        val clipboard = FakeClipboardAccess()
        val engine = ClipboardEngine(clipboard, phone)
        val sent = mutableListOf<Envelope>()
        val handler = ClipboardMessageHandler(engine, phone, send = { sent += it })
        val update = utf8("a".repeat(1_048_577))
        val payload = MacroidJson.format
            .encodeToJsonElement(ClipboardUpdate.serializer(), update)
            .jsonObject
        handler.handle(
            Envelope(
                id = "550e8400-e29b-41d4-a716-446655440000",
                type = MessageTypes.CLIPBOARD_UPDATE,
                timestamp = "2026-12-19T13:00:01.000Z",
                sourceDeviceId = mac,
                payload = payload,
            )
        )
        val ack = MacroidJson.decodePayload<ClipboardAck>(sent.single().payload)
        assertEquals("rejected", ack.status)
        assertEquals("too_large", ack.reason)
        assertTrue(clipboard.writes == 0)
    }

    private fun utf8(text: String): ClipboardUpdate {
        val snapshot = ClipboardDigest.snapshot(text)
        return ClipboardUpdate(
            text = text,
            sha256 = snapshot.sha256,
            byteLength = snapshot.byteLength,
        )
    }
}
