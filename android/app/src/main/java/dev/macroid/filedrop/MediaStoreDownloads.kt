package dev.macroid.filedrop

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.macroid.protocol.FILE_DROP_CHUNK_BYTES
import dev.macroid.protocol.FileNameSanitizer
import dev.macroid.protocol.MAX_FILE_DROP_BYTES
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Saves a verified drop into the public Downloads collection via MediaStore. */
object MediaStoreDownloads {
    fun publish(context: Context, source: File, mimeType: String?): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, source.name)
            put(MediaStore.Downloads.MIME_TYPE, mimeType ?: "application/octet-stream")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            source.delete()
            return null
        }
        try {
            val output = resolver.openOutputStream(uri)
            if (output == null) {
                resolver.delete(uri, null, null)
                return null
            }
            output.use { stream ->
                source.inputStream().use { input -> input.copyTo(stream) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            if (error is CancellationException) throw error
            return null
        } finally {
            source.delete()
        }
    }

    fun copyUriToCache(context: Context, uri: Uri): File? {
        if (!SharedUriPolicy.isAllowed(uri.scheme, uri.path)) {
            return null
        }
        val resolver = context.contentResolver
        val display = queryDisplayName(context, uri) ?: "shared.bin"
        val sanitized = FileNameSanitizer.sanitize(display) ?: return null
        val dir = File(context.cacheDir, "filedrop-out").also { it.mkdirs() }
        val target = File(dir, sanitized)
        try {
            val input = resolver.openInputStream(uri) ?: return null
            input.use { stream ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(FILE_DROP_CHUNK_BYTES)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_FILE_DROP_BYTES) {
                            throw IOException("file exceeds maxFileDropBytes")
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            return target
        } catch (error: Exception) {
            target.delete()
            if (error is CancellationException) throw error
            return null
        }
    }

    fun queryDisplayName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment
    }

    fun publicDownloadsDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
}
