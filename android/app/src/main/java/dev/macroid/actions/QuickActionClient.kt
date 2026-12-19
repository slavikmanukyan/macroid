package dev.macroid.actions

import dev.macroid.protocol.ActionArgs
import dev.macroid.protocol.ActionInvoke
import dev.macroid.protocol.ActionResult
import dev.macroid.protocol.ActionUrl
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.QuickActions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed class QuickActionOutcome {
    data class Completed(val result: ActionResult) : QuickActionOutcome()
    data class LocalReject(val action: String, val reason: String) : QuickActionOutcome()
    data object Disconnected : QuickActionOutcome()
    data object TimedOut : QuickActionOutcome()
}

/**
 * Sends `action.invoke` and waits for the matching `action.result`.
 * Unknown actions and non-http(s) URLs are rejected before they hit the wire.
 */
class QuickActionClient(
    private val localDeviceId: String,
    private val send: suspend (Envelope) -> Boolean,
    private val isConnected: () -> Boolean,
    private val clockIso: () -> String = { Instant.now().toString() },
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    private val timeoutMs: Long = 5_000
) {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<ActionResult>>()

    fun onResult(result: ActionResult) {
        pending.remove(result.messageId)?.complete(result)
    }

    suspend fun invoke(action: String, url: String? = null): QuickActionOutcome {
        if (!QuickActions.isCatalogAction(action)) {
            return QuickActionOutcome.LocalReject(action, "unknown_action")
        }
        val args = if (action == QuickActions.OPEN_URL) {
            val allowed = url?.let { ActionUrl.canonicalHttpUrl(it) }
                ?: return QuickActionOutcome.LocalReject(action, "invalid_url")
            ActionArgs(url = allowed)
        } else {
            null
        }
        if (!isConnected()) {
            return QuickActionOutcome.Disconnected
        }
        val messageId = idFactory()
        val envelope = Envelope(
            id = messageId,
            type = MessageTypes.ACTION_INVOKE,
            timestamp = clockIso(),
            sourceDeviceId = localDeviceId,
            payload = MacroidJson.format.encodeToJsonElement(
                ActionInvoke.serializer(),
                ActionInvoke(action = action, args = args)
            ).jsonObject
        )
        val waiter = CompletableDeferred<ActionResult>()
        pending[messageId] = waiter
        val sent = try {
            send(envelope)
        } catch (_: Exception) {
            pending.remove(messageId)
            return QuickActionOutcome.Disconnected
        }
        if (!sent) {
            pending.remove(messageId)
            return QuickActionOutcome.Disconnected
        }
        val result = withTimeoutOrNull(timeoutMs) { waiter.await() }
        pending.remove(messageId)
        return if (result != null) {
            QuickActionOutcome.Completed(result)
        } else {
            QuickActionOutcome.TimedOut
        }
    }
}
