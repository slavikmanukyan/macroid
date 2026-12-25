package dev.macroid.filedrop

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dev.macroid.protocol.FILE_DROP_CHUNK_BYTES
import dev.macroid.protocol.FileBrowsePath
import dev.macroid.protocol.FileListEntry
import dev.macroid.protocol.FileListResult
import dev.macroid.protocol.FileMutateResult
import dev.macroid.protocol.FileNameSanitizer
import dev.macroid.protocol.MAX_FILE_DROP_BYTES
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * Lists and copies files the phone is willing to expose to the paired Mac.
 * Paths are relative browse paths such as `Downloads/notes.txt`. Traversal is rejected.
 */
class PhoneFileLibrary(private val context: Context) {
    fun list(rawPath: String): FileListResult {
        val path = FileBrowsePath.sanitize(rawPath)
            ?: return FileListResult(path = rawPath.take(FileBrowsePath.MAX_BYTES), entries = emptyList(), error = "invalid_path")
        if (path.isEmpty()) {
            return FileListResult(
                path = "",
                entries = FileBrowsePath.ROOTS.map { FileListEntry(name = it, directory = true) }
            )
        }
        val root = path.substringBefore('/')
        if (root !in FileBrowsePath.ROOTS) {
            return FileListResult(path = path, entries = emptyList(), error = "invalid_path")
        }
        val rest = path.substringAfter('/', missingDelimiterValue = "")
        val collected = linkedMapOf<String, FileListEntry>()
        mergeFilesystem(root, rest, collected)
        mergeMediaStore(root, rest, collected)
        val entries = collected.values
            .sortedWith(compareByDescending<FileListEntry> { it.directory }.thenBy { it.name.lowercase() })
            .take(MAX_ENTRIES)
        return FileListResult(path = path, entries = entries)
    }

