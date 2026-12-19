package dev.macroid.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dev.macroid.ui.MainActivity
import dev.macroid.R
import dev.macroid.clipboard.ClipboardPushReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground `specialUse` service that holds the Tailscale WebSocket.
 *
 * Android 15 caps `dataSync` FGS; a persistent clipboard socket is declared as
 * `specialUse`. Android 10+: this service **may write** the system clipboard in
 * the background and **must not** call `ClipboardManager.getPrimaryClip()` while
 * unfocused. Android → Mac uses [ClipboardPushActivity] instead.
 *
 * `RECEIVE_BOOT_COMPLETED` stays omitted until a BootReceiver lands.
 */
class ClipboardSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        MacroidRuntime.ensureInitialized(this)
        MacroidRuntime.refreshShizuku()
        ensureChannel()
        startInForeground()
        scope.launch {
            MacroidRuntime.uiState.collect {
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, buildNotification())
            }
        }
        scope.launch {
            MacroidRuntime.orchestrator().connect()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MacroidRuntime.ensureInitialized(this)
        when (intent?.action) {
            ACTION_PAUSE -> scope.launch { MacroidRuntime.setPaused(true) }
            ACTION_RESUME -> scope.launch { MacroidRuntime.setPaused(false) }
        }
        startInForeground()
        return START_STICKY
    }

    override fun onTimeout(startId: Int) {
        handleTimeout()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun handleTimeout() {
        MacroidRuntime.onServiceTimeout()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startInForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pushIntent = Intent(this, ClipboardPushActivity::class.java).apply {
            putExtra(ClipboardPushActivity.EXTRA_REASON, ClipboardPushReason.NOTIFICATION_ACTION.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pushPending = PendingIntent.getActivity(
            this,
            2,
            pushIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val paused = MacroidRuntime.uiState.value.paused
        val pauseResumeAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val pauseResumeLabel = if (paused) {
            getString(R.string.resume_sync)
        } else {
            getString(R.string.pause_sync)
        }
        val pausePending = PendingIntent.getService(
            this,
            3,
            Intent(this, ClipboardSyncService::class.java).setAction(pauseResumeAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(MacroidRuntime.notificationStatusText())
            .setSmallIcon(R.drawable.ic_stat_macroid)
            .setOngoing(true)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.push_clipboard), pushPending)
            .addAction(0, pauseResumeLabel, pausePending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "macroid-sync"
        const val NOTIFICATION_ID = 1
        const val ACTION_PAUSE = "dev.macroid.service.PAUSE"
        const val ACTION_RESUME = "dev.macroid.service.RESUME"
    }
}
