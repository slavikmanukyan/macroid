package dev.macroid.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * Real [ClipboardAccess] backed by [ClipboardManager]. Clipboard reads guard
 * `itemCount > 0` before `getItemAt(0)` and skip sensitive clips on API 33+.
 */
class AndroidClipboardAccess(
    private val context: Context,
    private val clipboard: ClipboardManager =
        context.getSystemService(ClipboardManager::class.java),
    private val sdkInt: Int = Build.VERSION.SDK_INT,
) : ClipboardAccess {
    private val listeners =
        mutableMapOf<() -> Unit, ClipboardManager.OnPrimaryClipChangedListener>()

    override fun read(): LocalClipboardState {
        val clip = clipboard.primaryClip
            ?: return LocalClipboardState(itemCount = 0, text = null, sensitive = false)
        val sensitive = isSensitiveClip(clip.description)
        val text = ClipboardText.coercePrimaryText(clip.itemCount) {
            clip.getItemAt(0).coerceToText(context)
        }
        return LocalClipboardState(
            itemCount = clip.itemCount,
            text = text,
            sensitive = sensitive,
        )
    }

    override fun writeText(text: String, sensitive: Boolean) {
        val clip = ClipData.newPlainText(CLIP_LABEL, text)
        if (sensitive && sdkInt >= SensitiveClipDetector.MIN_API) {
            val extras = PersistableBundle()
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            extras.putBoolean(SensitiveClipDetector.EXTRA_IS_SENSITIVE, true)
            clip.description.extras = extras
        }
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
    }
}
