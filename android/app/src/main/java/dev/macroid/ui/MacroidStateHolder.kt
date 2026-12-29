package dev.macroid.ui

import dev.macroid.service.ConnectionStatus
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * StateFlow-driven holder for Compose screens. Kept free of Android framework
 * types so unit tests can drive pairing and status transitions on the JVM.
 */
class MacroidStateHolder(
    initial: MacroidUiState = MacroidUiState(),
    private val onState: (MacroidUiState) -> Unit = {},
    private val completionAutoDismissMs: Long = TransferUi.COMPLETION_DISMISS_MS,
    private val completionScope: CoroutineScope? = null
) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<MacroidUiState> = _state.asStateFlow()
    private var lastReceivedClearJob: Job? = null
    private var lastDeliveredClearJob: Job? = null

    fun replace(next: MacroidUiState) {
        _state.value = next
        onState(next)
    }

    fun updatePairing(transform: (PairingFormState) -> PairingFormState) {
        replace(_state.value.copy(pairing = transform(_state.value.pairing), pairingError = null))
    }

    fun applyQr(form: PairingFormState) {
        replace(_state.value.copy(pairing = form, pairingError = null))
    }

    fun validatePairing(form: PairingFormState = _state.value.pairing): PairingError? {
        val error = PairingValidator.validate(form)
        if (error != null) {
            replace(_state.value.copy(pairingError = error))
        }
        return error
    }

    fun setPairingError(error: PairingError?) {
        replace(_state.value.copy(pairingError = error, pairingInProgress = false))
    }

    fun setPairingInProgress(inProgress: Boolean) {
        replace(_state.value.copy(pairingInProgress = inProgress))
    }

    fun markPaired(host: String, peerName: String, status: ConnectionStatus) {
        replace(
            _state.value.copy(
                pairedHost = host,
                peerName = peerName,
                connection = status,
                pairingError = null,
                pairingInProgress = false
            )
        )
    }

    fun markUnpaired() {
        replace(
            _state.value.copy(
                pairedHost = null,
                peerName = null,
                connection = ConnectionStatus.UNPAIRED,
                paused = false,
                pairingError = null
            )
        )
    }

    fun restore(
        host: String,
        peerName: String,
        syncEnabled: Boolean,
        autoSyncOnFocus: Boolean,
        connection: ConnectionStatus
    ) {
        replace(
            _state.value.copy(
                pairedHost = host,
                peerName = peerName,
                syncEnabled = syncEnabled,
                autoSyncOnFocus = autoSyncOnFocus,
                connection = connection
            )
        )
    }

    fun setSyncEnabled(enabled: Boolean) {
        replace(_state.value.copy(syncEnabled = enabled))
    }

    fun setPaused(paused: Boolean) {
        replace(
            _state.value.copy(
                paused = paused,
                connection = if (paused) ConnectionStatus.PAUSED else _state.value.connection
            )
        )
    }

    fun setAutoSyncOnFocus(enabled: Boolean) {
        replace(_state.value.copy(autoSyncOnFocus = enabled))
    }

    fun setSyncSensitive(enabled: Boolean) {
        replace(_state.value.copy(syncSensitive = enabled))
    }

    fun setSyncMedia(enabled: Boolean) {
        replace(_state.value.copy(syncMedia = enabled))
    }

    fun setMaxImageBytes(value: Int) {
        replace(_state.value.copy(maxImageBytes = value.coerceIn(ImageCapLimits.MIN_BYTES, ImageCapLimits.MAX_BYTES)))
    }

    fun setMaxImageDimension(value: Int) {
        replace(_state.value.copy(maxImageDimension = value.coerceIn(ImageCapLimits.MIN_DIMENSION, ImageCapLimits.MAX_DIMENSION)))
    }

    fun setMediaProgress(progress: Float?, label: String?) {
        replace(_state.value.copy(mediaProgress = progress, mediaTransferLabel = label))
    }

    fun setShizukuAutoSync(enabled: Boolean) {
        replace(_state.value.copy(shizukuAutoSync = enabled))
    }

    fun setShizukuStatus(status: ShizukuAutoSyncStatus) {
        replace(_state.value.copy(shizukuStatus = status))
    }

    fun setNotificationMirroring(enabled: Boolean) {
        replace(_state.value.copy(notificationMirroring = enabled))
    }

    fun setNotificationFullText(enabled: Boolean) {
        replace(_state.value.copy(notificationFullText = enabled))
    }

    fun setNotificationAccessGranted(granted: Boolean) {
        replace(_state.value.copy(notificationAccessGranted = granted))
    }

    fun setConnection(status: ConnectionStatus) {
        replace(_state.value.copy(connection = status))
    }

    fun addRecent(item: SyncedClipboardItem) {
        val next = (listOf(item) + _state.value.recentItems.filterNot { it.sha256 == item.sha256 })
            .take(MAX_RECENT)
        replace(_state.value.copy(recentItems = next))
    }

    fun clearRecent() {
        replace(_state.value.copy(recentItems = emptyList()))
    }

    fun setFeedback(message: String?) {
        val current = _state.value
        val nonce = if (message.isNullOrBlank()) current.feedbackNonce else current.feedbackNonce + 1
        replace(current.copy(feedback = message, feedbackNonce = nonce))
    }

    fun clearFeedback() {
        replace(_state.value.copy(feedback = null))
    }

    fun setPendingFileDrop(pending: IncomingFileDropUi?) {
        replace(_state.value.copy(pendingFileDrop = pending))
    }

    fun setFileDropProgress(progress: FileDropProgressUi?) {
        replace(_state.value.copy(fileDropProgress = progress))
    }

    fun setScreenView(
        open: Boolean,
        status: String? = _state.value.screenStatus,
        reason: String? = _state.value.screenReason
    ) {
        replace(
            _state.value.copy(
                screenViewOpen = open,
                screenStatus = status,
                screenReason = reason,
                screenReconnecting = false
            )
        )
    }

    fun setScreenStatus(status: String?, reason: String?, width: Int? = null, height: Int? = null) {
        replace(
            _state.value.copy(
                screenStatus = status,
                screenReason = reason,
                screenFrameWidth = width ?: _state.value.screenFrameWidth,
                screenFrameHeight = height ?: _state.value.screenFrameHeight
            )
        )
    }

    fun setScreenControlStatus(status: String?, reason: String?) {
        replace(
            _state.value.copy(
                screenControlStatus = status,
                screenControlReason = reason
            )
        )
    }

    fun setScreenControlRequested(requested: Boolean) {
        replace(_state.value.copy(screenControlRequested = requested))
    }

    fun noteScreenFrame(width: Int, height: Int) {
        replace(
            _state.value.copy(
                screenStatus = "streaming",
                screenReason = null,
                screenFrameWidth = width,
                screenFrameHeight = height,
                screenFrameNonce = _state.value.screenFrameNonce + 1,
                screenReconnecting = false
            )
        )
    }

    fun setScreenReconnecting(reconnecting: Boolean) {
        replace(_state.value.copy(screenReconnecting = reconnecting))
    }

    fun setTerminalDraft(command: String) {
        replace(
            _state.value.copy(
                terminalCommandDraft = command.take(4_096),
                terminalHistoryCursor = _state.value.terminalHistory.size,
                terminalHistoryDraftBackup = command.take(4_096)
            )
        )
    }

    fun beginTerminalCommand(commandId: String, command: String) {
        val current = _state.value
        // Repeating a command should not bury the one before it.
        val history = if (current.terminalHistory.lastOrNull() == command) {
            current.terminalHistory
        } else {
            (current.terminalHistory + command).takeLast(100)
        }
        replace(
            current.copy(
                terminalCommandId = commandId,
                terminalStatus = "running",
                terminalReason = null,
                terminalExitCode = null,
                terminalTranscript = current.terminalTranscript.begin(commandId, command),
                terminalHistory = history,
                terminalHistoryCursor = history.size,
                terminalHistoryDraftBackup = "",
                terminalCommandDraft = "",
                terminalDraftRevision = current.terminalDraftRevision + 1
            )
        )
    }

    fun appendTerminalOutput(text: String, stderr: Boolean = false) {
        replace(_state.value.copy(terminalTranscript = _state.value.terminalTranscript.append(text, stderr)))
    }

    fun clearTerminalOutput() {
        replace(_state.value.copy(terminalTranscript = _state.value.terminalTranscript.cleared()))
    }

    fun setTerminalStatus(
        status: String?,
        reason: String? = null,
        exitCode: Int? = null,
        cwd: String? = _state.value.terminalCwd
    ) {
        replace(
            _state.value.copy(
                terminalStatus = status,
                terminalReason = reason,
                terminalExitCode = exitCode,
                terminalCwd = cwd?.take(4_096),
                terminalTranscript = _state.value.terminalTranscript.finish(status, exitCode)
            )
        )
    }

    fun markTerminalDisconnected() {
        replace(
            _state.value.copy(
                terminalStatus = "idle",
                terminalReason = "not_connected",
                terminalCommandId = null,
                terminalCwd = null,
                terminalTranscript = _state.value.terminalTranscript.finish(status = null)
            )
        )
    }

    fun recallTerminalHistory(older: Boolean) {
        val history = _state.value.terminalHistory
        if (history.isEmpty()) return
        val cursor = _state.value.terminalHistoryCursor.coerceIn(0, history.size)
        if (older) {
            if (cursor <= 0) return
            val backup = if (cursor == history.size) {
                _state.value.terminalCommandDraft
            } else {
                _state.value.terminalHistoryDraftBackup
            }
            val next = cursor - 1
            replace(
                _state.value.copy(
                    terminalHistoryCursor = next,
                    terminalHistoryDraftBackup = backup,
                    terminalCommandDraft = history[next],
                    terminalDraftRevision = _state.value.terminalDraftRevision + 1
                )
            )
            return
        }
        if (cursor >= history.size) return
        val next = cursor + 1
        val draft = if (next >= history.size) _state.value.terminalHistoryDraftBackup else history[next]
        replace(
            _state.value.copy(
                terminalHistoryCursor = next.coerceAtMost(history.size),
                terminalCommandDraft = draft,
                terminalDraftRevision = _state.value.terminalDraftRevision + 1
            )
        )
    }

    fun recallTerminalHistoryEntry(command: String) {
        val index = _state.value.terminalHistory.indexOfLast { it == command }
        replace(
            _state.value.copy(
                terminalCommandDraft = command.take(4_096),
                terminalDraftRevision = _state.value.terminalDraftRevision + 1,
                terminalHistoryCursor = if (index >= 0) index else _state.value.terminalHistory.size,
                terminalHistoryDraftBackup = _state.value.terminalCommandDraft
            )
        )
    }

    fun clearTerminalHistory() {
        replace(
            _state.value.copy(
                terminalHistory = emptyList(),
                terminalHistoryCursor = 0,
                terminalHistoryDraftBackup = ""
            )
        )
    }

    fun resetTerminalSession() {
        replace(
            _state.value.copy(
                terminalStatus = "idle",
                terminalReason = null,
                terminalExitCode = null,
                terminalCommandId = null,
                terminalCwd = null,
                terminalTranscript = _state.value.terminalTranscript.finish(status = null)
            )
        )
    }

    fun clearScreenView() {
        replace(
            _state.value.copy(
                screenViewOpen = false,
                screenStatus = null,
                screenReason = null,
                screenFrameWidth = null,
                screenFrameHeight = null,
                screenFrameNonce = 0,
                screenReconnecting = false,
                screenControlStatus = null,
                screenControlReason = null,
                screenControlRequested = false
            )
        )
    }

    fun setLastReceivedFile(name: String?) {
        lastReceivedClearJob?.cancel()
        lastReceivedClearJob = null
        replace(_state.value.copy(lastReceivedFile = name))
        if (name.isNullOrBlank()) return
        val scope = completionScope ?: return
        lastReceivedClearJob = scope.launch {
            delay(completionAutoDismissMs)
            if (_state.value.lastReceivedFile == name) {
                replace(_state.value.copy(lastReceivedFile = null))
            }
        }
    }

    fun setLastDeliveredFile(name: String?) {
        lastDeliveredClearJob?.cancel()
        lastDeliveredClearJob = null
        replace(_state.value.copy(lastDeliveredFile = name))
        if (name.isNullOrBlank()) return
        val scope = completionScope ?: return
        lastDeliveredClearJob = scope.launch {
            delay(completionAutoDismissMs)
            if (_state.value.lastDeliveredFile == name) {
                replace(_state.value.copy(lastDeliveredFile = null))
            }
        }
    }

    fun setFileHistory(entries: List<dev.macroid.filedrop.FileTransferHistoryEntry>) {
        replace(_state.value.copy(fileHistory = entries))
    }

    companion object {
        const val MAX_RECENT = 20
    }
}
