package dev.macroid.service

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import dev.macroid.R
import dev.macroid.clipboard.ClipboardPushReason

/**
 * Share-sheet target for `ACTION_SEND` `text/plain`. The user explicitly shares
 * text, so Macroid can push it to the paired Mac without a background clipboard read.
 */
class ShareClipboardActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MacroidRuntime.ensureInitialized(this)
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (text.isNullOrEmpty()) {
            Toast.makeText(this, getString(R.string.share_empty), Toast.LENGTH_SHORT).show()
        } else {
            MacroidRuntime.onExplicitText(text, ClipboardPushReason.SHARE_SHEET)
            Toast.makeText(this, getString(R.string.share_sent), Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
