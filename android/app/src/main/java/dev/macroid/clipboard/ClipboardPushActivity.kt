package dev.macroid.clipboard

import android.app.Activity
import android.content.ClipboardManager
import android.os.Bundle
import dev.macroid.protocol.ClipboardDigest

/**
 * Brief transparent activity that gains focus, reads the clipboard, and finishes.
 * Used by the Quick Settings tile and the notification "Push Clipboard" action
 * because Android 10+ blocks [ClipboardManager.getPrimaryClip] unless the app
 * is focused or is the default IME.
 */
class ClipboardPushActivity : Activity() {
    private var pushed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || pushed) return
        pushed = true
        val clipboard = getSystemService(ClipboardManager::class.java)
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!text.isNullOrEmpty()) {
            val snapshot = ClipboardDigest.snapshot(text)
            ClipboardPushBus.publish(snapshot, reasonFromIntent())
        }
        finish()
    }

    private fun reasonFromIntent(): ClipboardPushReason {
        val raw = intent?.getStringExtra(EXTRA_REASON) ?: return ClipboardPushReason.APP_FOCUS
        return runCatching { ClipboardPushReason.valueOf(raw) }.getOrDefault(ClipboardPushReason.APP_FOCUS)
    }

    companion object {
        const val EXTRA_REASON = "dev.macroid.clipboard.PUSH_REASON"
    }
}

/** In-process bus so the service agent can subscribe without UI coupling. */
object ClipboardPushBus {
    @Volatile
    var listener: ((dev.macroid.protocol.ClipboardSnapshot, ClipboardPushReason) -> Unit)? = null

    fun publish(snapshot: dev.macroid.protocol.ClipboardSnapshot, reason: ClipboardPushReason) {
        listener?.invoke(snapshot, reason)
    }
}
