package dev.macroid

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dev.macroid.service.FocusedClipboardCapture
import dev.macroid.service.MacroidRuntime
import dev.macroid.ui.navigation.MacroidNavHost
import dev.macroid.ui.theme.MacroidTheme

/**
 * Hosts Compose navigation and performs the focused clipboard check.
 * Unchanged clipboard bytes are not re-stamped; [MacroidRuntime] skips a
 * second APP_FOCUS push when the SHA-256 matches the last observed hash.
 */
open class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* The foreground service still starts; the notification may be hidden. */ }

    private val openDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            MacroidRuntime.sendFile(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MacroidRuntime.ensureInitialized(this)
        maybeRequestNotificationPermission()
        handlePairingIntent(intent)
        MacroidRuntime.startSyncService()
        MacroidRuntime.refreshShizuku()
        MacroidRuntime.refreshNotificationAccess()
        MacroidRuntime.filePickLauncher = { openDocument.launch(arrayOf("*/*")) }
        enableEdgeToEdge()
        setContent {
            MacroidTheme {
                MacroidNavHost()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePairingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (hasWindowFocus()) {
            checkFocusedClipboard()
        }
        MacroidRuntime.refreshShizuku()
        MacroidRuntime.refreshNotificationAccess()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            checkFocusedClipboard()
        }
    }

    private fun checkFocusedClipboard() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        val captured = FocusedClipboardCapture.readFocusedClip(
            context = this,
            clipboard = clipboard,
            syncSensitive = MacroidRuntime.syncSensitive(),
        )
        MacroidRuntime.onAppFocused(captured?.text, sensitive = captured?.sensitive == true)
        MacroidRuntime.onAppFocusedMedia()
    }

    private fun handlePairingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "macroid" && data.host == "pair") {
            MacroidRuntime.applyDeepLink(data.toString())
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
