package dev.macroid.notifications

import dev.macroid.protocol.MAX_NOTIFICATION_ACTIONS
import dev.macroid.protocol.NotificationAction
import dev.macroid.protocol.NotificationPost

object NotificationMapper {
    fun toPost(snapshot: NotificationSnapshot, fullTextEnabled: Boolean): NotificationPost {
        val body = NotificationRedactor.body(snapshot.text, fullTextEnabled)
        val appName = snapshot.appName.ifBlank { snapshot.packageName }.take(128)
        return NotificationPost(
            key = snapshot.key.take(512),
            packageName = snapshot.packageName.take(256),
            appName = appName.ifBlank { "App" },
            title = NotificationRedactor.truncate(snapshot.title, 512),
            text = body.text,
            redacted = body.redacted,
            actions = snapshot.actions
                .filter { it.id.isNotBlank() && it.title.isNotBlank() }
                .take(MAX_NOTIFICATION_ACTIONS)
                .map { NotificationAction(id = it.id.take(64), title = it.title.take(128)) },
            postedAt = snapshot.postedAt
        )
    }
}
