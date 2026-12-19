package dev.macroid.notifications

import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.NotificationActionInvoke
import dev.macroid.protocol.NotificationDismiss
import dev.macroid.protocol.NotificationPost
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * Applies local notification posts/removals and inbound dismiss/action frames.
 *
 * Echo suppression: a cancel performed because of inbound `notification.dismiss`
 * is recorded so the subsequent OS removal is not forwarded back to the Mac.
 */
class NotificationMirrorEngine(
    private val ownPackage: String,
    private val localDeviceId: String,
    private val mirroringEnabled: () -> Boolean,
    private val fullTextEnabled: () -> Boolean,
    private val peerSupportsMirror: () -> Boolean,
    private val send: suspend (Envelope) -> Unit,
    private val access: NotificationAccess,
    private val clockIso: () -> String = { Instant.now().toString() },
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    private val remotelyDismissed = ConcurrentHashMap.newKeySet<String>()

    suspend fun onPosted(snapshot: NotificationSnapshot) {
        access.remember(snapshot)
        if (!canSend()) return
        if (!NotificationFilter.shouldMirror(snapshot, ownPackage)) return
        val post = NotificationMapper.toPost(snapshot, fullTextEnabled())
        send(envelope(MessageTypes.NOTIFICATION_POST, NotificationPost.serializer(), post))
    }

    suspend fun onRemoved(key: String) {
        access.forget(key)
        if (remotelyDismissed.remove(key)) return
        if (!canSend()) return
        if (key.isBlank()) return
        send(envelope(MessageTypes.NOTIFICATION_DISMISS, NotificationDismiss.serializer(), NotificationDismiss(key)))
    }

    fun handleDismiss(payload: NotificationDismiss) {
        if (payload.key.isBlank()) return
        val cancelled = access.cancel(payload.key)
        if (cancelled) {
            remotelyDismissed.add(payload.key)
        }
        access.forget(payload.key)
    }

    fun handleAction(payload: NotificationActionInvoke) {
        if (payload.key.isBlank() || payload.actionId.isBlank()) return
        access.invokeAction(payload.key, payload.actionId, payload.replyText)
    }

    fun canSend(): Boolean =
        mirroringEnabled() && peerSupportsMirror()

    private fun <T> envelope(
        type: String,
        serializer: kotlinx.serialization.KSerializer<T>,
        payload: T
    ): Envelope {
        val json = MacroidJson.format.encodeToJsonElement(serializer, payload).jsonObject
        return Envelope(
            id = idFactory(),
            type = type,
            timestamp = clockIso(),
            sourceDeviceId = localDeviceId,
            payload = json
        )
    }
}
