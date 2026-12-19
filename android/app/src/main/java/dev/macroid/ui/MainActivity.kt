package dev.macroid.ui

import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.macroid.clipboard.ClipboardPushBus
import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.ui.navigation.MacroidNavHost
import dev.macroid.ui.theme.MacroidTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MacroidTheme {
                MacroidNavHost()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // App focus is a legal clipboard-read window on Android 10+.
        val clipboard = getSystemService(ClipboardManager::class.java)
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!text.isNullOrEmpty()) {
            ClipboardPushBus.publish(ClipboardDigest.snapshot(text), ClipboardPushReason.APP_FOCUS)
        }
    }
}
