package dev.macroid.actions

import dev.macroid.protocol.ActionResult
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageTypes

/**
 * Receives `action.result` from the Mac and completes the matching invoke.
 */
class ActionResultHandler(
    private val onResult: (ActionResult) -> Unit
) : MessageHandling {
    override val namespace: String = "action"

    override suspend fun handle(envelope: Envelope) {
        if (envelope.type != MessageTypes.ACTION_RESULT) return
        val result = runCatching {
            MacroidJson.decodePayload<ActionResult>(envelope.payload)
        }.getOrNull() ?: return
        onResult(result)
    }
}
