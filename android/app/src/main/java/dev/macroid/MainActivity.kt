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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import dev.macroid.service.FocusedClipboardCapture
import dev.macroid.service.MacroidRuntime
import dev.macroid.ui.NotificationPermissionPolicy
import dev.macroid.ui.navigation.MacroidNavHost
import dev.macroid.ui.theme.MacroidTheme

/**
 * Hosts Compose navigation and performs the focused clipboard check.
 * Unchanged clipboard bytes are not re-stamped; [MacroidRuntime] skips a
 * second APP_FOCUS push when the SHA-256 matches the last observed hash.
 */
open class MainActivity : ComponentActivity() {
    private var showNotificationRationale by mutableStateOf(false)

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

    private val storagePermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Listing still returns files Macroid can already read. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MacroidRuntime.ensureInitialized(this)
        refreshNotificationRationale()
        handlePairingIntent(intent)
        MacroidRuntime.startSyncService()
        MacroidRuntime.refreshShizuku()
        MacroidRuntime.refreshNotificationAccess()
        MacroidRuntime.filePickLauncher = { openDocument.launch(arrayOf("*/*")) }
        requestStorageAccessIfNeeded()
        enableEdgeToEdge()
        setContent {
            MacroidTheme {
                MacroidNavHost(
                    showNotificationRationale = showNotificationRationale,
                    onAllowNotifications = { requestNotificationPermissionAfterRationale() },
                    onDismissNotificationRationale = { dismissNotificationRationale() }
                )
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
        refreshNotificationRationale()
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

    private fun refreshNotificationRationale() {
        val granted = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            true
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        showNotificationRationale = NotificationPermissionPolicy.shouldShowRationale(
            sdkInt = Build.VERSION.SDK_INT,
            permissionGranted = granted,
            rationaleHandled = notificationRationaleHandled()
        )
    }

    private fun requestStorageAccessIfNeeded() {
        val needed = storagePermissions().filter { permission ->
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            storagePermission.launch(needed.toTypedArray())
        }
    }

    private fun storagePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun requestNotificationPermissionAfterRationale() {
        markNotificationRationaleHandled()
        showNotificationRationale = false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun dismissNotificationRationale() {
        markNotificationRationaleHandled()
        showNotificationRationale = false
    }

    private fun notificationRationaleHandled(): Boolean =
        getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_NOTIFICATION_RATIONALE, false)

    private fun markNotificationRationaleHandled() {
        getSharedPreferences(PREFS, MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIFICATION_RATIONALE, true)
            .apply()
    }

    companion object {
        private const val PREFS = "macroid.ui"
        private const val KEY_NOTIFICATION_RATIONALE = "notification_rationale_handled"
    }
}
