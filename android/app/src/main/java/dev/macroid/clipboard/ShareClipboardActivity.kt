package dev.macroid.clipboard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import dev.macroid.protocol.ClipboardDigest

/**
 * Share-sheet target (`ACTION_SEND` `text/plain`). The user explicitly shares
 * text, so no background clipboard read is required.
 */
class ShareClipboardActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (!text.isNullOrEmpty()) {
            ClipboardPushBus.publish(
                ClipboardDigest.snapshot(text),
                ClipboardPushReason.SHARE_SHEET
            )
        }
        finish()
    }
}
