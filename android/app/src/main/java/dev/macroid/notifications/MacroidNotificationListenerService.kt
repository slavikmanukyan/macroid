package dev.macroid.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.macroid.protocol.MAX_NOTIFICATION_TEXT_CHARS
import dev.macroid.service.MacroidRuntime
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Opt-in listener that forwards posted/removed notifications to [MacroidRuntime].
 * Disabled in the manifest until the user enables Notification Mirroring.
 */
class MacroidNotificationListenerService : NotificationListenerService(), NotificationAccess {
    private val posted = ConcurrentHashMap<String, StatusBarNotification>()

    override fun onListenerConnected() {
        instance = this
        MacroidRuntime.ensureInitialized(this)
        MacroidRuntime.attachNotificationAccess(this)
        activeNotifications?.forEach { sbn ->
            posted[sbn.key] = sbn
            MacroidRuntime.onNotificationPosted(snapshotOf(sbn))
        }
    }

    override fun onListenerDisconnected() {
        detach()
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    private fun detach() {
        if (instance === this) {
            instance = null
        }
        MacroidRuntime.detachNotificationAccess(this)
        posted.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        posted[notification.key] = notification
        MacroidRuntime.ensureInitialized(this)
        MacroidRuntime.onNotificationPosted(snapshotOf(notification))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        posted.remove(notification.key)
        MacroidRuntime.ensureInitialized(this)
        MacroidRuntime.onNotificationRemoved(notification.key)
    }

    override fun remember(snapshot: NotificationSnapshot) {
        // Live StatusBarNotification objects are stored from listener callbacks.
    }

    override fun forget(key: String) {
        posted.remove(key)
    }

    override fun cancel(key: String): Boolean {
        return try {
            cancelNotification(key)
            posted.remove(key)
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun invokeAction(key: String, actionId: String, replyText: String?): Boolean {
        val sbn = posted[key] ?: activeNotifications?.firstOrNull { it.key == key } ?: return false
        val actions = sbn.notification.actions ?: return false
        val index = actionId.toIntOrNull() ?: return false
        val action = actions.getOrNull(index) ?: return false
        val pending = action.actionIntent ?: return false
        return try {
            if (!replyText.isNullOrEmpty() && !action.remoteInputs.isNullOrEmpty()) {
                sendRemoteInput(
                    pending,
                    action.remoteInputs,
                    replyText.take(MAX_NOTIFICATION_TEXT_CHARS)
                )
            } else {
                pending.send()
            }
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun sendRemoteInput(
        pending: PendingIntent,
        remoteInputs: Array<RemoteInput>,
        replyText: String
    ) {
        val fillIn = Intent()
        val results = Bundle()
        for (input in remoteInputs) {
            results.putCharSequence(input.resultKey, replyText)
        }
        RemoteInput.addResultsToIntent(remoteInputs, fillIn, results)
        pending.send(this, 0, fillIn)
    }

    private fun snapshotOf(sbn: StatusBarNotification): NotificationSnapshot {
        val notification = sbn.notification
        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: ""
        val flags = notification.flags
        val actions = notification.actions.orEmpty().mapIndexed { index, action ->
            NotificationActionSnapshot(
                id = index.toString(),
                title = action.title?.toString().orEmpty(),
                acceptsRemoteInput = !action.remoteInputs.isNullOrEmpty()
            )
        }.filter { it.title.isNotBlank() }
        return NotificationSnapshot(
            key = sbn.key,
            packageName = sbn.packageName,
            appName = appLabel(sbn.packageName),
            title = title,
            text = text,
            ongoing = sbn.isOngoing || (flags and Notification.FLAG_ONGOING_EVENT) != 0,
            foregroundService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            secret = notification.visibility == Notification.VISIBILITY_SECRET,
            localOnly = (flags and Notification.FLAG_LOCAL_ONLY) != 0,
            groupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            actions = actions,
            postedAt = Instant.ofEpochMilli(sbn.postTime).toString()
        )
    }

    private fun appLabel(packageName: String): String {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    companion object {
        @Volatile
        var instance: MacroidNotificationListenerService? = null
            private set
    }
}
