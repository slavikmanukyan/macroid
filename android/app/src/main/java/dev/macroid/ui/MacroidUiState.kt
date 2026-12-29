package dev.macroid.ui

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.PROTOCOL_VERSION
import dev.macroid.service.ConnectionStatus
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.terminal.TerminalTranscript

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
    ALREADY_PAIRED,
    NOT_ON_TAILNET,
    INVALID_PAYLOAD,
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
    val tailscaleHint: String = "",
    val recentItems: List<SyncedClipboardItem> = emptyList(),
    val pairing: PairingFormState = PairingFormState(),
    val pairingError: PairingError? = null,
    val pairingInProgress: Boolean = false,
    val feedback: String? = null,
    val feedbackNonce: Long = 0,
    val appVersion: String = "0.1.0",
    val protocolVersion: Int = PROTOCOL_VERSION,
    val pendingFileDrop: IncomingFileDropUi? = null,
    val fileDropProgress: FileDropProgressUi? = null,
    val lastReceivedFile: String? = null,
    val screenViewOpen: Boolean = false,
    val screenStatus: String? = null,
    val screenReason: String? = null,
    val screenFrameWidth: Int? = null,
    val screenFrameHeight: Int? = null,
    val screenFrameNonce: Long = 0,
    val screenReconnecting: Boolean = false,
    val screenControlStatus: String? = null,
    val screenControlReason: String? = null,
    val screenControlRequested: Boolean = false,
    val terminalCommandDraft: String = "",
    /** Goes up when something other than typing changes the draft, so the field knows to reload it. */
    val terminalDraftRevision: Int = 0,
    val terminalTranscript: TerminalTranscript = TerminalTranscript(),
    val terminalStatus: String? = null,
    val terminalReason: String? = null,
    val terminalExitCode: Int? = null,
    val terminalCommandId: String? = null,
    val terminalCwd: String? = null,
    val terminalHistory: List<String> = emptyList(),
    val terminalHistoryCursor: Int = 0,
    val terminalHistoryDraftBackup: String = "",
    val lastDeliveredFile: String? = null,
    val fileHistory: List<dev.macroid.filedrop.FileTransferHistoryEntry> = emptyList()
) {
    val isPaired: Boolean get() = !pairedHost.isNullOrBlank()
}
