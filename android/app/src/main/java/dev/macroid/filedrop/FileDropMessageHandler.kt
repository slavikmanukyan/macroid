package dev.macroid.filedrop

import dev.macroid.protocol.Envelope
import dev.macroid.protocol.FileDropAck
import dev.macroid.protocol.FileDropAccept
import dev.macroid.protocol.FileDropCancel
import dev.macroid.protocol.FileDropChunk
import dev.macroid.protocol.FileDropComplete
import dev.macroid.protocol.FileDropError
import dev.macroid.protocol.FileDropException
import dev.macroid.protocol.FileDropOffer
import dev.macroid.protocol.FileDeleteRequest
import dev.macroid.protocol.FileListRequest
import dev.macroid.protocol.FileListResult
import dev.macroid.protocol.FileMutateResult
import dev.macroid.protocol.FilePullRequest
import dev.macroid.protocol.FileRenameRequest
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
    private val onOutboundFinished: (FileDropOffer?) -> Unit = { _ -> },
    private val onList: (FileListRequest) -> FileListResult = {
        FileListResult(path = it.path, entries = emptyList(), error = "unsupported")
    },
    private val onPull: suspend (FilePullRequest) -> FileListResult? = { null },
    private val onRename: (FileRenameRequest) -> FileMutateResult = {
        FileMutateResult(path = it.path, ok = false, error = "unsupported")
    },
    private val onDelete: (FileDeleteRequest) -> FileMutateResult = {
        FileMutateResult(path = it.path, ok = false, error = "unsupported")
    },
    private val onAck: (FileDropAck) -> Unit = {},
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
            MessageTypes.FILE_DROP_ACK -> handleAck(envelope)
            MessageTypes.FILE_LIST -> handleList(envelope)
            MessageTypes.FILE_PULL -> handlePull(envelope)
            MessageTypes.FILE_RENAME -> handleRename(envelope)
            MessageTypes.FILE_DELETE -> handleDelete(envelope)
        }
    }

    suspend fun sendOffer(offer: FileDropOffer) = sendTyped(MessageTypes.FILE_DROP_OFFER, FileDropOffer.serializer(), offer)

    suspend fun sendAccept(accept: FileDropAccept) = sendTyped(MessageTypes.FILE_DROP_ACCEPT, FileDropAccept.serializer(), accept)

    suspend fun sendCancel(cancel: FileDropCancel) = sendTyped(MessageTypes.FILE_DROP_CANCEL, FileDropCancel.serializer(), cancel)

    suspend fun sendAck(ack: FileDropAck) = sendTyped(MessageTypes.FILE_DROP_ACK, FileDropAck.serializer(), ack)

    suspend fun pumpOutbound() {
        val offer = engine.outboundOffer
        while (true) {
            val chunk = engine.nextChunk() ?: break
            sendTyped(MessageTypes.FILE_DROP_CHUNK, FileDropChunk.serializer(), chunk)
            onProgress()
        }
        val complete = engine.completeMessage()
        sendTyped(MessageTypes.FILE_DROP_COMPLETE, FileDropComplete.serializer(), complete)
        onProgress()
        onOutboundFinished(offer)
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
        } catch (error: CancellationException) {
            throw error
        } catch (error: FileDropException) {
            onOutboundFinished(null)
            if (error.error == FileDropError.CANCELLED) {
                onFailed("The Mac declined the file.")
            } else {
                onFailed("File transfer failed after the peer responded.")
            }
        } catch (error: Exception) {
            onOutboundFinished(null)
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
            sendAck(FileDropAck(complete.transferId, saved.name))
            onSaved(saved, lastOffer)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            onFailed("The received file failed SHA-256 verification and was discarded.")
        }
    }

    private fun handleAck(envelope: Envelope) {
        val ack = runCatching { MacroidJson.decodePayload<FileDropAck>(envelope.payload) }.getOrNull() ?: return
        onAck(ack)
    }

    private suspend fun handleList(envelope: Envelope) {
        val request = runCatching { MacroidJson.decodePayload<FileListRequest>(envelope.payload) }.getOrNull()
            ?: FileListRequest(path = "")
        sendTyped(MessageTypes.FILE_LIST_RESULT, FileListResult.serializer(), onList(request))
    }

    private suspend fun handlePull(envelope: Envelope) {
        val request = runCatching { MacroidJson.decodePayload<FilePullRequest>(envelope.payload) }.getOrNull() ?: return
        val failure = onPull(request)
        if (failure != null) {
            sendTyped(MessageTypes.FILE_LIST_RESULT, FileListResult.serializer(), failure)
        }
    }

    private suspend fun handleRename(envelope: Envelope) {
        val request = runCatching { MacroidJson.decodePayload<FileRenameRequest>(envelope.payload) }.getOrNull()
            ?: return
        sendTyped(MessageTypes.FILE_MUTATE_RESULT, FileMutateResult.serializer(), onRename(request))
    }

    private suspend fun handleDelete(envelope: Envelope) {
        val request = runCatching { MacroidJson.decodePayload<FileDeleteRequest>(envelope.payload) }.getOrNull()
            ?: return
        sendTyped(MessageTypes.FILE_MUTATE_RESULT, FileMutateResult.serializer(), onDelete(request))
    }

    private fun handleCancel(envelope: Envelope) {
        val cancel = runCatching { MacroidJson.decodePayload<FileDropCancel>(envelope.payload) }.getOrNull() ?: return
        engine.handleCancel(cancel)
        onOutboundFinished(null)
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
