package dev.macroid.clipboard

/**
 * Snapshot of the system clipboard as observed by Macroid.
 *
 * [itemCount] is the platform clip item count. Callers MUST treat
 * `itemCount <= 0` as "no primary item" and MUST NOT index item 0.
 */
data class LocalClipboardImage(
    val bytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LocalClipboardImage) return false
        return mimeType == other.mimeType && width == other.width && height == other.height &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = bytes.contentHashCode()
}

data class LocalClipboardState(
    val itemCount: Int,
    val text: String?,
    val sensitive: Boolean,
    val originPackage: String? = null,
    val html: String? = null,
    val image: LocalClipboardImage? = null,
) {
    val hasPrimaryItem: Boolean get() = itemCount > 0
}

/**
 * Injectable clipboard seam. Production wraps [android.content.ClipboardManager];
 * JVM unit tests supply an in-memory fake so Robolectric is not required.
 */
interface ClipboardAccess {
    fun read(): LocalClipboardState
    /**
     * Full snapshot including any image payload. Production Android reads
     * decode images on a background dispatcher; fakes return [read].
     */
    suspend fun readSnapshot(): LocalClipboardState = read()
    fun writeText(text: String, sensitive: Boolean = false, html: String? = null)
    fun writeImage(bytes: ByteArray, mimeType: String, sensitive: Boolean = false) {}
    fun addChangeListener(listener: () -> Unit) {}
    fun removeChangeListener(listener: () -> Unit) {}
}

/** Guards `itemCount > 0` before any first-item access. */
object ClipboardText {
    fun coercePrimaryText(itemCount: Int, firstItemText: () -> CharSequence?): String? {
        if (itemCount <= 0) return null
        return firstItemText()?.toString()
    }
}

/**
 * API 33+ sensitive-clip detection. Checks
 * `ClipDescription.EXTRA_IS_SENSITIVE` and the
 * `android.content.extra.IS_SENSITIVE` fallback. Clips below API 33 are
 * not treated as sensitive by this flag.
 */
object SensitiveClipDetector {
    const val MIN_API = 33
    const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    const val CLIP_DESCRIPTION_EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    fun isSensitive(sdkInt: Int, extras: Map<String, *>?): Boolean {
        if (sdkInt < MIN_API) return false
        if (extras == null) return false
        if (booleanExtra(extras, CLIP_DESCRIPTION_EXTRA_IS_SENSITIVE)) return true
        if (booleanExtra(extras, EXTRA_IS_SENSITIVE)) return true
        return false
    }

    fun isSensitive(
        sdkInt: Int,
        extraIsSensitive: Boolean,
        fallbackIsSensitive: Boolean,
    ): Boolean {
        if (sdkInt < MIN_API) return false
        return extraIsSensitive || fallbackIsSensitive
    }

    private fun booleanExtra(extras: Map<String, *>, key: String): Boolean {
        return when (val value = extras[key]) {
            true, java.lang.Boolean.TRUE -> true
            else -> false
        }
    }
}
