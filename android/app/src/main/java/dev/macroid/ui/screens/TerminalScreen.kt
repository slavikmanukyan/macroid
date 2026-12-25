package dev.macroid.ui.screens

import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.macroid.R
import dev.macroid.protocol.TerminalStatus
import dev.macroid.service.ConnectionStatus
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.theme.GeistMono
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.MacroidTheme
import dev.macroid.ui.theme.macroid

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
    DarkSystemBars()
    MacroidTheme(darkTheme = true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .statusBarsPadding()
        ) {
            TerminalHeader(state = state, onBack = onBack)
            Text(
                text = state.terminalOutput.ifBlank { stringResource(R.string.mac_terminal_output_empty) },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(outputScroll)
                    .padding(horizontal = MacroidSpacing.screen, vertical = MacroidSpacing.grid),
                color = if (state.terminalOutput.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                style = MonoStyle
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerLow,
                        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                    )
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(MacroidSpacing.stack),
                verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
            ) {
                AnimatedVisibility(historyOpen && state.terminalHistory.isNotEmpty()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.mac_terminal_history),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = MacroidSpacing.stack)
                            )
                            MacroidButton(
                                text = stringResource(R.string.mac_terminal_history_copy),
                                onClick = onHistoryCopy,
                                kind = ButtonKind.LINK,
                                compact = true
                            )
                            MacroidButton(
                                text = stringResource(R.string.mac_terminal_history_clear),
                                onClick = onHistoryClear,
                                kind = ButtonKind.LINK,
                                compact = true
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            state.terminalHistory.asReversed().forEach { command ->
                                Text(
                                    text = command,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.small)
                                        .clickable(enabled = !running) {
                                            onHistorySelect(command)
                                            historyOpen = false
                                        }
                                        .padding(horizontal = MacroidSpacing.stack, vertical = 13.dp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MonoStyle,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.macroid.controlFill, RoundedCornerShape(18.dp))
                        .padding(start = MacroidSpacing.section, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "$",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = InputStyle
                    )
                    BasicTextField(
                        value = state.terminalCommandDraft,
                        onValueChange = onCommandChange,
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        enabled = connected && !running,
                        singleLine = true,
                        textStyle = InputStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(onSend = { if (connected && !running) onRun() }),
                        decorationBox = { inner ->
                            Box {
                                if (state.terminalCommandDraft.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.mac_terminal_command_hint),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = InputStyle,
                                        maxLines = 1
                                    )
                                }
                                inner()
                            }
                        }
                    )
                    RunButton(
                        running = running,
                        enabled = connected && (running || state.terminalCommandDraft.isNotBlank()),
                        onClick = if (running) onStop else onRun
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val hasHistory = state.terminalHistory.isNotEmpty()
                    ToolButton(
                        Icons.Outlined.KeyboardArrowUp,
                        R.string.mac_terminal_history_older,
                        hasHistory && !running,
                        onHistoryOlder
                    )
                    ToolButton(
                        Icons.Outlined.KeyboardArrowDown,
                        R.string.mac_terminal_history_newer,
                        hasHistory && !running,
                        onHistoryNewer
                    )
                    Spacer(Modifier.weight(1f))
                    MacroidButton(
                        text = stringResource(R.string.mac_terminal_history),
                        onClick = { historyOpen = !historyOpen },
                        icon = Icons.Outlined.History,
                        kind = ButtonKind.LINK,
                        enabled = hasHistory,
                        compact = true
                    )
                }
            }
        }
    }
}

private val MonoStyle = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontFamily = GeistMono)
private val InputStyle = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontFamily = GeistMono)

@Composable
private fun TerminalHeader(state: MacroidUiState, onBack: () -> Unit) {
    val failed = state.terminalStatus == TerminalStatus.PERMISSION_REQUIRED ||
        state.terminalStatus == TerminalStatus.FAILED ||
        state.terminalStatus == TerminalStatus.ERROR ||
        state.terminalStatus == TerminalStatus.UNAVAILABLE
    val badge = terminalBadge(state)
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = MacroidSpacing.tight),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackButton(onBack)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = MacroidSpacing.tight, end = MacroidSpacing.stack)
            ) {
                Text(
                    text = stringResource(R.string.mac_terminal),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = state.terminalCwd ?: stringResource(R.string.mac_terminal_cwd_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (badge != null) TerminalBadge(badge, terminalStatusText(state))
        }
        if (badge == null) {
            Text(
                text = terminalStatusText(state),
                modifier = Modifier.padding(horizontal = MacroidSpacing.screen, vertical = MacroidSpacing.tight),
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        HorizontalDivider(color = MaterialTheme.macroid.divider)
    }
}

private data class Badge(val text: String, val color: Color)

/** How the last command went, short enough for the header. Anything needing words gets a line instead. */
@Composable
private fun terminalBadge(state: MacroidUiState): Badge? {
    if (state.connection != ConnectionStatus.CONNECTED) return null
    return when (state.terminalStatus) {
        TerminalStatus.RUNNING -> Badge(
            stringResource(R.string.mac_terminal_running_short),
            MaterialTheme.macroid.warning
        )
        TerminalStatus.FINISHED -> {
            val code = state.terminalExitCode ?: 0
            Badge(
                stringResource(R.string.mac_terminal_exit, code),
                if (code == 0) MaterialTheme.macroid.success else MaterialTheme.macroid.danger
            )
        }
        TerminalStatus.FAILED -> Badge(
            stringResource(R.string.mac_terminal_exit, state.terminalExitCode ?: 1),
            MaterialTheme.macroid.danger
        )
        else -> null
    }
}

@Composable
private fun TerminalBadge(badge: Badge, description: String) {
    Row(
        modifier = Modifier
            .padding(end = MacroidSpacing.stack)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(Modifier.size(7.dp).background(badge.color, CircleShape))
        Text(
            badge.text,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = GeistMono),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun RunButton(running: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .pressable(enabled, MaterialTheme.shapes.medium, Role.Button, onClick)
            .size(44.dp)
            .background(
                if (running) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (running) Icons.Rounded.Stop else Icons.Outlined.ArrowUpward,
            contentDescription = stringResource(
                if (running) R.string.mac_terminal_stop else R.string.mac_terminal_run
            ),
            tint = if (running) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun ToolButton(icon: ImageVector, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(label),
            modifier = Modifier.size(22.dp)
        )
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
