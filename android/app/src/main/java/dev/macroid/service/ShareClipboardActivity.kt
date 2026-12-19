package dev.macroid.service

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import dev.macroid.R
import dev.macroid.clipboard.ClipboardPushReason

/**
 * Share-sheet target. Text shares still push the clipboard. File shares
 * (`EXTRA_STREAM`) start a `file.drop` transfer to the paired Mac.
 */
class ShareClipboardActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MacroidRuntime.ensureInitialized(this)
        val stream = streamUri()
        if (stream != null) {
            if (!dev.macroid.filedrop.SharedUriPolicy.isAllowed(stream.scheme, stream.path)) {
                Toast.makeText(this, getString(R.string.share_empty), Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            MacroidRuntime.sendSharedFile(stream)
            Toast.makeText(this, getString(R.string.share_sending), Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (text.isNullOrEmpty()) {
            Toast.makeText(this, getString(R.string.share_empty), Toast.LENGTH_SHORT).show()
        } else {
            MacroidRuntime.onExplicitText(text, ClipboardPushReason.SHARE_SHEET)
            Toast.makeText(this, getString(R.string.share_sending), Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private fun streamUri(): Uri? {
        val intent = intent ?: return null
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }
}
