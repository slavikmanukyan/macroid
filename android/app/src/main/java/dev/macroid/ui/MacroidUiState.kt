package dev.macroid.ui

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.PROTOCOL_VERSION
import dev.macroid.service.ConnectionStatus
import dev.macroid.shizuku.ShizukuAutoSyncStatus

data class SyncedClipboardItem(
    val text: String,
    val sha256: String,
    val direction: String,
    val preview: String = text.replace('\n', ' ').take(80)
)

data class PairingFormState(
    val host: String = "my-mac.tailnet.ts.net",
    val port: String = DEFAULT_PORT.toString(),
    val pairingCode: String = "",
    val qrPayload: String = "",
    val useTls: Boolean = false
)

enum class PairingError {
    INVALID_HOST,
    MAGICDNS_REQUIRED,
    INVALID_PORT,
    INVALID_CODE,
    INVALID_QR,
    EXPIRED_CODE,
    RATE_LIMITED,
    UNREACHABLE
}

data class IncomingFileDropUi(
    val filename: String,
    val byteLength: Int,
    val senderName: String
)

data class FileDropProgressUi(
    val filename: String,
    val bytesTransferred: Int,
    val byteLength: Int,
    val direction: String
) {
    val fraction: Float
        get() = if (byteLength <= 0) 1f else (bytesTransferred.toFloat() / byteLength.toFloat()).coerceAtMost(1f)
}

data class MacroidUiState(
    val connection: ConnectionStatus = ConnectionStatus.UNPAIRED,
    val pairedHost: String? = null,
    val peerName: String? = null,
    val syncEnabled: Boolean = true,
    val paused: Boolean = false,
    val autoSyncOnFocus: Boolean = true,
    val syncSensitive: Boolean = false,
    val syncMedia: Boolean = true,
    val maxImageBytes: Int = 8_388_608,
    val maxImageDimension: Int = 4096,
    val mediaProgress: Float? = null,
    val mediaTransferLabel: String? = null,
    val shizukuAutoSync: Boolean = false,
    val shizukuStatus: ShizukuAutoSyncStatus = ShizukuAutoSyncStatus.DISABLED,
    val notificationMirroring: Boolean = false,
    val notificationFullText: Boolean = false,
    val notificationAccessGranted: Boolean = false,
    val tailscaleHint: String = "Keep Tailscale connected. Android cleartext ws:// needs a MagicDNS host such as my-mac.tailnet.ts.net.",
    val recentItems: List<SyncedClipboardItem> = emptyList(),
    val pairing: PairingFormState = PairingFormState(),
    val pairingError: PairingError? = null,
    val pairingInProgress: Boolean = false,
    val feedback: String? = null,
    val appVersion: String = "0.1.0",
    val protocolVersion: Int = PROTOCOL_VERSION,
    val pendingFileDrop: IncomingFileDropUi? = null,
    val fileDropProgress: FileDropProgressUi? = null,
    val lastReceivedFile: String? = null
) {
    val isPaired: Boolean get() = !pairedHost.isNullOrBlank()
}
