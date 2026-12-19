package dev.macroid.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import dev.macroid.clipboard.AndroidClipboardAccess
import dev.macroid.clipboard.ClipboardWriting
import dev.macroid.protocol.ClipboardSnapshot

/**
 * Writes inbound Mac clipboard text. A foreground service may call this on
 * Android 10+; reading still requires a focused activity.
 */
class AndroidClipboardWriter(
    context: Context
) : ClipboardWriting {
    private val appContext = context.applicationContext

    override fun write(snapshot: ClipboardSnapshot) {
        val clipboard = appContext.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("Macroid", snapshot.text))
    }

    fun writeImage(bytes: ByteArray, mimeType: String) {
        AndroidClipboardAccess(appContext).writeImage(bytes, mimeType)
    }
}
