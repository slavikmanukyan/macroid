package dev.macroid.service

import dev.macroid.clipboard.ClipboardEngine
import dev.macroid.clipboard.ClipboardTimestamps
import dev.macroid.protocol.ClipboardAck
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * Applies inbound `clipboard.update` envelopes through [ClipboardEngine.applyInbound]
 * only. Rejected, stale, duplicate, and sensitive-blocked updates never write the
 * system clipboard and never enter recent-item bookkeeping.
 */
class InboundClipboardSync(
    private val engine: ClipboardEngine,
    private val coordinator: ClipboardPushCoordinator,
    private val localDeviceId: String,
    private val send: suspend (Envelope) -> Unit,
    private val onApplied: (ClipboardUpdate) -> Unit = {},
    private val clock: () -> Instant = Instant::now,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    suspend fun handle(envelope: Envelope) {
        if (envelope.type != MessageTypes.CLIPBOARD_UPDATE) return
        val ack = try {
            val update = MacroidJson.decodePayload<ClipboardUpdate>(envelope.payload)
            val result = engine.applyInbound(
                messageId = envelope.id,
                timestamp = envelope.timestamp,
                sourceDeviceId = envelope.sourceDeviceId,
                update = update,
            )
            if (result.status == ClipboardEngine.STATUS_APPLIED) {
                coordinator.noteRemoteApply(ClipboardDigest.snapshot(update.text))
                onApplied(update)
            }
            result
        } catch (_: Exception) {
            ClipboardAck(
                messageId = envelope.id,
                status = ClipboardEngine.STATUS_REJECTED,
                reason = "invalid_payload",
            )
        }
        send(ackEnvelope(ack))
    }

    private fun ackEnvelope(ack: ClipboardAck): Envelope {
        val payload = MacroidJson.format
            .encodeToJsonElement(ClipboardAck.serializer(), ack)
            .jsonObject
        return Envelope(
            id = idFactory(),
            type = MessageTypes.CLIPBOARD_ACK,
            timestamp = ClipboardTimestamps.formatUtc(clock()),
            sourceDeviceId = localDeviceId,
            payload = payload,
        )
    }
}
