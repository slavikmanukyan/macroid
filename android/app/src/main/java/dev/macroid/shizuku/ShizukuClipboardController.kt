package dev.macroid.shizuku

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * App-process owner of the optional Shizuku clipboard watcher. Starts only
 * when the user opts in; otherwise the existing tile / notification / share
 * / focus push paths remain the only Android → Mac senders.
 */
class ShizukuClipboardController(
    private val context: Context,
    private val onClip: (text: String?, sensitive: Boolean, itemCount: Int) -> Unit,
    private val onStatus: (ShizukuAutoSyncStatus) -> Unit,
) {
    private lateinit var gateway: AndroidShizukuGateway
    private lateinit var session: ShizukuClipboardSession

    @Volatile
    var status: ShizukuAutoSyncStatus = ShizukuAutoSyncStatus.DISABLED
        private set

    fun attach() {
        if (::session.isInitialized) return
        gateway = AndroidShizukuGateway(
            context = context.applicationContext,
            onConnected = { if (::session.isInitialized) session.onUserServiceConnected() },
            onDisconnected = { if (::session.isInitialized) session.onUserServiceDisconnected() },
        )
        session = ShizukuClipboardSession(
            gateway = gateway,
            userService = gateway,
            onClip = onClip,
            onStatus = { next ->
                status = next
                onStatus(next)
            },
        )
        session.start()
    }

    fun setEnabled(enabled: Boolean) {
        attach()
        session.setEnabled(enabled)
        if (enabled && session.status == ShizukuAutoSyncStatus.PERMISSION_REQUIRED) {
            session.requestPermission()
        }
    }

    fun requestPermission() {
        attach()
        session.requestPermission()
    }

    fun refresh() {
        if (::session.isInitialized) session.evaluate()
    }

    fun stop() {
        if (::session.isInitialized) session.stop()
    }

    fun launchShizukuManager(): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(AndroidShizukuGateway.SHIZUKU_PACKAGE)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_DOWNLOAD)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    companion object {
        const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"
    }
}
