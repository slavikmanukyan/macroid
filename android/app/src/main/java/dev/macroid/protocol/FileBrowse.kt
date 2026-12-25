package dev.macroid.protocol

import kotlinx.serialization.Serializable

object FileBrowsePath {
    const val MAX_BYTES = 512
    val ROOTS = listOf("Downloads", "Documents", "Pictures", "Movies")

    fun sanitize(raw: String): String? {
        if (raw.any { it.isISOControl() || it.code == 0x7F }) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")) return null
        if (trimmed.contains('\\')) return null
        val parts = trimmed.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        val joined = parts.joinToString("/")
        if (joined.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
        return joined
    }

    fun parent(path: String): String {
        val sanitized = sanitize(path) ?: return ""
        if (sanitized.isEmpty()) return ""
        val slash = sanitized.lastIndexOf('/')
        return if (slash < 0) "" else sanitized.substring(0, slash)
    }

    fun joining(path: String, name: String): String? {
        val base = sanitize(path) ?: return null
        val leaf = FileNameSanitizer.sanitize(name) ?: return null
        return sanitize(if (base.isEmpty()) leaf else "$base/$leaf")
    }
}

@Serializable
data class FileListRequest(
    val path: String = ""
)

@Serializable
data class FileListEntry(
    val name: String,
    val directory: Boolean,
    val byteLength: Int? = null,
    val modifiedAt: String? = null
)

@Serializable
data class FileListResult(
    val path: String,
    val entries: List<FileListEntry>,
    val error: String? = null
)

@Serializable
data class FilePullRequest(
    val path: String
)

@Serializable
data class FileRenameRequest(
    val path: String,
    val newName: String
)

@Serializable
data class FileDeleteRequest(
    val path: String
)

@Serializable
data class FileMutateResult(
    val path: String,
    val ok: Boolean,
    val error: String? = null,
    val newPath: String? = null
)
