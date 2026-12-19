package dev.macroid.notifications

/**
 * Cancels a posted notification or invokes one of its actions.
 * Production code talks to [MacroidNotificationListenerService]; tests use a fake.
 */
interface NotificationAccess {
    fun remember(snapshot: NotificationSnapshot)
    fun forget(key: String)
    fun cancel(key: String): Boolean
    fun invokeAction(key: String, actionId: String, replyText: String?): Boolean
}
