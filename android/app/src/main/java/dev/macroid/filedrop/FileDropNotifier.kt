package dev.macroid.filedrop

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import dev.macroid.R
import dev.macroid.service.FileDropActionReceiver

object FileDropNotifier {
    const val CHANNEL_ID = "macroid.filedrop"
    const val NOTIFICATION_ID = 17491

    fun showIncoming(context: Context, filename: String, byteLength: Int, senderName: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.file_drop_channel), NotificationManager.IMPORTANCE_HIGH)
        )
        val accept = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, FileDropActionReceiver::class.java).setAction(FileDropActionReceiver.ACTION_ACCEPT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val decline = PendingIntent.getBroadcast(
            context,
            2,
            Intent(context, FileDropActionReceiver::class.java).setAction(FileDropActionReceiver.ACTION_DECLINE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val size = Formatter.formatShortFileSize(context, byteLength.toLong())
        val body = context.getString(R.string.file_drop_notification_body, filename, size, senderName)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_macroid)
            .setContentTitle(context.getString(R.string.file_drop_incoming_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .addAction(0, context.getString(R.string.file_drop_accept), accept)
            .addAction(0, context.getString(R.string.file_drop_decline), decline)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    fun showReceived(context: Context, filename: String) {
        showStatus(
            context,
            RECEIVED_NOTIFICATION_ID,
            context.getString(R.string.file_drop_received_title),
            context.getString(R.string.file_drop_received_body, filename)
        )
    }

    fun showDelivered(context: Context, filename: String) {
        showStatus(
            context,
            DELIVERED_NOTIFICATION_ID,
            context.getString(R.string.file_drop_delivered_title),
            context.getString(R.string.file_drop_delivered_body, filename)
        )
    }

    fun clear(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    private fun showStatus(context: Context, id: Int, title: String, body: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.file_drop_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_macroid)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        manager.notify(id, notification)
    }

    const val RECEIVED_NOTIFICATION_ID = 17492
    const val DELIVERED_NOTIFICATION_ID = 17493
}
