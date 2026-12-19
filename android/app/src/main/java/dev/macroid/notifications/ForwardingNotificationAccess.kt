package dev.macroid.notifications

/**
 * Delegates to the live listener when it is connected, otherwise keeps an
 * in-memory map so inbound dismiss/action frames stay safe.
 */
class ForwardingNotificationAccess(
    private val fallback: NotificationAccess = InMemoryNotificationAccess()
) : NotificationAccess {
    @Volatile
    var live: NotificationAccess? = null

    private val current: NotificationAccess
        get() = live ?: fallback

    override fun remember(snapshot: NotificationSnapshot) = current.remember(snapshot)

    override fun forget(key: String) = current.forget(key)

    override fun cancel(key: String): Boolean = current.cancel(key)

    override fun invokeAction(key: String, actionId: String, replyText: String?): Boolean =
        current.invokeAction(key, actionId, replyText)
}
