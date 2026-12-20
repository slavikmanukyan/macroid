package dev.macroid.screen

import dev.macroid.clipboard.ClipboardTimestamps
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.ScreenControl
import dev.macroid.protocol.ScreenControlStatus
import dev.macroid.protocol.ScreenFrame
import dev.macroid.protocol.ScreenKey
import dev.macroid.protocol.ScreenPointer
import dev.macroid.protocol.ScreenStart
import dev.macroid.protocol.ScreenStatus
import dev.macroid.protocol.ScreenStop
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

class ScreenMessageHandler(
    private val localDeviceId: String,
    private val send: suspend (Envelope) -> Unit,
    private val onStatus: (ScreenStatus) -> Unit,
    private val onFrame: (ScreenFrame, ByteArray) -> Unit,
    private val onControlStatus: (ScreenControlStatus) -> Unit = {},
    private val clock: () -> Instant = Instant::now,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) : MessageHandling {
    override val namespace: String = NAMESPACE

    override suspend fun handle(envelope: Envelope) {
        when (envelope.type) {
            MessageTypes.SCREEN_STATUS -> {
                val status = runCatching {
                    MacroidJson.format.decodeFromJsonElement(ScreenStatus.serializer(), envelope.payload)
                }.getOrNull() ?: return
                onStatus(status)
            }
            MessageTypes.SCREEN_CONTROL_STATUS -> {
                val status = runCatching {
                    MacroidJson.format.decodeFromJsonElement(ScreenControlStatus.serializer(), envelope.payload)
                }.getOrNull() ?: return
                onControlStatus(status)
            }
            MessageTypes.SCREEN_FRAME -> {
                val frame = runCatching {
                    MacroidJson.format.decodeFromJsonElement(ScreenFrame.serializer(), envelope.payload)
                }.getOrNull() ?: return
                val bytes = ScreenFrameDecoder.decode(frame) ?: return
                onFrame(frame, bytes)
            }
        }
    }

    suspend fun sendStart(start: ScreenStart = ScreenStart()) {
        sendTyped(MessageTypes.SCREEN_START, ScreenStart.serializer(), start)
    }

    suspend fun sendStop() {
        sendTyped(MessageTypes.SCREEN_STOP, ScreenStop.serializer(), ScreenStop())
    }

    suspend fun sendControl(enabled: Boolean) {
        sendTyped(MessageTypes.SCREEN_CONTROL, ScreenControl.serializer(), ScreenControl(enabled))
    }

    suspend fun sendPointer(pointer: ScreenPointer) {
        sendTyped(MessageTypes.SCREEN_POINTER, ScreenPointer.serializer(), pointer)
    }

    suspend fun sendKey(key: ScreenKey) {
        sendTyped(MessageTypes.SCREEN_KEY, ScreenKey.serializer(), key)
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
        const val NAMESPACE = "screen"
    }
}
