package dev.macroid.notifications

import dev.macroid.protocol.REDACTED_NOTIFICATION_TEXT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRedactorTest {
    @Test
    fun redactsBodyByDefault() {
        val body = NotificationRedactor.body("secret meeting notes", fullTextEnabled = false)
        assertTrue(body.redacted)
        assertEquals(REDACTED_NOTIFICATION_TEXT, body.text)
    }

    @Test
    fun fullTextModeKeepsOriginalBody() {
        val body = NotificationRedactor.body("secret meeting notes", fullTextEnabled = true)
        assertFalse(body.redacted)
        assertEquals("secret meeting notes", body.text)
    }

    @Test
    fun mapperUsesRedactedPlaceholderUnlessFullTextIsOn() {
        val snapshot = NotificationSnapshot(
            key = "0|com.example.chat|1|null|10001",
            packageName = "com.example.chat",
            appName = "Example Chat",
            title = "New message",
            text = "Meet at the cafe at 3",
            actions = listOf(NotificationActionSnapshot("0", "Reply"))
        )
        val redacted = NotificationMapper.toPost(snapshot, fullTextEnabled = false)
        assertTrue(redacted.redacted)
        assertEquals(REDACTED_NOTIFICATION_TEXT, redacted.text)
        assertEquals("New message", redacted.title)
        assertEquals("0", redacted.actions.single().id)

        val full = NotificationMapper.toPost(snapshot, fullTextEnabled = true)
        assertFalse(full.redacted)
        assertEquals("Meet at the cafe at 3", full.text)
    }
}
