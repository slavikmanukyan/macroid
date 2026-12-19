package dev.macroid.notifications

/**
 * Platform-agnostic view of a posted notification. The listener service maps
 * [android.service.notification.StatusBarNotification] into this type so unit
 * tests can run on the JVM without Robolectric.
 */
data class NotificationActionSnapshot(
    val id: String,
    val title: String,
    val acceptsRemoteInput: Boolean = false
)

data class NotificationSnapshot(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val ongoing: Boolean = false,
    val foregroundService: Boolean = false,
    val secret: Boolean = false,
    val localOnly: Boolean = false,
    val groupSummary: Boolean = false,
    val actions: List<NotificationActionSnapshot> = emptyList(),
    val postedAt: String? = null
)
