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
import dev.macroid.R
import dev.macroid.clipboard.ClipboardPushActivity
import dev.macroid.clipboard.ClipboardPushReason

/**
 * Foreground `specialUse` service that holds the Tailscale WebSocket.
 *
 * Android 15 caps `dataSync` FGS at 6h/24h; a persistent clipboard socket is
 * declared as `specialUse` instead. See `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`.
 *
 * Android 10+: this service **may write** the system clipboard in the background
 * (Mac → Android). It **must not** call `ClipboardManager.getPrimaryClip()`
 * while unfocused. Android → Mac uses [ClipboardPushActivity] instead.
 *
 * `RECEIVE_BOOT_COMPLETED` is omitted until a BootReceiver is implemented.
 */
class ClipboardSyncService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channelId = "macroid-sync"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channelId, "Macroid", NotificationManager.IMPORTANCE_LOW)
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
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.sync_notification))
            .setSmallIcon(R.drawable.ic_launcher)
            .setOngoing(true)
            .addAction(0, getString(R.string.push_clipboard), pushPending)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }
}
