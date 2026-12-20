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
        replace(_state.value.copy(terminalCommandDraft = command.take(4_096)))
    }

    fun beginTerminalCommand(commandId: String, command: String) {
        val prefix = if (_state.value.terminalOutput.isBlank()) "" else _state.value.terminalOutput + "\n"
        replace(
            _state.value.copy(
                terminalCommandId = commandId,
                terminalStatus = "running",
                terminalReason = null,
                terminalExitCode = null,
                terminalOutput = (prefix + "$ $command\n").takeLast(65_536)
            )
        )
    }

    fun appendTerminalOutput(text: String) {
        replace(
            _state.value.copy(
                terminalOutput = (_state.value.terminalOutput + text).takeLast(65_536)
            )
        )
    }

    fun setTerminalStatus(status: String?, reason: String? = null, exitCode: Int? = null) {
        replace(
            _state.value.copy(
                terminalStatus = status,
                terminalReason = reason,
                terminalExitCode = exitCode
            )
        )
    }

    fun markTerminalDisconnected() {
        replace(
            _state.value.copy(
                terminalStatus = "idle",
                terminalReason = "not_connected",
                terminalCommandId = null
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
                screenReconnecting = false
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

    companion object {
        const val MAX_RECENT = 20
    }
}
