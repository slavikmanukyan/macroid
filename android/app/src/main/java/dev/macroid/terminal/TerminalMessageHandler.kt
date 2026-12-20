package dev.macroid.terminal

import dev.macroid.clipboard.ClipboardTimestamps
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.TerminalOutput
import dev.macroid.protocol.TerminalRun
import dev.macroid.protocol.TerminalStatus
import dev.macroid.protocol.TerminalStop
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

class TerminalMessageHandler(
    private val localDeviceId: String,
    private val send: suspend (Envelope) -> Unit,
    private val onStatus: (TerminalStatus) -> Unit,
    private val onOutput: (TerminalOutput) -> Unit,
    private val clock: () -> Instant = Instant::now,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) : MessageHandling {
    override val namespace: String = NAMESPACE

    override suspend fun handle(envelope: Envelope) {
        when (envelope.type) {
            MessageTypes.TERMINAL_STATUS -> {
                val status = runCatching {
                    MacroidJson.format.decodeFromJsonElement(TerminalStatus.serializer(), envelope.payload)
                }.getOrNull() ?: return
                onStatus(status)
            }
            MessageTypes.TERMINAL_OUTPUT -> {
                val output = runCatching {
                    MacroidJson.format.decodeFromJsonElement(TerminalOutput.serializer(), envelope.payload)
                }.getOrNull() ?: return
                onOutput(output)
            }
        }
    }

    suspend fun sendRun(commandId: String, command: String) {
        sendTyped(MessageTypes.TERMINAL_RUN, TerminalRun.serializer(), TerminalRun(commandId, command))
    }

    suspend fun sendStop(commandId: String?) {
        sendTyped(MessageTypes.TERMINAL_STOP, TerminalStop.serializer(), TerminalStop(commandId))
    }

    private suspend fun <T> sendTyped(
        type: String,
        serializer: kotlinx.serialization.KSerializer<T>,
        payload: T
    ) {
        send(
            Envelope(
                id = idFactory(),
                type = type,
                timestamp = ClipboardTimestamps.formatUtc(clock()),
                sourceDeviceId = localDeviceId,
                payload = MacroidJson.format.encodeToJsonElement(serializer, payload).jsonObject
            )
        )
    }

    companion object {
        const val NAMESPACE = "terminal"
    }
}