    fun rename(rawPath: String, rawName: String): FileMutateResult {
        val path = mutablePath(rawPath) ?: return FileMutateResult(rawPath.take(FileBrowsePath.MAX_BYTES), ok = false, error = "invalid_path")
        val newName = FileNameSanitizer.sanitize(rawName)
            ?: return FileMutateResult(path, ok = false, error = "invalid_name")
        val parent = FileBrowsePath.parent(path)
        val newPath = FileBrowsePath.joining(parent, newName)
            ?: return FileMutateResult(path, ok = false, error = "invalid_name")
        if (newPath == path) return FileMutateResult(path, ok = true, newPath = path)
        if (exists(newPath)) return FileMutateResult(path, ok = false, error = "exists")
        val root = path.substringBefore('/')
        val rest = path.substringAfter('/')
        filesystemTarget(root, rest)?.let { source ->
            val dest = File(source.parentFile, newName)
            if (confined(publicDir(root) ?: return@let, dest) != null && source.renameTo(dest)) {
                return FileMutateResult(path, ok = true, newPath = newPath)
            }
        }
        mediaStoreUri(root, rest)?.let { uri ->
            return try {
                val values = android.content.ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
                }
                val updated = context.contentResolver.update(uri, values, null, null)
                if (updated > 0) FileMutateResult(path, ok = true, newPath = newPath)
                else FileMutateResult(path, ok = false, error = "permission")
            } catch (_: SecurityException) {
                FileMutateResult(path, ok = false, error = "permission")
            } catch (_: Exception) {
                FileMutateResult(path, ok = false, error = "failed")
            }
        }
        return FileMutateResult(path, ok = false, error = if (exists(path)) "permission" else "not_found")
    }

    fun delete(rawPath: String): FileMutateResult {
        val path = mutablePath(rawPath) ?: return FileMutateResult(rawPath.take(FileBrowsePath.MAX_BYTES), ok = false, error = "invalid_path")
        val root = path.substringBefore('/')
        val rest = path.substringAfter('/')
        filesystemTarget(root, rest)?.let { target ->
            val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
            if (deleted) return FileMutateResult(path, ok = true)
        }
        mediaStoreUri(root, rest)?.let { uri ->
            return try {
                val deleted = context.contentResolver.delete(uri, null, null)
                if (deleted > 0) FileMutateResult(path, ok = true)
                else FileMutateResult(path, ok = false, error = "permission")
            } catch (_: SecurityException) {
                FileMutateResult(path, ok = false, error = "permission")
            } catch (_: Exception) {
                FileMutateResult(path, ok = false, error = "failed")
            }
        }
        return FileMutateResult(path, ok = false, error = if (exists(path)) "permission" else "not_found")
    }

    fun copyForPull(rawPath: String): File? {
        val path = FileBrowsePath.sanitize(rawPath) ?: return null
        if (path.isEmpty() || !path.contains('/')) return null
        val root = path.substringBefore('/')
        if (root !in FileBrowsePath.ROOTS) return null
        val rest = path.substringAfter('/')
        val leaf = rest.substringAfterLast('/')
        if (FileNameSanitizer.sanitize(leaf) == null) return null
        filesystemFile(root, rest)?.let { file ->
            copyFileToCache(file)?.let { return it }
        }
        mediaStoreUri(root, rest)?.let { uri ->
            return copyContentUriToCache(uri, leaf)
        }
        return null
    }

    private fun mergeFilesystem(root: String, rest: String, into: MutableMap<String, FileListEntry>) {
        val dir = filesystemDir(root, rest) ?: return
        val children = dir.listFiles() ?: return
        for (child in children) {
            val name = FileNameSanitizer.sanitize(child.name) ?: continue
            if (child.isDirectory) {
                into[name] = FileListEntry(name = name, directory = true)
            } else if (child.isFile) {
                val size = child.length()
                if (size < 0 || size > MAX_FILE_DROP_BYTES) continue
                into[name] = FileListEntry(
                    name = name,
                    directory = false,
                    byteLength = size.toInt(),
                    modifiedAt = isoTimestamp(child.lastModified())
                )
            }
        }
    }

    private fun mergeMediaStore(root: String, rest: String, into: MutableMap<String, FileListEntry>) {
        val prefixes = mediaPrefixes(root, rest)
        for ((collection, prefix) in prefixes) {
            queryCollection(collection, prefix, into)
        }
    }

    private fun queryCollection(collection: Uri, prefix: String, into: MutableMap<String, FileListEntry>) {
        val projection = arrayOf(
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.RELATIVE_PATH
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("$prefix%")
        try {
            context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modifiedIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val relativeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val relative = normalizeRelative(if (relativeIdx >= 0) cursor.getString(relativeIdx) else null)
                    if (!relative.startsWith(prefix)) continue
                    val remainder = relative.removePrefix(prefix)
                    if (remainder.isEmpty()) {
                        val rawName = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        val name = FileNameSanitizer.sanitize(rawName ?: continue) ?: continue
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                        if (size < 0 || size > MAX_FILE_DROP_BYTES) continue
                        val modified = if (modifiedIdx >= 0) cursor.getLong(modifiedIdx) else 0L
                        into.putIfAbsent(
                            name,
                            FileListEntry(
                                name = name,
                                directory = false,
                                byteLength = size.toInt(),
                                modifiedAt = if (modified > 0) isoTimestamp(modified * 1000) else null
                            )
                        )
                    } else {
                        val folder = remainder.substringBefore('/').trim('/')
                        val name = FileNameSanitizer.sanitize(folder) ?: continue
                        into.putIfAbsent(name, FileListEntry(name = name, directory = true))
                    }
                }
            }
        } catch (_: SecurityException) {
            // Missing media permission: keep whatever the filesystem listing already found.
        }
    }

    private fun mediaStoreUri(root: String, rest: String): Uri? {
        val leaf = rest.substringAfterLast('/')
        val parentRest = rest.substringBeforeLast('/', missingDelimiterValue = "")
        val prefixes = mediaPrefixes(root, parentRest)
        for ((collection, prefix) in prefixes) {
            findUri(collection, prefix, leaf)?.let { return it }
        }
        return null
    }

    private fun findUri(collection: Uri, prefix: String, displayName: String): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf(displayName, "$prefix%")
        return try {
            context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val relativeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val relative = normalizeRelative(if (relativeIdx >= 0) cursor.getString(relativeIdx) else null)
                    if (relative == prefix && idIdx >= 0) {
                        return ContentUris.withAppendedId(collection, cursor.getLong(idIdx))
                    }
                }
                null
            }
        } catch (_: SecurityException) {
            null
        }
    }

    private fun filesystemDir(root: String, rest: String): File? {
        val base = publicDir(root) ?: return null
        val dir = if (rest.isEmpty()) base else File(base, rest)
        return confined(base, dir)?.takeIf { it.isDirectory }
    }

    private fun filesystemFile(root: String, rest: String): File? {
        val base = publicDir(root) ?: return null
        val file = File(base, rest)
        return confined(base, file)?.takeIf { it.isFile && it.canRead() }
    }

    private fun filesystemTarget(root: String, rest: String): File? {
        val base = publicDir(root) ?: return null
        val target = File(base, rest)
        return confined(base, target)?.takeIf { it.exists() }
    }

    private fun mutablePath(rawPath: String): String? {
        val path = FileBrowsePath.sanitize(rawPath) ?: return null
        if (path.isEmpty() || !path.contains('/')) return null
        val root = path.substringBefore('/')
        if (root !in FileBrowsePath.ROOTS) return null
        return path
    }

    private fun exists(path: String): Boolean {
        val root = path.substringBefore('/')
        val rest = path.substringAfter('/', missingDelimiterValue = "")
        if (filesystemTarget(root, rest) != null) return true
        return rest.isNotEmpty() && mediaStoreUri(root, rest) != null
    }

    private fun publicDir(root: String): File? {
        val type = when (root) {
            "Downloads" -> Environment.DIRECTORY_DOWNLOADS
            "Documents" -> Environment.DIRECTORY_DOCUMENTS
            "Pictures" -> Environment.DIRECTORY_PICTURES
            "Movies" -> Environment.DIRECTORY_MOVIES
            else -> return null
        }
        return Environment.getExternalStoragePublicDirectory(type)
    }

    private fun mediaPrefixes(root: String, rest: String): List<Pair<Uri, String>> {
        val suffix = if (rest.isEmpty()) "" else rest.trim('/') + "/"
        return when (root) {
            "Downloads" -> listOf(
                downloadsCollection() to "Download/$suffix"
            )
            "Documents" -> listOf(
                filesCollection() to "Documents/$suffix"
            )
            "Pictures" -> listOf(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "Pictures/$suffix",
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "DCIM/$suffix"
            )
            "Movies" -> listOf(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "Movies/$suffix",
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "DCIM/$suffix"
            )
            else -> emptyList()
        }
    }

    private fun downloadsCollection(): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri("external")
        }

    private fun filesCollection(): Uri = MediaStore.Files.getContentUri("external")

    private fun copyFileToCache(source: File): File? {
        if (!source.isFile || source.length() > MAX_FILE_DROP_BYTES) return null
        val sanitized = FileNameSanitizer.sanitize(source.name) ?: return null
        val dir = File(context.cacheDir, "filedrop-out").also { it.mkdirs() }
        val target = File(dir, sanitized)
        return try {
            source.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target
        } catch (_: Exception) {
            target.delete()
            null
        }
    }

    private fun copyContentUriToCache(uri: Uri, displayName: String): File? {
        if (!SharedUriPolicy.isAllowed(uri.scheme, uri.path)) return null
        val sanitized = FileNameSanitizer.sanitize(displayName) ?: return null
        val dir = File(context.cacheDir, "filedrop-out").also { it.mkdirs() }
        val target = File(dir, sanitized)
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(FILE_DROP_CHUNK_BYTES)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_FILE_DROP_BYTES) throw IOException("file exceeds maxFileDropBytes")
                        output.write(buffer, 0, read)
                    }
                }
            }
            target
        } catch (_: Exception) {
            target.delete()
            null
        }
    }

    private fun confined(base: File, candidate: File): File? {
        val basePath = base.canonicalFile.path
        val candidatePath = candidate.canonicalFile.path
        return if (candidatePath == basePath || candidatePath.startsWith(basePath + File.separator)) {
            candidate.canonicalFile
        } else {
            null
        }
    }

    private fun normalizeRelative(path: String?): String {
        if (path.isNullOrBlank()) return ""
        return if (path.endsWith("/")) path else "$path/"
    }

    private fun isoTimestamp(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).toString()

    companion object {
        const val MAX_ENTRIES = 500
    }
}
