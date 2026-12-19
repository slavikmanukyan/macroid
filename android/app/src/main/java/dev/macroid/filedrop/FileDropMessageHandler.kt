package dev.macroid.filedrop

import dev.macroid.protocol.Envelope
import dev.macroid.protocol.FileDropAccept
import dev.macroid.protocol.FileDropCancel
import dev.macroid.protocol.FileDropChunk
import dev.macroid.protocol.FileDropComplete
import dev.macroid.protocol.FileDropError
import dev.macroid.protocol.FileDropException
import dev.macroid.protocol.FileDropOffer
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.clipboard.ClipboardTimestamps
import dev.macroid.protocol.MessageTypes
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

class FileDropMessageHandler(
    private val engine: FileDropEngine,
    private val localDeviceId: String,
    private val send: suspend (Envelope) -> Unit,
    private val senderName: () -> String,
    private val onPending: (dev.macroid.protocol.PendingFileDrop) -> Unit,
    private val onProgress: () -> Unit,
    private val onSaved: (java.io.File, FileDropOffer?) -> Unit,
    private val onFailed: (String) -> Unit,
    private val onOutboundFinished: () -> Unit = {},
    private val clock: () -> Instant = Instant::now,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) : MessageHandling {
    override val namespace: String = NAMESPACE
    private var lastOffer: FileDropOffer? = null

    override suspend fun handle(envelope: Envelope) {
        when (envelope.type) {
            MessageTypes.FILE_DROP_OFFER -> handleOffer(envelope)
            MessageTypes.FILE_DROP_ACCEPT -> handleAccept(envelope)
            MessageTypes.FILE_DROP_CHUNK -> handleChunk(envelope)
            MessageTypes.FILE_DROP_COMPLETE -> handleComplete(envelope)
            MessageTypes.FILE_DROP_CANCEL -> handleCancel(envelope)
        }
    }

    suspend fun sendOffer(offer: FileDropOffer) = sendTyped(MessageTypes.FILE_DROP_OFFER, FileDropOffer.serializer(), offer)

    suspend fun sendAccept(accept: FileDropAccept) = sendTyped(MessageTypes.FILE_DROP_ACCEPT, FileDropAccept.serializer(), accept)

    suspend fun sendCancel(cancel: FileDropCancel) = sendTyped(MessageTypes.FILE_DROP_CANCEL, FileDropCancel.serializer(), cancel)

    suspend fun pumpOutbound() {
        while (true) {
            val chunk = engine.nextChunk() ?: break
            sendTyped(MessageTypes.FILE_DROP_CHUNK, FileDropChunk.serializer(), chunk)
            onProgress()
        }
        val complete = engine.completeMessage()
        sendTyped(MessageTypes.FILE_DROP_COMPLETE, FileDropComplete.serializer(), complete)
        onProgress()
    }

    private suspend fun handleOffer(envelope: Envelope) {
        val offer = runCatching { MacroidJson.decodePayload<FileDropOffer>(envelope.payload) }.getOrNull() ?: return
        lastOffer = offer
        try {
            val pending = engine.handleOffer(offer, senderName())
            onPending(pending)
        } catch (error: CancellationException) {
            throw error
        } catch (error: FileDropException) {
            val reason = when (error.error) {
                FileDropError.INVALID_FILENAME -> "invalid_filename"
                FileDropError.TOO_LARGE -> "too_large"
                FileDropError.BUSY -> "busy"
                else -> "rejected"
            }
            sendAccept(FileDropAccept(offer.transferId, accepted = false, resumeOffset = 0, reason = reason))
        }
    }

    private suspend fun handleAccept(envelope: Envelope) {
        val accept = runCatching { MacroidJson.decodePayload<FileDropAccept>(envelope.payload) }.getOrNull() ?: return
        try {
            engine.handleAccept(accept)
            onProgress()
            pumpOutbound()
            onOutboundFinished()
        } catch (error: CancellationException) {
            throw error
        } catch (error: FileDropException) {
            onOutboundFinished()
            if (error.error == FileDropError.CANCELLED) {
                onFailed("The Mac declined the file.")
            } else {
                onFailed("File transfer failed after the peer responded.")
            }
        } catch (error: Exception) {
            onOutboundFinished()
            onFailed("File transfer failed after the peer responded.")
        }
    }

    private suspend fun handleChunk(envelope: Envelope) {
        val chunk = runCatching { MacroidJson.decodePayload<FileDropChunk>(envelope.payload) }.getOrNull()
        if (chunk == null) {
            onFailed("A file chunk was invalid.")
            return
        }
        try {
            engine.handleChunk(chunk)
            onProgress()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            engine.cancelInbound("hash_mismatch")?.let { sendCancel(it) }
            onFailed("A file chunk failed integrity checks.")
        }
    }

    private suspend fun handleComplete(envelope: Envelope) {
        val complete = runCatching { MacroidJson.decodePayload<FileDropComplete>(envelope.payload) }.getOrNull()
        if (complete == null) {
            onFailed("The file checksum message was invalid.")
            return
        }
        try {
            val saved = engine.handleComplete(complete)
            onSaved(saved, lastOffer)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            onFailed("The received file failed SHA-256 verification and was discarded.")
        }
    }

    private fun handleCancel(envelope: Envelope) {
        val cancel = runCatching { MacroidJson.decodePayload<FileDropCancel>(envelope.payload) }.getOrNull() ?: return
        engine.handleCancel(cancel)
        onOutboundFinished()
        onProgress()
        onFailed("The peer cancelled the file transfer.")
    }

    private suspend fun <T> sendTyped(type: String, serializer: kotlinx.serialization.KSerializer<T>, payload: T) {
        val json = MacroidJson.format.encodeToJsonElement(serializer, payload).jsonObject
        send(
            Envelope(
                id = idFactory(),
                type = type,
                timestamp = ClipboardTimestamps.formatUtc(clock()),
                sourceDeviceId = localDeviceId,
                payload = json
            )
        )
    }

    companion object {
        const val NAMESPACE = "file"
    }
}
