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

@Serializable
data class FileDropAck(
    val transferId: String,
    val filename: String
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
    const val NAME_MAX_BYTES = 255

    fun sanitize(raw: String): String? {
        if (raw.any { it.isISOControl() || it.code == 0x7F }) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('/', '\\').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) return null
        var base = parts.lastOrNull() ?: return null
        if (base == "." || base == "..") return null
        if (base.any { it.isISOControl() }) return null
        if (base.contains('/') || base.contains('\\')) return null
        base = base.trimStart('.')
        if (base.isEmpty() || base == "." || base == "..") return null
        if (utf8ByteCount(base) > NAME_MAX_BYTES) return null
        if (isReservedName(base)) return null
        return base
    }

    fun isReservedName(filename: String): Boolean {
        val stem = filename.substringBefore('.').uppercase()
        return stem in RESERVED_NAMES
    }

    private val RESERVED_NAMES = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    fun collisionSafeName(filename: String, existing: Set<String>): String {
        val fitted = fitToNameMax(filename)
        if (fitted !in existing) return fitted
        val dot = fitted.lastIndexOf('.')
        val stem = if (dot > 0) fitted.substring(0, dot) else fitted
        val ext = if (dot > 0) fitted.substring(dot + 1) else ""
        var index = 1
        while (true) {
            val suffix = if (ext.isEmpty()) " ($index)" else " ($index).$ext"
            val candidate = fitStem(stem, suffix)
            if (candidate !in existing) return candidate
            index += 1
        }
    }

    fun utf8ByteCount(value: String): Int = value.toByteArray(Charsets.UTF_8).size

    private fun fitToNameMax(filename: String): String {
        if (utf8ByteCount(filename) <= NAME_MAX_BYTES) return filename
        return truncateUtf8(filename, NAME_MAX_BYTES)
    }

    private fun fitStem(stem: String, suffix: String): String {
        val suffixBytes = utf8ByteCount(suffix)
        val budget = (NAME_MAX_BYTES - suffixBytes).coerceAtLeast(1)
        val fittedStem = if (utf8ByteCount(stem) <= budget) stem else truncateUtf8(stem, budget)
        return fittedStem + suffix
    }

    private fun truncateUtf8(value: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        var end = value.length
        while (end > 0 && utf8ByteCount(value.substring(0, end)) > maxBytes) {
            end -= 1
        }
        return value.substring(0, end)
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
