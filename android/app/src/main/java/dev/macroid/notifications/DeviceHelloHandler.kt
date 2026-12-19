package dev.macroid.notifications

import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageHandling
import dev.macroid.protocol.MessageTypes

/**
 * Records the peer `device.hello` so feature engines can honor capability intersection.
 */
class DeviceHelloHandler(
    private val onHello: (DeviceHello) -> Unit
) : MessageHandling {
    override val namespace: String = "device"

    override suspend fun handle(envelope: Envelope) {
        if (envelope.type != MessageTypes.DEVICE_HELLO) return
        val hello = runCatching {
            MacroidJson.decodePayload<DeviceHello>(envelope.payload)
        }.getOrNull() ?: return
        if (hello.deviceId != envelope.sourceDeviceId) return
        onHello(hello)
    }
}
