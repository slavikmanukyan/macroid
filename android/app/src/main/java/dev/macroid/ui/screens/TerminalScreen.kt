package dev.macroid.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import dev.macroid.R
import dev.macroid.protocol.TerminalStatus
import dev.macroid.service.ConnectionStatus
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.theme.MacroidSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    state: MacroidUiState,
    onBack: () -> Unit,
    onCommandChange: (String) -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit
) {
    val connected = state.connection == ConnectionStatus.CONNECTED
    val running = state.terminalStatus == TerminalStatus.RUNNING
    val outputScroll = rememberScrollState()
    val view = LocalView.current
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
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.mac_terminal)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(MacroidSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(MacroidSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
                ) {
                    Text(stringResource(R.string.mac_terminal_status), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = terminalStatusText(state),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (
                            state.terminalStatus == TerminalStatus.PERMISSION_REQUIRED ||
                            state.terminalStatus == TerminalStatus.FAILED ||
                            state.terminalStatus == TerminalStatus.ERROR
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Text(
                text = state.terminalOutput.ifBlank { stringResource(R.string.mac_terminal_output_empty) },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color(0xFF111418))
                    .padding(MacroidSpacing.card)
                    .verticalScroll(outputScroll),
                color = Color(0xFFE8EEF2),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedTextField(
                value = state.terminalCommandDraft,
                onValueChange = onCommandChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = connected && !running,
                placeholder = { Text(stringResource(R.string.mac_terminal_command_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (connected && !running) onRun() })
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
            ) {
                Button(
                    onClick = onRun,
                    enabled = connected && !running && state.terminalCommandDraft.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.mac_terminal_run))
                }
                OutlinedButton(
                    onClick = onStop,
                    enabled = connected && running,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.mac_terminal_stop))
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
        TerminalStatus.UNAVAILABLE -> if (state.terminalReason == "busy") {
            stringResource(R.string.mac_terminal_busy)
        } else {
            stringResource(R.string.mac_terminal_unavailable)
        }
        TerminalStatus.ERROR -> stringResource(R.string.mac_terminal_error)
        else -> stringResource(R.string.mac_terminal_idle)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
