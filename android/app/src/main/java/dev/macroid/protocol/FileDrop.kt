package dev.macroid.protocol

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

@Serializable
data class FileDropOffer(
    val transferId: String,
    val filename: String,
    val byteLength: Int,
    val sha256: String,
    val mimeType: String? = null,
    val chunkSize: Int = FILE_DROP_CHUNK_BYTES
)

@Serializable
data class FileDropAccept(
    val transferId: String,
    val accepted: Boolean,
    val resumeOffset: Int = 0,
    val reason: String? = null
)

@Serializable
data class FileDropChunk(
    val transferId: String,
    val index: Int,
    val offset: Int,
    val byteLength: Int,
    val sha256: String,
    val data: String
) {
    fun decodedBytes(): ByteArray {
        val bytes = try {
            Base64.getDecoder().decode(data)
        } catch (_: IllegalArgumentException) {
            throw FileDropException(FileDropError.INVALID_CHUNK)
        }
        if (bytes.size != byteLength) throw FileDropException(FileDropError.BYTE_LENGTH_MISMATCH)
        if (FileDropDigest.sha256(bytes) != sha256) throw FileDropException(FileDropError.HASH_MISMATCH)
        return bytes
    }

    companion object {
        fun make(transferId: String, index: Int, offset: Int, bytes: ByteArray): FileDropChunk =
            FileDropChunk(
                transferId = transferId,
                index = index,
                offset = offset,
                byteLength = bytes.size,
                sha256 = FileDropDigest.sha256(bytes),
                data = Base64.getEncoder().encodeToString(bytes)
            )
    }
}

@Serializable
data class FileDropComplete(
    val transferId: String,
    val sha256: String,
    val byteLength: Int
)

@Serializable
data class FileDropCancel(
    val transferId: String,
    val reason: String? = null
)

object FileDropDigest {
    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256(file: java.io.File): Pair<String, Int> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0
        file.inputStream().use { input ->
            val buffer = ByteArray(FILE_DROP_CHUNK_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
                total += read
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        return hash to total
    }
}

object FileNameSanitizer {
    fun sanitize(raw: String): String? {
        if (raw.any { it.isISOControl() || it.code == 0x7F }) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('/', '\\').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) return null
        val base = parts.lastOrNull() ?: return null
        if (base == "." || base == "..") return null
        if (base.any { it.isISOControl() }) return null
        if (base.contains('/') || base.contains('\\')) return null
        if (base.length > 255) return null
        return base
    }

    fun collisionSafeName(filename: String, existing: Set<String>): String {
        if (filename !in existing) return filename
        val dot = filename.lastIndexOf('.')
        val stem = if (dot > 0) filename.substring(0, dot) else filename
        val ext = if (dot > 0) filename.substring(dot + 1) else ""
        var index = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$stem ($index)" else "$stem ($index).$ext"
            if (candidate !in existing) return candidate
            index += 1
        }
    }
}

enum class FileDropError {
    INVALID_FILENAME,
    TOO_LARGE,
    HASH_MISMATCH,
    BYTE_LENGTH_MISMATCH,
    INVALID_CHUNK,
    UNEXPECTED_OFFSET,
    UNKNOWN_TRANSFER,
    NOT_ACCEPTED,
    BUSY,
    CANCELLED,
    IO_FAILURE
}

class FileDropException(val error: FileDropError) : Exception(error.name)

data class FileDropProgress(
    val transferId: String,
    val filename: String,
    val bytesTransferred: Int,
    val byteLength: Int,
    val direction: String
) {
    val fraction: Float
        get() = if (byteLength <= 0) 1f else (bytesTransferred.toFloat() / byteLength.toFloat()).coerceAtMost(1f)
}

data class PendingFileDrop(
    val offer: FileDropOffer,
    val senderName: String,
    val sanitizedFilename: String
)

fun newTransferId(): String = UUID.randomUUID().toString()
