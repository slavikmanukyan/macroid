package dev.macroid.service

import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.protocol.ClipboardSnapshot
import dev.macroid.protocol.ClipboardImage
import dev.macroid.protocol.ClipboardImageCancel
import dev.macroid.protocol.ClipboardImageChunks
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.PreparedClipboardImage
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.PairingRequest
import dev.macroid.protocol.PairingResponse
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.MacroidSocketClient
import dev.macroid.transport.PairingClient
import dev.macroid.transport.PeerEndpoint
import dev.macroid.transport.TransportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.time.Instant
import java.util.UUID

enum class ConnectionStatus {
    UNPAIRED,
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    PAUSED,
    UNREACHABLE
}

data class PairedSession(
    val endpoint: PeerEndpoint,
    val token: DeviceToken,
    val peerDeviceId: String,
    val peerDeviceName: String,
    val useTls: Boolean
)

/**
 * Pairs, holds the WebSocket, and sends outbound clipboard pushes.
 * Inbound writes are owned by [dev.macroid.clipboard.ClipboardEngine.applyInbound].
 * Talks to transport only through [PairingClient] and [MacroidSocketClient].
 */
class SyncOrchestrator(
    private val pairingClient: PairingClient,
    private val socketClient: MacroidSocketClient,
    private val localDeviceId: String,
    private val localDeviceName: String = "Android",
    private val appVersion: String = "0.1.0",
    private val clockIso: () -> String = { Instant.now().toString() }
) {
    private val _status = MutableStateFlow(ConnectionStatus.UNPAIRED)
    val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    var session: PairedSession? = null
        private set

    var syncEnabled: Boolean = true
        private set

    var paused: Boolean = false
        private set

    suspend fun pair(
        endpoint: PeerEndpoint,
        pairingCode: String,
        useTls: Boolean
    ): PairingResponse {
        val reachable = try {
            pairingClient.health(endpoint)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (
                error is TransportException.NotOnTailnet ||
                error is TransportException.CleartextNotAllowed ||
                error is TransportException.NotTailscaleHost
            ) {
                _status.value = ConnectionStatus.UNREACHABLE
                throw error
            }
            false
        }
        if (!reachable) {
            _status.value = ConnectionStatus.UNREACHABLE
            throw IOException("tailnet unreachable")
        }
        val response = pairingClient.pair(
            endpoint,
            PairingRequest(
                pairingCode = pairingCode,
                deviceId = localDeviceId,
                deviceName = localDeviceName,
                platform = "android",
                appVersion = appVersion
            )
        )
        session = PairedSession(
            endpoint = endpoint,
            token = DeviceToken(response.deviceToken),
            peerDeviceId = response.peerDeviceId,
            peerDeviceName = response.peerDeviceName,
            useTls = useTls
        )
        connect()
        return response
    }

    fun restore(session: PairedSession) {
        this.session = session
        _status.value = if (paused) ConnectionStatus.PAUSED else ConnectionStatus.DISCONNECTED
    }

    suspend fun connect() {
        val current = session ?: run {
            _status.value = ConnectionStatus.UNPAIRED
            return
        }
        if (!syncEnabled) {
            _status.value = ConnectionStatus.DISCONNECTED
            return
        }
        if (paused) {
            _status.value = ConnectionStatus.PAUSED
            return
        }
        _status.value = ConnectionStatus.CONNECTING
        try {
            socketClient.bindExpectedPeer(current.peerDeviceId)
            socketClient.connect(current.endpoint, current.token)
            _status.value = ConnectionStatus.CONNECTED
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            _status.value = ConnectionStatus.UNREACHABLE
        }
    }

    suspend fun disconnect() {
        try {
            socketClient.disconnect()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // Best-effort close.
        }
        if (session == null) {
            _status.value = ConnectionStatus.UNPAIRED
        } else if (paused) {
            _status.value = ConnectionStatus.PAUSED
        } else {
            _status.value = ConnectionStatus.DISCONNECTED
        }
    }

    suspend fun setPaused(value: Boolean) {
        paused = value
        if (value) {
            disconnect()
            _status.value = ConnectionStatus.PAUSED
        } else {
            connect()
        }
    }

    suspend fun setSyncEnabled(enabled: Boolean) {
        syncEnabled = enabled
        if (!enabled) {
            disconnect()
        } else if (!paused) {
            connect()
        }
    }

    suspend fun unpair() {
        val current = session
        if (current != null) {
            try {
                pairingClient.unpair(current.endpoint, current.token)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                // Local unpair still proceeds if the host is unreachable.
            }
        }
        session = null
        paused = false
        disconnect()
        _status.value = ConnectionStatus.UNPAIRED
    }

    suspend fun push(
        snapshot: ClipboardSnapshot,
        reason: ClipboardPushReason,
        timestamp: String? = null,
        sensitive: Boolean? = null,
        originApp: String? = null,
        html: String? = null,
        rtf: String? = null,
    ): Boolean {
        if (session == null) return false
        if (!syncEnabled || paused) return false
        if (_status.value != ConnectionStatus.CONNECTED) {
            connect()
        }
        if (_status.value != ConnectionStatus.CONNECTED) return false
        val payload = ClipboardUpdate.utf8Text(
            text = snapshot.text,
            originApp = originApp,
            sensitive = sensitive,
            html = html,
            rtf = rtf,
        )
        val envelope = Envelope(
            id = UUID.randomUUID().toString(),
            type = MessageTypes.CLIPBOARD_UPDATE,
            timestamp = timestamp ?: clockIso(),
            sourceDeviceId = localDeviceId,
            payload = MacroidJson.format.encodeToJsonElement(ClipboardUpdate.serializer(), payload).jsonObject
        )
        return try {
            socketClient.send(envelope)
            true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            _status.value = ConnectionStatus.UNREACHABLE
            false
        }
    }

    suspend fun pushImage(
        image: PreparedClipboardImage,
        cancelled: () -> Boolean = { false },
        onProgress: (Double) -> Unit = {},
        sensitive: Boolean? = null,
        originApp: String? = null,
    ): Boolean {
        if (session == null) return false
        if (!syncEnabled || paused) return false
        if (_status.value != ConnectionStatus.CONNECTED) {
            connect()
        }
        if (_status.value != ConnectionStatus.CONNECTED) return false
        val chunks = ClipboardImageChunks.split(image, sensitive = sensitive, originApp = originApp)
        val transferId = chunks.first().transferId
        return try {
            chunks.forEachIndexed { index, chunk ->
                if (cancelled()) {
                    sendCancel(transferId)
                    return false
                }
                val envelope = Envelope(
                    id = UUID.randomUUID().toString(),
                    type = MessageTypes.CLIPBOARD_IMAGE,
                    timestamp = clockIso(),
                    sourceDeviceId = localDeviceId,
                    payload = MacroidJson.format.encodeToJsonElement(ClipboardImage.serializer(), chunk).jsonObject
                )
                socketClient.send(envelope)
                onProgress((index + 1).toDouble() / chunks.size.toDouble())
            }
            true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            _status.value = ConnectionStatus.UNREACHABLE
            false
        }
    }

    suspend fun sendCancel(transferId: String, reason: String = "user_cancelled") {
        val envelope = Envelope(
            id = UUID.randomUUID().toString(),
            type = MessageTypes.CLIPBOARD_IMAGE_CANCEL,
            timestamp = clockIso(),
            sourceDeviceId = localDeviceId,
            payload = MacroidJson.format.encodeToJsonElement(
                ClipboardImageCancel.serializer(),
                ClipboardImageCancel(transferId, reason)
            ).jsonObject
        )
        runCatching { socketClient.send(envelope) }
    }
}
