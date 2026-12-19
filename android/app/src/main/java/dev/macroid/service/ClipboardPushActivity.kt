package dev.macroid.service

import android.app.Activity
import android.content.ClipboardManager
import android.os.Bundle
import android.widget.Toast
import dev.macroid.R
import dev.macroid.clipboard.ClipboardPushReason

/**
 * Brief translucent activity that gains window focus, reads the clipboard, and
 * finishes. Android 10+ blocks [ClipboardManager.getPrimaryClip] unless the app
 * is focused or is the default IME, so the Quick Settings tile and notification
 * action launch this activity instead of reading from a background service.
 */
class ClipboardPushActivity : Activity() {
    private var pushed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MacroidRuntime.ensureInitialized(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || pushed) return
        pushed = true
        val clipboard = getSystemService(ClipboardManager::class.java)
        val captured = FocusedClipboardCapture.readFocusedClip(
            context = this,
            clipboard = clipboard,
            syncSensitive = MacroidRuntime.syncSensitive(),
        )
        val text = captured?.text
        MacroidRuntime.onExplicitText(
            text,
            reasonFromIntent(),
            sensitive = captured?.sensitive == true,
        ) { clipIsImage ->
            runOnUiThread {
                val message = if (clipIsImage) {
                    getString(R.string.push_clipboard_sent)
                } else if (text.isNullOrEmpty()) {
                    getString(R.string.push_clipboard_empty)
                } else {
                    getString(R.string.push_clipboard_sent)
                }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun reasonFromIntent(): ClipboardPushReason {
        val raw = intent?.getStringExtra(EXTRA_REASON) ?: return ClipboardPushReason.APP_FOCUS
        return runCatching { ClipboardPushReason.valueOf(raw) }
            .getOrDefault(ClipboardPushReason.APP_FOCUS)
    }

    companion object {
        const val EXTRA_REASON = "dev.macroid.service.PUSH_REASON"
    }
}
