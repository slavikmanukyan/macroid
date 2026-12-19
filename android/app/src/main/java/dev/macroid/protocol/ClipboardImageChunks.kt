package dev.macroid.protocol

import java.util.Base64
import java.util.UUID
import kotlin.math.ceil

data class PreparedClipboardImage(
    val bytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val sha256: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreparedClipboardImage) return false
        return sha256 == other.sha256 && mimeType == other.mimeType &&
            width == other.width && height == other.height && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = sha256.hashCode()
}

object ClipboardImageChunks {
    fun chunkCount(byteLength: Int, chunkSize: Int = MAX_IMAGE_CHUNK_BYTES): Int =
        maxOf(1, ceil(byteLength / chunkSize.toDouble()).toInt())

    fun split(
        image: PreparedClipboardImage,
        transferId: String = UUID.randomUUID().toString(),
        originApp: String? = null,
        sensitive: Boolean? = null,
        chunkSize: Int = MAX_IMAGE_CHUNK_BYTES,
    ): List<ClipboardImage> {
        require(image.bytes.isNotEmpty()) { "empty image" }
        require(image.bytes.size <= MAX_CLIPBOARD_IMAGE_BYTES) { "image too large" }
        val count = chunkCount(image.bytes.size, chunkSize)
        return (0 until count).map { index ->
            val start = index * chunkSize
            val end = minOf(image.bytes.size, start + chunkSize)
            val slice = image.bytes.copyOfRange(start, end)
            ClipboardImage(
                transferId = transferId,
                mimeType = image.mimeType,
                width = image.width,
                height = image.height,
                sha256 = image.sha256,
                byteLength = image.bytes.size,
                chunkIndex = index,
                chunkCount = count,
                chunkSha256 = ClipboardDigest.sha256(slice),
                chunkByteLength = slice.size,
                data = Base64.getEncoder().encodeToString(slice),
                originApp = originApp,
                sensitive = sensitive,
            )
        }
    }

    fun decodeChunk(image: ClipboardImage): ByteArray {
        val decoded = Base64.getDecoder().decode(image.data)
        require(decoded.size == image.chunkByteLength) { "chunk length mismatch" }
        require(ClipboardDigest.sha256(decoded) == image.chunkSha256) { "chunk hash mismatch" }
        require(image.mimeType == "image/png" || image.mimeType == "image/jpeg") { "unsupported mime" }
        require(image.chunkIndex in 0 until image.chunkCount) { "bad chunk index" }
        if (image.chunkCount == 1) {
            require(image.sha256 == image.chunkSha256 && image.byteLength == image.chunkByteLength)
        }
        return decoded
    }
}

class ClipboardImageAssembler {
    data class Transfer(
        val mimeType: String,
        val width: Int,
        val height: Int,
        val sha256: String,
        val byteLength: Int,
        val chunkCount: Int,
        val originApp: String?,
        val sensitive: Boolean?,
        val chunks: MutableMap<Int, ByteArray>,
        val timestamp: String,
        val sourceDeviceId: String,
    ) {
        val receivedCount: Int get() = chunks.size
        val isComplete: Boolean get() = chunks.size == chunkCount

        fun assembled(): ByteArray {
            val output = ByteArray(byteLength)
            var offset = 0
            for (index in 0 until chunkCount) {
                val chunk = chunks[index] ?: error("missing chunk $index")
                chunk.copyInto(output, offset)
                offset += chunk.size
            }
            require(offset == byteLength) { "assembled length mismatch" }
            require(ClipboardDigest.sha256(output) == sha256) { "image hash mismatch" }
            return output
        }
    }

    private val transfers = mutableMapOf<String, Transfer>()

    @Synchronized
    fun ingest(image: ClipboardImage, timestamp: String, sourceDeviceId: String): Transfer {
        val decoded = ClipboardImageChunks.decodeChunk(image)
        val existing = transfers[image.transferId]
        val transfer = existing ?: Transfer(
            mimeType = image.mimeType,
            width = image.width,
            height = image.height,
            sha256 = image.sha256,
            byteLength = image.byteLength,
            chunkCount = image.chunkCount,
            originApp = image.originApp,
            sensitive = image.sensitive,
            chunks = mutableMapOf(),
            timestamp = timestamp,
            sourceDeviceId = sourceDeviceId,
        )
        if (transfer.sha256 != image.sha256 || transfer.chunkCount != image.chunkCount) {
            transfers.remove(image.transferId)
            error("transfer metadata mismatch")
        }
        transfer.chunks[image.chunkIndex] = decoded
        transfers[image.transferId] = transfer
        if (transfer.isComplete) {
            transfers.remove(image.transferId)
        }
        return transfer
    }

    @Synchronized
    fun cancel(transferId: String) {
        transfers.remove(transferId)
    }
}
