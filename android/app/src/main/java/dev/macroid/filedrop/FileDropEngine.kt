package dev.macroid.filedrop

import dev.macroid.protocol.FILE_DROP_CHUNK_BYTES
import dev.macroid.protocol.FileDropAccept
import dev.macroid.protocol.FileDropCancel
import dev.macroid.protocol.FileDropChunk
import dev.macroid.protocol.FileDropComplete
import dev.macroid.protocol.FileDropDigest
import dev.macroid.protocol.FileDropError
import dev.macroid.protocol.FileDropException
import dev.macroid.protocol.FileDropOffer
import dev.macroid.protocol.FileDropProgress
import dev.macroid.protocol.FileNameSanitizer
import dev.macroid.protocol.MAX_FILE_DROP_BYTES
import dev.macroid.protocol.MAX_FILE_DROP_CHUNK_BYTES
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.PendingFileDrop
import java.io.File
import java.io.RandomAccessFile
import kotlinx.serialization.Serializable

data class FileDropStorage(
    val downloadsDirectory: File,
    val temporaryDirectory: File
)

/**
 * Chunked sender/receiver for `file.drop.*`. Incoming files are not written
 * until [acceptPending] after explicit user confirmation.
 */
class FileDropEngine(
    private val storage: FileDropStorage
) {
    init {
        cleanupStaleTemps()
    }
    private val lock = Any()
    private var pendingOffer: PendingFileDrop? = null
    private var inbound: InboundTransfer? = null
    private var outbound: OutboundTransfer? = null
    var lastSavedFile: File? = null
        private set

    val pendingIncoming: PendingFileDrop?
        get() = synchronized(lock) { pendingOffer }

    val inboundProgress: FileDropProgress?
        get() = synchronized(lock) {
            inbound?.let {
                FileDropProgress(
                    transferId = it.offer.transferId,
                    filename = it.sanitizedFilename,
                    bytesTransferred = it.bytesReceived,
                    byteLength = it.offer.byteLength,
                    direction = "in"
                )
            }
        }

    val outboundProgress: FileDropProgress?
        get() = synchronized(lock) {
            outbound?.let {
                FileDropProgress(
                    transferId = it.offer.transferId,
                    filename = it.offer.filename,
                    bytesTransferred = it.offset,
                    byteLength = it.offer.byteLength,
                    direction = "out"
                )
            }
        }

    val outboundOffer: FileDropOffer?
        get() = synchronized(lock) { outbound?.offer }

    fun beginSend(file: File, mimeType: String? = null, transferId: String = dev.macroid.protocol.newTransferId()): FileDropOffer =
        synchronized(lock) {
            if (outbound != null) throw FileDropException(FileDropError.BUSY)
            requireTransferId(transferId)
            val filename = FileNameSanitizer.sanitize(file.name)
                ?: throw FileDropException(FileDropError.INVALID_FILENAME)
            val (hash, length) = FileDropDigest.sha256(file)
            if (length > MAX_FILE_DROP_BYTES) throw FileDropException(FileDropError.TOO_LARGE)
            val offer = FileDropOffer(
                transferId = transferId,
                filename = filename,
                byteLength = length,
                sha256 = hash,
                mimeType = mimeType,
                chunkSize = FILE_DROP_CHUNK_BYTES
            )
            outbound = OutboundTransfer(offer, file, 0, false)
            offer
        }

    fun handleAccept(accept: FileDropAccept) = synchronized(lock) {
        val current = outbound ?: throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        if (current.offer.transferId != accept.transferId) {
            throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        }
        if (!accept.accepted) {
            outbound = null
            throw FileDropException(FileDropError.CANCELLED)
        }
        if (accept.resumeOffset < 0 || accept.resumeOffset > current.offer.byteLength) {
            throw FileDropException(FileDropError.UNEXPECTED_OFFSET)
        }
        current.accepted = true
        current.offset = accept.resumeOffset
    }

    fun nextChunk(): FileDropChunk? = synchronized(lock) {
        val current = outbound ?: throw FileDropException(FileDropError.NOT_ACCEPTED)
        if (!current.accepted) throw FileDropException(FileDropError.NOT_ACCEPTED)
        if (current.offset >= current.offer.byteLength) return null
        val remaining = current.offer.byteLength - current.offset
        val want = minOf(current.offer.chunkSize, remaining)
        val bytes = ByteArray(want)
        RandomAccessFile(current.file, "r").use { raf ->
            raf.seek(current.offset.toLong())
            val read = raf.read(bytes)
            if (read <= 0) throw FileDropException(FileDropError.IO_FAILURE)
            val slice = if (read == bytes.size) bytes else bytes.copyOf(read)
            val index = if (current.offer.chunkSize == 0) 0 else current.offset / current.offer.chunkSize
            val chunk = FileDropChunk.make(current.offer.transferId, index, current.offset, slice)
            current.offset += slice.size
            chunk
        }
    }

    fun completeMessage(): FileDropComplete = synchronized(lock) {
        val current = outbound ?: throw FileDropException(FileDropError.NOT_ACCEPTED)
        if (!current.accepted) throw FileDropException(FileDropError.NOT_ACCEPTED)
        if (current.offset != current.offer.byteLength) {
            throw FileDropException(FileDropError.UNEXPECTED_OFFSET)
        }
        val complete = FileDropComplete(current.offer.transferId, current.offer.sha256, current.offer.byteLength)
        outbound = null
        complete
    }

    fun cancelOutbound(reason: String = "user_cancelled"): FileDropCancel? = synchronized(lock) {
        val current = outbound ?: return null
        outbound = null
        FileDropCancel(current.offer.transferId, reason)
    }

    fun handleOffer(offer: FileDropOffer, senderName: String): PendingFileDrop = synchronized(lock) {
        requireTransferId(offer.transferId)
        if (offer.chunkSize !in 1..MAX_FILE_DROP_CHUNK_BYTES) {
            throw FileDropException(FileDropError.INVALID_CHUNK)
        }
        if (offer.byteLength < 0 || offer.byteLength > MAX_FILE_DROP_BYTES) {
            throw FileDropException(FileDropError.TOO_LARGE)
        }
        val sanitized = FileNameSanitizer.sanitize(offer.filename)
            ?: throw FileDropException(FileDropError.INVALID_FILENAME)
        val matchingInbound = inbound?.takeIf { matchesResume(it.offer, offer) }
        val matchingPending = pendingOffer?.takeIf { matchesResume(it.offer, offer) }
        if ((pendingOffer != null || inbound != null) && matchingInbound == null && matchingPending == null) {
            throw FileDropException(FileDropError.BUSY)
        }
        if (matchingInbound != null) {
            inbound = null
        }
        val pending = PendingFileDrop(offer, senderName, sanitized)
        pendingOffer = pending
        pending
    }

    fun decline(reason: String = "user_declined"): FileDropAccept = synchronized(lock) {
        val pending = pendingOffer ?: throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        pendingOffer = null
        FileDropAccept(pending.offer.transferId, accepted = false, resumeOffset = 0, reason = reason)
    }

    fun acceptPending(): FileDropAccept = synchronized(lock) {
        val pending = pendingOffer ?: throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        pendingOffer = null
        // Reject planted links before stale-temp cleanup can unlink them and
        // before any write that would follow the link.
        rejectSymlinkTemp(pending.offer.transferId)
        prepareDirectories()
        val part = partFile(pending.offer.transferId)
        val meta = metaFile(pending.offer.transferId)
        assertSafeFile(part, storage.temporaryDirectory)
        assertSafeFile(meta, storage.temporaryDirectory)
        var resume = 0
        val stored = loadMeta(meta)
        if (part.exists() && stored != null &&
            stored.sha256 == pending.offer.sha256 &&
            stored.byteLength == pending.offer.byteLength
        ) {
            val size = part.length().toInt()
            resume = if (size in 0..pending.offer.byteLength) size else {
                part.delete()
                0
            }
        } else {
            part.delete()
        }
        if (!java.nio.file.Files.exists(part.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            java.nio.file.Files.write(
                part.toPath(),
                ByteArray(0),
                java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE
            )
        }
        saveMeta(meta, TransferMeta(pending.offer.transferId, pending.sanitizedFilename, pending.offer.sha256, pending.offer.byteLength))
        inbound = InboundTransfer(pending.offer, pending.sanitizedFilename, part, meta, resume)
        FileDropAccept(pending.offer.transferId, accepted = true, resumeOffset = resume)
    }

    fun handleChunk(chunk: FileDropChunk) = synchronized(lock) {
        val current = inbound ?: throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        if (current.offer.transferId != chunk.transferId) {
            throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        }
        assertSafeFile(current.partFile, storage.temporaryDirectory)
        val bytes = chunk.decodedBytes()
        if (bytes.size > MAX_FILE_DROP_CHUNK_BYTES || bytes.size > current.offer.chunkSize) {
            throw FileDropException(FileDropError.INVALID_CHUNK)
        }
        if (chunk.offset != current.bytesReceived) {
            throw FileDropException(FileDropError.UNEXPECTED_OFFSET)
        }
        if (current.bytesReceived + bytes.size > current.offer.byteLength) {
            throw FileDropException(FileDropError.TOO_LARGE)
        }
        RandomAccessFile(current.partFile, "rw").use { raf ->
            raf.seek(current.bytesReceived.toLong())
            raf.write(bytes)
        }
        current.bytesReceived += bytes.size
    }

    fun handleComplete(complete: FileDropComplete): File = synchronized(lock) {
        val current = inbound ?: throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        if (current.offer.transferId != complete.transferId) {
            throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        }
        inbound = null
        try {
            if (complete.byteLength != current.offer.byteLength ||
                complete.sha256 != current.offer.sha256 ||
                current.bytesReceived != current.offer.byteLength
            ) {
                throw FileDropException(FileDropError.HASH_MISMATCH)
            }
            assertSafeFile(current.partFile, storage.temporaryDirectory)
            val (hash, length) = FileDropDigest.sha256(current.partFile)
            if (length != current.offer.byteLength || hash != current.offer.sha256) {
                throw FileDropException(FileDropError.HASH_MISMATCH)
            }
            prepareDirectories()
            val existing = storage.downloadsDirectory.list()?.toSet() ?: emptySet()
            val finalName = FileNameSanitizer.collisionSafeName(current.sanitizedFilename, existing)
            val destination = File(storage.downloadsDirectory, finalName)
            assertSafeFile(destination, storage.downloadsDirectory)
            if (destination.exists()) throw FileDropException(FileDropError.IO_FAILURE)
            if (!current.partFile.renameTo(destination)) {
                current.partFile.copyTo(destination, overwrite = false)
                current.partFile.delete()
            }
            current.metaFile.delete()
            lastSavedFile = destination
            destination
        } catch (error: Exception) {
            current.partFile.delete()
            current.metaFile.delete()
            throw error
        }
    }

    fun handleCancel(cancel: FileDropCancel) = synchronized(lock) {
        if (pendingOffer?.offer?.transferId == cancel.transferId) pendingOffer = null
        inbound?.let { current ->
            if (current.offer.transferId == cancel.transferId) {
                current.partFile.delete()
                current.metaFile.delete()
                inbound = null
            }
        }
        if (outbound?.offer?.transferId == cancel.transferId) outbound = null
    }

    fun cancelInbound(reason: String = "user_cancelled"): FileDropCancel? = synchronized(lock) {
        pendingOffer?.let { pending ->
            pendingOffer = null
            return FileDropCancel(pending.offer.transferId, reason)
        }
        val current = inbound ?: return null
        current.partFile.delete()
        current.metaFile.delete()
        inbound = null
        FileDropCancel(current.offer.transferId, reason)
    }

    fun pauseInboundOnDisconnect() = synchronized(lock) {
        inbound = null
        pendingOffer = null
    }

    fun resumeOfferIfNeeded(): FileDropOffer? = synchronized(lock) { outbound?.offer }

    private fun prepareDirectories() {
        storage.temporaryDirectory.mkdirs()
        storage.downloadsDirectory.mkdirs()
        cleanupStaleTemps()
    }

    fun cleanupStaleTemps(maxAgeMs: Long = STALE_TEMP_AGE_MS) {
        val files = storage.temporaryDirectory.listFiles() ?: return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        for (file in files) {
            val name = file.name
            if (!name.endsWith(".part") && !name.endsWith(".json")) continue
            if (java.nio.file.Files.isSymbolicLink(file.toPath())) {
                file.delete()
                continue
            }
            if (file.lastModified() in 1 until cutoff) {
                file.delete()
            }
        }
    }

    private fun rejectSymlinkTemp(transferId: String) {
        requireTransferId(transferId)
        val part = File(storage.temporaryDirectory, "$transferId.part")
        val meta = File(storage.temporaryDirectory, "$transferId.json")
        if (java.nio.file.Files.isSymbolicLink(part.toPath()) ||
            java.nio.file.Files.isSymbolicLink(meta.toPath())
        ) {
            throw FileDropException(FileDropError.IO_FAILURE)
        }
    }

    private fun partFile(transferId: String): File {
        requireTransferId(transferId)
        val file = File(storage.temporaryDirectory, "$transferId.part")
        assertSafeFile(file, storage.temporaryDirectory)
        return file
    }

    private fun metaFile(transferId: String): File {
        requireTransferId(transferId)
        val file = File(storage.temporaryDirectory, "$transferId.json")
        assertSafeFile(file, storage.temporaryDirectory)
        return file
    }

    private fun saveMeta(file: File, meta: TransferMeta) {
        assertSafeFile(file, storage.temporaryDirectory)
        file.writeText(MacroidJson.format.encodeToString(TransferMeta.serializer(), meta))
    }

    private fun loadMeta(file: File): TransferMeta? {
        if (!file.exists()) return null
        assertSafeFile(file, storage.temporaryDirectory)
        return runCatching {
            MacroidJson.format.decodeFromString(TransferMeta.serializer(), file.readText())
        }.getOrNull()
    }

    private fun requireTransferId(transferId: String) {
        if (!TRANSFER_ID_PATTERN.matches(transferId)) {
            throw FileDropException(FileDropError.UNKNOWN_TRANSFER)
        }
    }

    private fun matchesResume(current: FileDropOffer, offer: FileDropOffer): Boolean =
        current.transferId == offer.transferId &&
            current.sha256 == offer.sha256 &&
            current.byteLength == offer.byteLength

    private fun assertContained(file: File, root: File) {
        val rootPath = root.canonicalFile.toPath()
        val filePath = file.canonicalFile.toPath()
        if (!filePath.startsWith(rootPath) || filePath == rootPath) {
            throw FileDropException(FileDropError.IO_FAILURE)
        }
    }

    private fun assertSafeFile(file: File, root: File) {
        if (java.nio.file.Files.isSymbolicLink(file.toPath())) {
            throw FileDropException(FileDropError.IO_FAILURE)
        }
        assertContained(file, root)
    }

    private data class OutboundTransfer(
        val offer: FileDropOffer,
        val file: File,
        var offset: Int,
        var accepted: Boolean
    )

    private data class InboundTransfer(
        val offer: FileDropOffer,
        val sanitizedFilename: String,
        val partFile: File,
        val metaFile: File,
        var bytesReceived: Int
    )

    @Serializable
    private data class TransferMeta(
        val transferId: String,
        val filename: String,
        val sha256: String,
        val byteLength: Int
    )

    companion object {
        private val TRANSFER_ID_PATTERN =
            Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        private const val STALE_TEMP_AGE_MS = 86_400_000L
    }
}
