package dev.macroid.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.service.MacroidRuntime
import dev.macroid.ui.PairingScreenPolicy
import dev.macroid.ui.screens.PairingScreen
import dev.macroid.ui.screens.ScreenScreen
import dev.macroid.ui.screens.SettingsScreen
import dev.macroid.ui.screens.StatusScreen
import dev.macroid.ui.screens.TerminalScreen
import kotlinx.coroutines.launch

object Routes {
    const val STATUS = "status"
    const val PAIRING = "pairing"
    const val SETTINGS = "settings"
    const val SCREEN = "screen"
    const val TERMINAL = "terminal"
}

private const val NAV_MS = 260

@Composable
fun MacroidNavHost(
    showNotificationRationale: Boolean = false,
    onAllowNotifications: () -> Unit = {},
    onDismissNotificationRationale: () -> Unit = {}
) {
    val navController = rememberNavController()
    val holder = remember { MacroidRuntime.stateHolder }
    val state by MacroidRuntime.uiState.collectAsState()
    val scope = rememberCoroutineScope()

    NavHost(
        navController = navController,
        startDestination = Routes.STATUS,
        enterTransition = { slideInHorizontally(tween(NAV_MS)) { it / 6 } + fadeIn(tween(NAV_MS)) },
        exitTransition = { fadeOut(tween(NAV_MS / 2)) },
        popEnterTransition = { fadeIn(tween(NAV_MS)) },
        popExitTransition = { slideOutHorizontally(tween(NAV_MS)) { it / 6 } + fadeOut(tween(NAV_MS / 2)) }
    ) {
        composable(Routes.STATUS) {
            StatusScreen(
                state = state,
                showNotificationRationale = showNotificationRationale,
                onAllowNotifications = onAllowNotifications,
                onDismissNotificationRationale = onDismissNotificationRationale,
                onPair = { navController.navigate(Routes.PAIRING) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onRetryConnection = { MacroidRuntime.retryConnection() },
                onPushClipboard = {
                    MacroidRuntime.requestPush(ClipboardPushReason.APP_FOCUS)
                },
                onSyncEnabledChange = { enabled ->
                    scope.launch { MacroidRuntime.setSyncEnabled(enabled) }
                },
                onCopyRecent = { item -> MacroidRuntime.copyRecent(item) },
                onClearRecent = { MacroidRuntime.clearRecent() },
                onClearFileHistory = { MacroidRuntime.clearFileHistory() },
                onCancelMedia = { MacroidRuntime.cancelMediaTransfer() },
                onSendFile = { MacroidRuntime.requestFilePick() },
                onOpenDownloads = { MacroidRuntime.openDownloadsFolder() },
                onAcceptFileDrop = { scope.launch { MacroidRuntime.acceptIncomingFileDrop() } },
                onDeclineFileDrop = { scope.launch { MacroidRuntime.declineIncomingFileDrop() } },
                onCancelFileDrop = { scope.launch { MacroidRuntime.cancelFileDrop() } },
                onQuickAction = { action -> MacroidRuntime.invokeQuickAction(action) },
                onOpenUrl = { url -> MacroidRuntime.invokeQuickAction("open_url", url) },
                onOpenScreen = {
                    navController.navigate(Routes.SCREEN)
                },
                onOpenTerminal = {
                    MacroidRuntime.openTerminal()
                    navController.navigate(Routes.TERMINAL)
                },
                onStopTerminal = { MacroidRuntime.stopTerminalCommand() },
                onFeedbackShown = { MacroidRuntime.clearFeedback() }
            )
        }
        composable(Routes.SCREEN) {
            LifecycleStartEffect(Unit) {
                MacroidRuntime.openScreenView()
                onStopOrDispose { MacroidRuntime.closeScreenView() }
            }
            ScreenScreen(
                state = state,
                frameBytes = MacroidRuntime.latestScreenFrameBytes(),
                onBack = { navController.popBackStack() },
                onPointer = { action, x, y, button, clickCount, deltaX, deltaY ->
                    MacroidRuntime.sendScreenPointer(
                        action = action,
                        x = x,
                        y = y,
                        button = button,
                        clickCount = clickCount,
                        deltaX = deltaX,
                        deltaY = deltaY
                    )
                },
                onKey = { key, text, modifiers ->
                    MacroidRuntime.sendScreenKey(
                        key = key,
                        text = text,
                        modifiers = modifiers.ifEmpty { null }
                    )
                },
                onControlEnabledChange = { MacroidRuntime.setScreenControlEnabled(it) },
                onRetryControl = { MacroidRuntime.retryScreenControl() }
            )
        }
        composable(Routes.TERMINAL) {
            TerminalScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onCommandChange = { MacroidRuntime.setTerminalDraft(it) },
                onRun = { MacroidRuntime.runTerminalCommand() },
                onStop = { MacroidRuntime.stopTerminalCommand() },
                onHistoryOlder = { MacroidRuntime.recallTerminalHistory(older = true) },
                onHistoryNewer = { MacroidRuntime.recallTerminalHistory(older = false) },
                onHistorySelect = { MacroidRuntime.recallTerminalHistoryEntry(it) },
                onHistoryClear = { MacroidRuntime.clearTerminalHistory() },
                onCopy = { MacroidRuntime.copyTerminalText(it) },
                onClearOutput = { MacroidRuntime.clearTerminalOutput() }
            )
        }
        composable(Routes.PAIRING) {
            PairingScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onHostChange = { host -> holder.updatePairing { it.copy(host = host) } },
                onPortChange = { port -> holder.updatePairing { it.copy(port = port) } },
                onCodeChange = { code -> holder.updatePairing { it.copy(pairingCode = code.filter(Char::isDigit).take(6)) } },
                onTlsChange = { tls -> holder.updatePairing { it.copy(useTls = tls) } },
                onQrPayloadChange = { payload -> holder.updatePairing { it.copy(qrPayload = payload) } },
                onFillFromPaste = { MacroidRuntime.applyQrPayload(state.pairing.qrPayload) },
                onScannedPayload = { payload ->
                    holder.updatePairing { it.copy(qrPayload = payload) }
                    val applied = MacroidRuntime.applyQrPayload(payload)
                    if (PairingScreenPolicy.shouldSubmitAfterScan(applied)) {
                        scope.launch {
                            MacroidRuntime.pairFromForm()
                            if (MacroidRuntime.uiState.value.isPaired &&
                                MacroidRuntime.uiState.value.pairingError == null
                            ) {
                                navController.popBackStack()
                            }
                        }
                    }
                },
                onSubmit = {
                    scope.launch {
                        MacroidRuntime.pairFromForm()
                        if (MacroidRuntime.uiState.value.isPaired &&
                            MacroidRuntime.uiState.value.pairingError == null
                        ) {
                            navController.popBackStack()
                        }
                    }
                }
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onAutoSyncChange = { MacroidRuntime.setAutoSyncOnFocus(it) },
                onSyncSensitiveChange = { MacroidRuntime.setSyncSensitive(it) },
                onSyncMediaChange = { MacroidRuntime.setSyncMedia(it) },
                onMaxImageBytesChange = { MacroidRuntime.setMaxImageBytes(it) },
                onMaxImageDimensionChange = { MacroidRuntime.setMaxImageDimension(it) },
                onShizukuAutoSyncChange = { MacroidRuntime.setShizukuAutoSync(it) },
                onRequestShizukuPermission = { MacroidRuntime.requestShizukuPermission() },
                onOpenShizuku = { MacroidRuntime.openShizukuManager() },
                onNotificationMirroringChange = { MacroidRuntime.setNotificationMirroring(it) },
                onNotificationFullTextChange = { MacroidRuntime.setNotificationFullText(it) },
                onOpenNotificationAccess = { MacroidRuntime.openNotificationAccessSettings() },
                onPairAnother = { navController.navigate(Routes.PAIRING) },
                onUnpair = {
                    scope.launch { MacroidRuntime.unpair() }
                },
                onCopyHost = { host -> MacroidRuntime.copyHost(host) }
            )
        }
    }
}
