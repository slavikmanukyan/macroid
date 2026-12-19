package dev.macroid.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.core.content.FileProvider
import dev.macroid.protocol.MAX_CLIPBOARD_IMAGE_BYTES
import dev.macroid.protocol.MAX_CLIPBOARD_IMAGE_DIMENSION
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/**
 * Real [ClipboardAccess] backed by [ClipboardManager]. Clipboard reads guard
 * `itemCount > 0` before `getItemAt(0)` and skip sensitive clips on API 33+.
 * Images are shared through a [FileProvider] content URI.
 */
class AndroidClipboardAccess(
    private val context: Context,
    private val clipboard: ClipboardManager =
        context.getSystemService(ClipboardManager::class.java),
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    var maxImageBytes: Int = MAX_CLIPBOARD_IMAGE_BYTES,
    var maxImageDimension: Int = MAX_CLIPBOARD_IMAGE_DIMENSION,
) : ClipboardAccess {
    private val listeners =
        mutableMapOf<() -> Unit, ClipboardManager.OnPrimaryClipChangedListener>()

    override fun read(): LocalClipboardState = readMetadata().state

    override suspend fun readSnapshot(): LocalClipboardState {
        val metadata = readMetadata()
        val image = if (!metadata.state.sensitive && metadata.state.itemCount > 0) {
            readImage(metadata.uri, metadata.description)
        } else {
            null
        }
        return metadata.state.copy(image = image)
    }

    private fun readMetadata(): ClipboardMetadata {
        val clip = clipboard.primaryClip
            ?: return ClipboardMetadata(
                state = LocalClipboardState(itemCount = 0, text = null, sensitive = false),
                uri = null,
                description = null,
            )
        val sensitive = isSensitiveClip(clip.description)
        val text = ClipboardText.coercePrimaryText(clip.itemCount) {
            clip.getItemAt(0).coerceToText(context)
        }
        val html = if (clip.itemCount > 0) clip.getItemAt(0).htmlText else null
        val uri = if (clip.itemCount > 0) clip.getItemAt(0).uri else null
        return ClipboardMetadata(
            state = LocalClipboardState(
                itemCount = clip.itemCount,
                text = text,
                sensitive = sensitive,
                html = html,
                image = null,
            ),
            uri = uri,
            description = clip.description,
        )
    }

    override fun writeText(text: String, sensitive: Boolean, html: String?) {
        val clip = if (!html.isNullOrBlank()) {
            ClipData.newHtmlText(CLIP_LABEL, text, html)
        } else {
            ClipData.newPlainText(CLIP_LABEL, text)
        }
        markSensitive(clip, sensitive)
        clipboard.setPrimaryClip(clip)
    }

    override fun writeImage(bytes: ByteArray, mimeType: String, sensitive: Boolean) {
        val directory = File(context.cacheDir, IMAGE_DIR).apply { mkdirs() }
        directory.listFiles()?.forEach { it.delete() }
        val extension = if (mimeType == "image/jpeg") "jpg" else "png"
        val file = File(directory, "clip.$extension")
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.clipboard", file)
        val clip = ClipData(
            ClipDescription(CLIP_LABEL, arrayOf(mimeType)),
            ClipData.Item(uri),
        )
        markSensitive(clip, sensitive)
        clipboard.setPrimaryClip(clip)
    }

    override fun addChangeListener(listener: () -> Unit) {
        val wrapped = ClipboardManager.OnPrimaryClipChangedListener { listener() }
        listeners[listener] = wrapped
        clipboard.addPrimaryClipChangedListener(wrapped)
    }

    override fun removeChangeListener(listener: () -> Unit) {
        val wrapped = listeners.remove(listener) ?: return
        clipboard.removePrimaryClipChangedListener(wrapped)
    }

    private suspend fun readImage(uri: Uri?, description: ClipDescription?): LocalClipboardImage? {
        if (uri == null) return null
        return ClipboardImageIo.runRead {
            val mime = description?.let { desc ->
                (0 until desc.mimeTypeCount).map { desc.getMimeType(it) }
                    .firstOrNull { it == "image/png" || it == "image/jpeg" || it.startsWith("image/") }
            } ?: context.contentResolver.getType(uri) ?: return@runRead null
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { readCapped(it, MAX_SOURCE_BYTES) }
            }.getOrNull()
            if (bytes == null) null else downscale(bytes, if (mime == "image/jpeg") "image/jpeg" else "image/png")
        }
    }

    private fun downscale(bytes: ByteArray, mimeType: String): LocalClipboardImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ByteArrayInputStream(bytes).use { BitmapFactory.decodeStream(it, null, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (!ClipboardImageIo.sourceWithinCaps(bytes.size, width, height)) return null
        val detected = detectMime(bytes) ?: mimeType
        if ((detected == "image/png" || detected == "image/jpeg") &&
            bytes.size <= maxImageBytes &&
            width <= maxImageDimension &&
            height <= maxImageDimension
        ) {
            return LocalClipboardImage(bytes, detected, width, height)
        }
        val longest = maxOf(width, height)
        var sample = 1
        while (longest / sample > maxImageDimension) {
            sample *= 2
        }
        val decoded = ByteArrayInputStream(bytes).use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } ?: return null
        val scaled = scaleToCap(decoded)
        val preferPng = mimeType == "image/png"
        val encoded = encode(scaled, preferPng) ?: return null
        if (encoded.second.size > maxImageBytes) {
            val jpeg = encode(scaled, preferPng = false) ?: return null
            if (jpeg.second.size > maxImageBytes) return null
            return LocalClipboardImage(jpeg.second, jpeg.first, scaled.width, scaled.height)
        }
        return LocalClipboardImage(encoded.second, encoded.first, scaled.width, scaled.height)
    }

    private fun scaleToCap(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxImageDimension) return bitmap
        val scale = maxImageDimension.toFloat() / longest.toFloat()
        val width = maxOf(1, (bitmap.width * scale).toInt())
        val height = maxOf(1, (bitmap.height * scale).toInt())
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun encode(bitmap: Bitmap, preferPng: Boolean): Pair<String, ByteArray>? {
        val stream = ByteArrayOutputStream()
        val ok = if (preferPng) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        } else {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, stream)
        }
        if (!ok) return null
        return (if (preferPng) "image/png" else "image/jpeg") to stream.toByteArray()
    }

    private fun markSensitive(clip: ClipData, sensitive: Boolean) {
        if (sensitive && sdkInt >= SensitiveClipDetector.MIN_API) {
            val extras = PersistableBundle()
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            extras.putBoolean(SensitiveClipDetector.EXTRA_IS_SENSITIVE, true)
            clip.description.extras = extras
        }
    }

    private fun isSensitiveClip(description: ClipDescription?): Boolean {
        if (sdkInt < SensitiveClipDetector.MIN_API || description == null) return false
        val extras = description.extras
        val extraFlag = extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        val fallbackFlag =
            extras?.getBoolean(SensitiveClipDetector.EXTRA_IS_SENSITIVE, false) == true
        return SensitiveClipDetector.isSensitive(sdkInt, extraFlag, fallbackFlag)
    }

    companion object {
        const val CLIP_LABEL = "macroid"
        const val IMAGE_DIR = "clipboard-images"
        const val MAX_SOURCE_BYTES = 32 * 1024 * 1024
        const val MAX_SOURCE_DIMENSION = 16_384

        internal fun readCapped(stream: InputStream, maxBytes: Int): ByteArray? {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }

        fun detectMime(bytes: ByteArray): String? {
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            ) {
                return "image/png"
            }
            if (bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            ) {
                return "image/jpeg"
            }
            return null
        }
    }
}

private data class ClipboardMetadata(
    val state: LocalClipboardState,
    val uri: Uri?,
    val description: ClipDescription?,
)
