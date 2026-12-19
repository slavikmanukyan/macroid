package dev.macroid.notifications

import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.NotificationActionInvoke
import dev.macroid.protocol.NotificationDismiss

/**
 * `notification` namespace handler. Malformed payloads are ignored.
 */
class NotificationMessageHandler(
    private val engine: NotificationMirrorEngine
) : MessageHandling {
    override val namespace: String = NAMESPACE

    override suspend fun handle(envelope: Envelope) {
        when (envelope.type) {
            MessageTypes.NOTIFICATION_DISMISS -> {
                val payload = runCatching {
                    MacroidJson.decodePayload<NotificationDismiss>(envelope.payload)
                }.getOrNull() ?: return
                engine.handleDismiss(payload)
            }
            MessageTypes.NOTIFICATION_ACTION -> {
                val payload = runCatching {
                    MacroidJson.decodePayload<NotificationActionInvoke>(envelope.payload)
                }.getOrNull() ?: return
                engine.handleAction(payload)
            }
            else -> Unit
        }
    }

    companion object {
        const val NAMESPACE = "notification"
    }
}
