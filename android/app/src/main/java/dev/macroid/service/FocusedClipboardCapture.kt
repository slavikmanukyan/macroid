package dev.macroid.service

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build

/**
 * Focused clipboard read used by [dev.macroid.MainActivity] and
 * [ClipboardPushActivity]. Guards `itemCount > 0` before indexing item 0 and
 * skips API 33+ sensitive clips unless [syncSensitive] is explicitly enabled.
 */
object FocusedClipboardCapture {
    const val MIN_SENSITIVE_API = 33
    const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    fun shouldReadPrimaryItem(itemCount: Int): Boolean = itemCount > 0

    fun isSensitiveClip(sdkInt: Int, extraIsSensitive: Boolean): Boolean {
        if (sdkInt < MIN_SENSITIVE_API) return false
        return extraIsSensitive
    }

    fun shouldSkipSensitive(
        sdkInt: Int,
        extraIsSensitive: Boolean,
        syncSensitive: Boolean,
    ): Boolean {
        if (syncSensitive) return false
        return isSensitiveClip(sdkInt, extraIsSensitive)
    }

    /**
     * Returns clipboard text, or null when the clip is empty or a skipped
     * sensitive item. [firstItemText] is invoked only after the empty-clip
     * and sensitive guards pass.
     */
    fun capture(
        itemCount: Int,
        sdkInt: Int,
        extraIsSensitive: Boolean,
        syncSensitive: Boolean,
        firstItemText: () -> String?,
    ): String? {
        if (!shouldReadPrimaryItem(itemCount)) return null
        if (shouldSkipSensitive(sdkInt, extraIsSensitive, syncSensitive)) return null
        return firstItemText()
    }

    fun readFocusedText(
        context: Context,
        clipboard: ClipboardManager,
        syncSensitive: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): String? = readFocusedClip(context, clipboard, syncSensitive, sdkInt)?.text

    fun readFocusedClip(
        context: Context,
        clipboard: ClipboardManager,
        syncSensitive: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): FocusedClipboardClip? {
        val clip = clipboard.primaryClip ?: return null
        val sensitive = isSensitiveDescription(clip.description, sdkInt)
        val imageOnly = isImageOnly(
            hasImageType = clip.description?.hasMimeType("image/*") == true,
            itemText = if (clip.itemCount > 0) clip.getItemAt(0).text else null,
        )
        if (imageOnly && !shouldSkipSensitive(sdkInt, sensitive, syncSensitive)) {
            return FocusedClipboardClip(text = null, sensitive = sensitive, imageOnly = true)
        }
        val text = capture(
            itemCount = clip.itemCount,
            sdkInt = sdkInt,
            extraIsSensitive = sensitive,
            syncSensitive = syncSensitive,
        ) {
            clip.getItemAt(0).coerceToText(context)?.toString()
        } ?: return null
        return FocusedClipboardClip(text = text, sensitive = sensitive)
    }

    /** An image clip only coerces to its content:// address, which is useless on the Mac. */
    fun isImageOnly(hasImageType: Boolean, itemText: CharSequence?): Boolean =
        hasImageType && itemText.isNullOrBlank()

    fun isSensitiveDescription(description: ClipDescription?, sdkInt: Int): Boolean {
        if (sdkInt < MIN_SENSITIVE_API || description == null) return false
        val extras = description.extras ?: return false
        val platformFlag = extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false)
        val fallbackFlag = extras.getBoolean(EXTRA_IS_SENSITIVE, false)
        return platformFlag || fallbackFlag
    }
}

data class FocusedClipboardClip(
    val text: String?,
    val sensitive: Boolean,
    val imageOnly: Boolean = false,
)
