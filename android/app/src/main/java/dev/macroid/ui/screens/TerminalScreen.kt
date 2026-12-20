package dev.macroid.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.macroid.R
import dev.macroid.protocol.TerminalStatus
import dev.macroid.service.ConnectionStatus
import dev.macroid.ui.MacroidUiState

private val TerminalBackground = Color(0xFF0B0F12)
private val TerminalForeground = Color(0xFFE8EEF2)
private val TerminalMuted = Color(0xFF9AA7B2)
private val TerminalPrompt = Color(0xFF7DCEA0)
private val TerminalBar = Color(0xFF141A1F)
private val TerminalError = Color(0xFFFF8A80)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    state: MacroidUiState,
    onBack: () -> Unit,
    onCommandChange: (String) -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
    onHistoryOlder: () -> Unit = {},
    onHistoryNewer: () -> Unit = {},
    onHistorySelect: (String) -> Unit = {},
    onHistoryCopy: () -> Unit = {},
    onHistoryClear: () -> Unit = {}
) {
    val connected = state.connection == ConnectionStatus.CONNECTED
    val running = state.terminalStatus == TerminalStatus.RUNNING
    val outputScroll = rememberScrollState()
    val view = LocalView.current
    var historyOpen by remember { mutableStateOf(false) }
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    LaunchedEffect(state.terminalOutput) {
        outputScroll.animateScrollTo(outputScroll.maxValue)
    }
    Scaffold(
        containerColor = TerminalBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.mac_terminal),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.terminalCwd ?: stringResource(R.string.mac_terminal_cwd_unknown),
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TerminalBar,
                    titleContentColor = TerminalForeground,
                    navigationIconContentColor = TerminalForeground,
                    actionIconContentColor = TerminalForeground
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .background(TerminalBackground)
        ) {
            Text(
                text = terminalStatusText(state),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = if (
                    state.terminalStatus == TerminalStatus.PERMISSION_REQUIRED ||
                    state.terminalStatus == TerminalStatus.FAILED ||
                    state.terminalStatus == TerminalStatus.ERROR ||
                    state.terminalStatus == TerminalStatus.UNAVAILABLE
                ) {
                    TerminalError
                } else {
                    TerminalMuted
                },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = state.terminalOutput.ifBlank { stringResource(R.string.mac_terminal_output_empty) },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp)
                    .verticalScroll(outputScroll),
                color = TerminalForeground,
                fontFamily = FontFamily.Monospace,
                style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace)
            )
            if (historyOpen && state.terminalHistory.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .background(TerminalBar)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.terminalHistory.asReversed().forEach { command ->
                        Text(
                            text = command,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !running) {
                                    onHistorySelect(command)
                                    historyOpen = false
                                },
                            color = TerminalForeground,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TerminalBar)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(
                    onClick = onHistoryOlder,
                    enabled = state.terminalHistory.isNotEmpty() && !running
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.mac_terminal_history_older),
                        tint = TerminalForeground
                    )
                }
                IconButton(
                    onClick = onHistoryNewer,
                    enabled = state.terminalHistory.isNotEmpty() && !running
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.mac_terminal_history_newer),
                        tint = TerminalForeground
                    )
                }
                IconButton(
                    onClick = onHistoryCopy,
                    enabled = state.terminalCommandDraft.isNotBlank() || state.terminalHistory.isNotEmpty()
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.mac_terminal_history_copy),
                        tint = TerminalForeground
                    )
                }
                IconButton(
                    onClick = { historyOpen = !historyOpen },
                    enabled = state.terminalHistory.isNotEmpty()
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = stringResource(R.string.mac_terminal_history),
                        tint = TerminalForeground
                    )
                }
                IconButton(
                    onClick = onHistoryClear,
                    enabled = state.terminalHistory.isNotEmpty()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.mac_terminal_history_clear),
                        tint = TerminalForeground
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TerminalBar)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "$",
                    color = TerminalPrompt,
                    fontFamily = FontFamily.Monospace,
                    style = TextStyle(fontSize = 16.sp, fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(start = 4.dp)
                )
                BasicTextField(
                    value = state.terminalCommandDraft,
                    onValueChange = onCommandChange,
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    enabled = connected && !running,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = TerminalForeground,
                        fontSize = 15.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(TerminalPrompt),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (connected && !running) onRun() }),
                    decorationBox = { inner ->
                        if (state.terminalCommandDraft.isEmpty()) {
                            Text(
                                text = stringResource(R.string.mac_terminal_command_hint),
                                color = TerminalMuted,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        inner()
                    }
                )
                if (running) {
                    IconButton(onClick = onStop, enabled = connected) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = stringResource(R.string.mac_terminal_stop),
                            tint = TerminalError
                        )
                    }
                } else {
                    IconButton(
                        onClick = onRun,
                        enabled = connected && state.terminalCommandDraft.isNotBlank()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.mac_terminal_run),
                            tint = TerminalPrompt
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun terminalStatusText(state: MacroidUiState): String {
    if (state.connection != ConnectionStatus.CONNECTED) {
        return stringResource(R.string.mac_terminal_disconnected)
    }
    return when (state.terminalStatus) {
        TerminalStatus.RUNNING -> stringResource(R.string.mac_terminal_running)
        TerminalStatus.FINISHED -> stringResource(
            R.string.mac_terminal_finished,
            state.terminalExitCode ?: 0
        )
        TerminalStatus.FAILED -> stringResource(
            R.string.mac_terminal_failed,
            state.terminalExitCode ?: 1
        )
        TerminalStatus.STOPPED -> stringResource(R.string.mac_terminal_stopped)
        TerminalStatus.PERMISSION_REQUIRED -> stringResource(R.string.mac_terminal_permission_required)
        TerminalStatus.UNAVAILABLE -> when (state.terminalReason) {
            "busy" -> stringResource(R.string.mac_terminal_busy)
            "capability_missing" -> stringResource(R.string.mac_terminal_capability_missing)
            else -> stringResource(R.string.mac_terminal_unavailable)
        }
        TerminalStatus.ERROR -> when (state.terminalReason) {
            "invalid_command" -> stringResource(R.string.mac_terminal_invalid_command)
            "send_failed" -> stringResource(R.string.mac_terminal_send_failed)
            else -> stringResource(R.string.mac_terminal_error)
        }
        else -> stringResource(R.string.mac_terminal_idle)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
