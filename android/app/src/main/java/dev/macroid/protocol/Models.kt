package dev.macroid.protocol

import kotlinx.serialization.Serializable

const val PROTOCOL_VERSION = 1
const val DEFAULT_PORT = 17_490
const val MAX_CLIPBOARD_BYTES = 1_048_576
const val MAX_FRAME_BYTES = 2_621_440
const val WS_PATH = "/v1/ws"
const val HEALTH_PATH = "/v1/health"
const val PAIR_PATH = "/v1/pair"
const val CAPABILITIES_PATH = "/v1/capabilities"

object MessageTypes {
    const val DEVICE_HELLO = "device.hello"
    const val CLIPBOARD_UPDATE = "clipboard.update"
    const val CLIPBOARD_ACK = "clipboard.ack"
    const val CLIPBOARD_REQUEST = "clipboard.request"
    const val PING = "ping"
    const val PONG = "pong"
}

@Serializable
data class Envelope(
    val version: Int = PROTOCOL_VERSION,
    val id: String,
    val type: String,
    val timestamp: String,
    val sourceDeviceId: String,
    val payload: kotlinx.serialization.json.JsonObject
)

@Serializable
data class DeviceHello(
    val deviceId: String,
    val deviceName: String,
    val platform: String,
    val appVersion: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val capabilities: List<String>,
    val limits: Limits? = Limits()
) {
    @Serializable
    data class Limits(val maxClipboardBytes: Int = MAX_CLIPBOARD_BYTES)

    companion object {
        val V1_CAPABILITIES = listOf(
            "clipboard.request",
            "clipboard.sensitive",
            "clipboard.text"
        )
    }
}

@Serializable
data class ClipboardUpdate(
    val mimeType: String = "text/plain",
    val text: String,
    val sha256: String,
    val byteLength: Int,
    val originApp: String? = null,
    val sensitive: Boolean? = null
) {
    companion object
}

@Serializable
data class ClipboardAck(
    val messageId: String,
    val status: String,
    val reason: String? = null
)

@Serializable
data class ClipboardRequest(
    val mimeTypes: List<String>? = listOf("text/plain")
)

@Serializable
data class Heartbeat(
    val nonce: String,
    val sentAt: String? = null
)

@Serializable
data class PairingQr(
    val version: Int = PROTOCOL_VERSION,
    val host: String,
    val port: Int = DEFAULT_PORT,
    val pairingCode: String,
    val deviceId: String,
    val expiresAt: String? = null
)

@Serializable
data class PairingRequest(
    val pairingCode: String,
    val deviceId: String,
    val deviceName: String,
    val platform: String = "android",
    val appVersion: String
)

@Serializable
data class PairingResponse(
    val deviceToken: String,
    val peerDeviceId: String,
    val peerDeviceName: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val wsUrl: String
)

@Serializable
data class HealthResponse(
    val status: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val appVersion: String? = null,
    val deviceId: String? = null,
    val uptimeSeconds: Int? = null
)
