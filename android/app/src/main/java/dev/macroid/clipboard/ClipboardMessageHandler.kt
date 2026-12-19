package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardAck
import dev.macroid.protocol.ClipboardRequest
import dev.macroid.protocol.ClipboardImage
import dev.macroid.protocol.ClipboardImageCancel
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageTypes
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * `clipboard` namespace handler. Malformed timestamps and oversized payloads
 * become structured [ClipboardAck]s; they never escape as uncaught exceptions.
 *
 * Inbound `clipboard.update` is applied only through [ClipboardEngine.applyInbound].
 * [onApplied] runs solely when that call returns `applied`.
 */
class ClipboardMessageHandler(
    private val engine: ClipboardEngine,
    private val localDeviceId: String,
    private val send: suspend (Envelope) -> Unit,
    private val clock: () -> Instant = Instant::now,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    private val onApplied: (ClipboardUpdate) -> Unit = {},
) : MessageHandling {
    override val namespace: String = NAMESPACE

    override suspend fun handle(envelope: Envelope) {
        when (envelope.type) {
            MessageTypes.CLIPBOARD_UPDATE -> handleUpdate(envelope)
            MessageTypes.CLIPBOARD_REQUEST -> handleRequest(envelope)
            MessageTypes.CLIPBOARD_ACK -> Unit
            MessageTypes.CLIPBOARD_IMAGE -> handleImage(envelope)
            MessageTypes.CLIPBOARD_IMAGE_CANCEL -> handleImageCancel(envelope)
            else -> Unit
        }
    }

    private suspend fun handleUpdate(envelope: Envelope) {
        val ack = try {
            val update = MacroidJson.decodePayload<ClipboardUpdate>(envelope.payload)
            val result = engine.applyInbound(
                messageId = envelope.id,
                timestamp = envelope.timestamp,
                sourceDeviceId = envelope.sourceDeviceId,
                update = update,
            )
            if (result.status == ClipboardEngine.STATUS_APPLIED) {
                onApplied(update)
            }
            result
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            ClipboardAck(
                messageId = envelope.id,
                status = ClipboardEngine.STATUS_REJECTED,
                reason = "invalid_payload",
            )
        }
        send(ackEnvelope(ack))
    }

    private suspend fun handleRequest(envelope: Envelope) {
        val request = runCatching {
            MacroidJson.decodePayload<ClipboardRequest>(envelope.payload)
        }.getOrElse { ClipboardRequest() }
        val mimeTypes = request.mimeTypes
        if (mimeTypes != null &&
            mimeTypes.none {
                it == ClipboardEngine.MIME_TEXT_PLAIN ||
                    it == "text/html" ||
                    it == "image/png" ||
                    it == "image/jpeg"
            }
        ) {
            return
        }
        val wantsImage = mimeTypes == null || mimeTypes.any { it == "image/png" || it == "image/jpeg" }
        if (wantsImage && peerSupportsImage()) {
            val image = engine.snapshotImageForRequest()
            if (image != null) {
                onImageRequest?.invoke(image)
                return
            }
        }
        val outbound = engine.snapshotForRequest() ?: return
        val update = if (peerSupportsHtml()) outbound.update else outbound.update.copy(
            html = null,
            htmlSha256 = null,
            htmlByteLength = null,
            rtf = null,
            rtfSha256 = null,
            rtfByteLength = null,
        )
        send(updateEnvelope(outbound.copy(update = update)))
    }

    var onImageRequest: (suspend (dev.macroid.protocol.PreparedClipboardImage) -> Unit)? = null
    var onImageApplied: ((ClipboardImage) -> Unit)? = null
    var onImageProgress: ((Float, String) -> Unit)? = null
    var peerSupportsImage: () -> Boolean = { true }
    var peerSupportsHtml: () -> Boolean = { true }

    private suspend fun handleImage(envelope: Envelope) {
        val ack = try {
            if (!peerSupportsImage()) {
                val rejected = ClipboardAck(envelope.id, ClipboardEngine.STATUS_REJECTED, ClipboardEngine.REASON_UNSUPPORTED_MIME)
                send(ackEnvelope(rejected))
                return
            }
            val image = MacroidJson.decodePayload<ClipboardImage>(envelope.payload)
            onImageProgress?.invoke(
                (image.chunkIndex + 1).toFloat() / image.chunkCount.coerceAtLeast(1).toFloat(),
                "Receiving image",
            )
            val result = engine.applyInboundImage(
                messageId = envelope.id,
                timestamp = envelope.timestamp,
                sourceDeviceId = envelope.sourceDeviceId,
                image = image,
            )
            if (result.status == ClipboardEngine.STATUS_APPLIED && image.chunkIndex == image.chunkCount - 1) {
                onImageApplied?.invoke(image)
            }
            result
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            ClipboardAck(envelope.id, ClipboardEngine.STATUS_REJECTED, "invalid_payload")
        }
        send(ackEnvelope(ack))
    }

    private fun handleImageCancel(envelope: Envelope) {
        val cancel = runCatching {
            MacroidJson.decodePayload<ClipboardImageCancel>(envelope.payload)
        }.getOrNull() ?: return
        engine.cancelImageTransfer(cancel.transferId)
        onImageProgress?.invoke(-1f, "")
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

    private fun updateEnvelope(outbound: ClipboardOutbound): Envelope {
        val payload = MacroidJson.format
            .encodeToJsonElement(ClipboardUpdate.serializer(), outbound.update)
            .jsonObject
        return Envelope(
            id = idFactory(),
            type = MessageTypes.CLIPBOARD_UPDATE,
            timestamp = outbound.stamp.timestamp,
            sourceDeviceId = outbound.stamp.sourceDeviceId,
            payload = payload,
        )
    }

    companion object {
        const val NAMESPACE = "clipboard"
    }
}
