package dev.macroid.notifications

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * JVM fake used by unit tests. Production uses [MacroidNotificationListenerService].
 */
class InMemoryNotificationAccess : NotificationAccess {
    val remembered = ConcurrentHashMap<String, NotificationSnapshot>()
    val cancelled = CopyOnWriteArrayList<String>()
    val invoked = CopyOnWriteArrayList<Triple<String, String, String?>>()

    override fun remember(snapshot: NotificationSnapshot) {
        remembered[snapshot.key] = snapshot
    }

    override fun forget(key: String) {
        remembered.remove(key)
    }

    override fun cancel(key: String): Boolean {
        cancelled += key
        return remembered.containsKey(key)
    }

    override fun invokeAction(key: String, actionId: String, replyText: String?): Boolean {
        val snapshot = remembered[key] ?: return false
        if (snapshot.actions.none { it.id == actionId }) return false
        invoked += Triple(key, actionId, replyText)
        return true
    }
}
