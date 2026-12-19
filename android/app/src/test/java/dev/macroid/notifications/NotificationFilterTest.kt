package dev.macroid.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFilterTest {
    private val own = "dev.macroid"

    @Test
    fun mirrorsOrdinaryPostedNotification() {
        assertTrue(NotificationFilter.shouldMirror(sample(), own))
    }

    @Test
    fun skipsOwnPackageIncludingDebugSuffix() {
        assertFalse(NotificationFilter.shouldMirror(sample(packageName = "dev.macroid"), own))
        assertFalse(NotificationFilter.shouldMirror(sample(packageName = "dev.macroid.debug"), own))
        assertFalse(
            NotificationFilter.shouldMirror(
                sample(packageName = "dev.macroid"),
                "dev.macroid.debug"
            )
        )
    }

    @Test
    fun skipsOngoingAndForegroundServiceNoise() {
        assertFalse(NotificationFilter.shouldMirror(sample(ongoing = true), own))
        assertFalse(NotificationFilter.shouldMirror(sample(foregroundService = true), own))
    }

    @Test
    fun skipsSecretLocalOnlyAndGroupSummary() {
        assertFalse(NotificationFilter.shouldMirror(sample(secret = true), own))
        assertFalse(NotificationFilter.shouldMirror(sample(localOnly = true), own))
        assertFalse(NotificationFilter.shouldMirror(sample(groupSummary = true), own))
    }

    @Test
    fun skipsBlankKey() {
        assertFalse(NotificationFilter.shouldMirror(sample(key = " "), own))
    }

    private fun sample(
        key: String = "0|com.example.chat|1|null|10001",
        packageName: String = "com.example.chat",
        ongoing: Boolean = false,
        foregroundService: Boolean = false,
        secret: Boolean = false,
        localOnly: Boolean = false,
        groupSummary: Boolean = false
    ) = NotificationSnapshot(
        key = key,
        packageName = packageName,
        appName = "Example Chat",
        title = "New message",
        text = "Meet at the cafe at 3",
        ongoing = ongoing,
        foregroundService = foregroundService,
        secret = secret,
        localOnly = localOnly,
        groupSummary = groupSummary
    )
}
