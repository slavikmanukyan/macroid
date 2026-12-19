package dev.macroid.shizuku

import android.content.ClipData
import android.content.Context
import android.os.Build
import androidx.annotation.Keep
import dev.macroid.clipboard.SensitiveClipDetector
import kotlin.system.exitProcess

/**
 * Shizuku UserService. Runs as shell (UID 2000) and therefore holds
 * READ_CLIPBOARD_IN_BACKGROUND. It never talks to Macroid app singletons;
 * clip text and sensitivity travel back over AIDL.
 */
@Keep
class ClipboardUserService : IClipboardUserService.Stub {
    @Keep
    constructor()

    @Keep
    constructor(@Suppress("UNUSED_PARAMETER") context: Context)

    private val hidden: HiddenClipboardBinder? by lazy {
        runCatching {
            HiddenClipboardBinder(
                sdkInt = Build.VERSION.SDK_INT,
                callingPackage = HiddenClipboardCompat.SHELL_PACKAGE,
                userId = currentUserId(),
                deviceId = HiddenClipboardCompat.DEFAULT_DEVICE_ID,
            )
        }.getOrNull()
    }

    @Volatile
    private var callback: IClipboardClipCallback? = null

    @Volatile
    private var watching = false

    private val listener = object : android.content.IOnPrimaryClipChangedListener.Stub() {
        override fun dispatchPrimaryClipChanged() {
            emitCurrentClip()
        }
    }

    override fun setCallback(callback: IClipboardClipCallback?) {
        this.callback = callback
    }

    override fun startWatching(): Boolean {
        if (watching) return true
        val clipboard = hidden ?: return false
        return runCatching { clipboard.addListener(listener) }
            .onSuccess { watching = true }
            .isSuccess
    }

    override fun stopWatching() {
        if (!watching) return
        watching = false
        runCatching { hidden?.removeListener(listener) }
    }

    override fun destroy() {
        stopWatching()
        callback = null
        exitProcess(0)
    }

    private fun emitCurrentClip() {
        val sink = callback ?: return
        val clip = runCatching { hidden?.getPrimaryClip() }.getOrNull()
        val itemCount = clip?.itemCount ?: 0
        if (clip == null || itemCount <= 0) {
            runCatching { sink.onPrimaryClip(null, false, 0) }
            return
        }
        val sensitive = isSensitive(clip)
        val text = primaryText(clip)
        if (!BinderClipPayload.canParcel(text)) return
        runCatching { sink.onPrimaryClip(text, sensitive, itemCount) }
    }

    private fun primaryText(clip: ClipData): String? {
        if (clip.itemCount <= 0) return null
        val item = clip.getItemAt(0)
        val direct = item.text?.toString()
        if (!direct.isNullOrEmpty()) return direct
        return item.htmlText
    }

    private fun isSensitive(clip: ClipData): Boolean {
        if (Build.VERSION.SDK_INT < SensitiveClipDetector.MIN_API) return false
        val extras = clip.description?.extras ?: return false
        val platform = extras.getBoolean(SensitiveClipDetector.CLIP_DESCRIPTION_EXTRA_IS_SENSITIVE, false)
        val fallback = extras.getBoolean(SensitiveClipDetector.EXTRA_IS_SENSITIVE, false)
        return SensitiveClipDetector.isSensitive(Build.VERSION.SDK_INT, platform, fallback)
    }

    companion object {
        private fun currentUserId(): Int = HiddenClipboardCompat.DEFAULT_USER_ID
    }
}
