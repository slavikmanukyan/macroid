package dev.macroid.ui.screens

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowDown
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.macroid.R
import dev.macroid.protocol.MAX_TERMINAL_COMMAND_CHARS
import dev.macroid.protocol.TerminalStatus
import dev.macroid.service.ConnectionStatus
import dev.macroid.terminal.TerminalBlock
import dev.macroid.terminal.TerminalScreenPolicy
import dev.macroid.terminal.TerminalTranscript
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.theme.GeistMono
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.MacroidTheme
import dev.macroid.ui.theme.macroid
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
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
    onHistoryClear: () -> Unit = {},
    onCopy: (String) -> Unit = {},
    onClearOutput: () -> Unit = {}
) {
    val connected = state.connection == ConnectionStatus.CONNECTED
    val running = state.terminalStatus == TerminalStatus.RUNNING
    val canRun = connected && !running && state.terminalCommandDraft.isNotBlank()
    val view = LocalView.current
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var wrap by rememberSaveable { mutableStateOf(true) }
    var historyOpen by remember { mutableStateOf(false) }
    var following by remember { mutableStateOf(true) }
    // The field owns its cursor, and reloads only when something other than typing sets the draft.
    var field by remember(state.terminalDraftRevision) {
        mutableStateOf(
            TextFieldValue(state.terminalCommandDraft, TextRange(state.terminalCommandDraft.length))
        )
    }
    val edit = { next: TextFieldValue ->
        if (next.text.length <= MAX_TERMINAL_COMMAND_CHARS) {
            val changed = next.text != field.text
            field = next
            if (changed) onCommandChange(next.text)
        }
    }
    val openKeyboard: () -> Unit = {
        focus.requestFocus()
        keyboard?.show()
    }
    val run = {
        if (canRun) {
            historyOpen = false
            following = true
            onRun()
        }
    }
    val reuse = { command: String ->
        historyOpen = false
        onHistorySelect(command)
        openKeyboard()
    }

    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    LaunchedEffect(Unit) {
        if (connected && state.terminalTranscript.blocks.isEmpty()) openKeyboard()
    }
    BackHandler(enabled = historyOpen) { historyOpen = false }
    DarkSystemBars()
    MacroidTheme(darkTheme = true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            // On its side with the keyboard up, a phone has no room for more than the command and its output.
            val cramped = LocalConfiguration.current.screenHeightDp < 480 && WindowInsets.isImeVisible
            if (!cramped) {
                TerminalHeader(
                    state = state,
                    wrap = wrap,
                    onWrapChange = { wrap = it },
                    onClearOutput = onClearOutput,
                    onBack = onBack,
                    modifier = Modifier.windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    )
                )
            }
            TerminalOutput(
                transcript = state.terminalTranscript,
                wrap = wrap,
                following = following,
                onFollowingChange = { following = it },
                onReuse = reuse,
                onCopy = onCopy,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (cramped) {
                            Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                        } else {
                            Modifier
                        }
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerLow,
                        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                    )
                    // The keyboard and the navigation bar overlap, so this takes the taller of the two.
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .padding(vertical = if (cramped) MacroidSpacing.grid else MacroidSpacing.stack),
                verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
            ) {
                AnimatedVisibility(historyOpen && state.terminalHistory.isNotEmpty()) {
                    // A command brought back with the arrows is not something being searched for.
                    val typed = if (state.terminalHistoryCursor >= state.terminalHistory.size) field.text else ""
                    HistoryPanel(
                        commands = remember(state.terminalHistory, typed) {
                            TerminalScreenPolicy.historyMatches(state.terminalHistory, typed)
                        },
                        onSelect = reuse,
                        onClear = onHistoryClear
                    )
                }
                Row(
                    modifier = Modifier
                        .padding(horizontal = MacroidSpacing.stack)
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
                        value = field,
                        onValueChange = edit,
                        // Always enabled: disabling it while a command runs would close the keyboard.
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focus)
                            .onPreviewKeyEvent { event ->
                                val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                                if (!enter || event.isShiftPressed) return@onPreviewKeyEvent false
                                if (event.type == KeyEventType.KeyDown) run()
                                true
                            },
                        maxLines = 4,
                        textStyle = InputStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(onSend = { run() }),
                        decorationBox = { inner ->
                            Box {
                                if (field.text.isEmpty()) {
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
                        enabled = connected && (running || canRun),
                        onClick = if (running) onStop else run
                    )
                }
                if (!cramped) {
                    KeyRow(
                        hasHistory = state.terminalHistory.isNotEmpty(),
                        onOlder = onHistoryOlder,
                        onNewer = onHistoryNewer,
                        onHistory = { historyOpen = !historyOpen },
                        onSymbol = { symbol ->
                            val start = field.selection.min
                            edit(
                                TextFieldValue(
                                    field.text.replaceRange(start, field.selection.max, symbol),
                                    TextRange(start + symbol.length)
                                )
                            )
                            openKeyboard()
                        }
                    )
                }
            }
        }
    }
}

private val MonoStyle = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontFamily = GeistMono)
private val InputStyle = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontFamily = GeistMono)

/** Stays at the end while output arrives or the keyboard opens, until you scroll up to read. */
@Composable
private fun TerminalOutput(
    transcript: TerminalTranscript,
    wrap: Boolean,
    following: Boolean,
    onFollowingChange: (Boolean) -> Unit,
    onReuse: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scroll = rememberScrollState()
    val slack = with(LocalDensity.current) { 16.dp.roundToPx() }
    val follow by rememberUpdatedState(following)
    LaunchedEffect(scroll) {
        var previous = scroll.value
        snapshotFlow { scroll.value to scroll.maxValue }.collect { (position, end) ->
            if (end == Int.MAX_VALUE) return@collect // Not laid out yet.
            val stay = TerminalScreenPolicy.follows(follow, previous, position, end, slack)
            previous = position
            if (stay != follow) onFollowingChange(stay)
            // A finger on the screen cancels this, which must not end the collection.
            if (stay && position < end) launch { scroll.scrollTo(end) }
        }
    }
    LaunchedEffect(following) {
        if (following) scroll.scrollTo(scroll.maxValue)
    }
    Box(modifier.fillMaxWidth()) {
        if (transcript.blocks.isEmpty()) {
            Text(
                text = stringResource(R.string.mac_terminal_output_empty),
                modifier = Modifier.padding(horizontal = MacroidSpacing.screen, vertical = MacroidSpacing.stack),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MonoStyle
            )
        }
        SelectionContainer {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = MacroidSpacing.stack)
            ) {
                transcript.blocks.forEachIndexed { index, block ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.macroid.divider)
                    CommandBlock(block, wrap, onReuse, onCopy)
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = !following,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(MacroidSpacing.stack)
        ) {
            IconButton(
                onClick = { onFollowingChange(true) },
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            ) {
                Icon(
                    Icons.Outlined.KeyboardDoubleArrowDown,
                    contentDescription = stringResource(R.string.mac_terminal_jump_to_end),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun CommandBlock(
    block: TerminalBlock,
    wrap: Boolean,
    onReuse: (String) -> Unit,
    onCopy: (String) -> Unit
) {
    // Plenty of tools report progress on stderr, so it is set apart without looking like a failure.
    val stderr = MaterialTheme.macroid.warning
    val output = remember(block.chunks, stderr) {
        buildAnnotatedString {
            block.chunks.forEach { chunk ->
                if (chunk.stderr) withStyle(SpanStyle(color = stderr)) { append(chunk.text) } else append(chunk.text)
            }
        }.let { it.subSequence(0, it.text.trimEnd('\n').length) }
    }
    DisableSelection {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = stringResource(R.string.mac_terminal_reuse),
                    role = Role.Button
                ) { onReuse(block.command) }
                .heightIn(min = 48.dp)
                .padding(start = MacroidSpacing.screen, end = MacroidSpacing.tight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            Text(
                text = "$ ${block.command}",
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = MacroidSpacing.grid),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MonoStyle
            )
            BlockResult(block)
            if (output.isNotEmpty()) {
                IconButton(onClick = { onCopy(block.output) }) {
                    Icon(
                        Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.mac_terminal_copy_output),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
    if (output.isNotEmpty()) {
        Text(
            text = output,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                .padding(start = MacroidSpacing.screen, end = MacroidSpacing.screen, bottom = MacroidSpacing.stack),
            color = MaterialTheme.colorScheme.onSurface,
            style = MonoStyle,
            softWrap = wrap
        )
    }
}

@Composable
private fun BlockResult(block: TerminalBlock) {
    val code = block.exitCode ?: if (block.status == TerminalStatus.FAILED) 1 else 0
    val text = when (block.status) {
        TerminalStatus.FINISHED, TerminalStatus.FAILED -> stringResource(R.string.mac_terminal_exit, code)
        TerminalStatus.STOPPED -> stringResource(R.string.mac_terminal_stopped_short)
        else -> return
    }
    Text(
        text = text,
        modifier = Modifier.padding(end = if (block.chunks.isEmpty()) MacroidSpacing.stack else 0.dp),
        color = if (code != 0) MaterialTheme.macroid.danger else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = GeistMono)
    )
}

@Composable
private fun HistoryPanel(commands: List<String>, onSelect: (String) -> Unit, onClear: () -> Unit) {
    Column(Modifier.padding(horizontal = MacroidSpacing.stack)) {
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
                text = stringResource(R.string.mac_terminal_history_clear),
                onClick = onClear,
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
            commands.forEach { command ->
                Text(
                    text = command,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onSelect(command) }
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

/** History on the edges, and between them the characters a phone keyboard hides. */
@Composable
private fun KeyRow(
    hasHistory: Boolean,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onHistory: () -> Unit,
    onSymbol: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MacroidSpacing.tight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolButton(Icons.Outlined.KeyboardArrowUp, R.string.mac_terminal_history_older, hasHistory, onOlder)
        ToolButton(Icons.Outlined.KeyboardArrowDown, R.string.mac_terminal_history_newer, hasHistory, onNewer)
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.small)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TerminalScreenPolicy.symbols.forEach { symbol ->
                KeyCap(symbol, symbol, minWidth = 40.dp) { onSymbol(symbol) }
            }
        }
        ToolButton(Icons.Outlined.History, R.string.mac_terminal_history, hasHistory, onHistory)
    }
}

@Composable
private fun TerminalHeader(
    state: MacroidUiState,
    wrap: Boolean,
    onWrapChange: (Boolean) -> Unit,
    onClearOutput: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val connected = state.connection == ConnectionStatus.CONNECTED
    Column(modifier.fillMaxWidth()) {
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
                    .padding(start = MacroidSpacing.tight, end = MacroidSpacing.grid)
            ) {
                Text(
                    text = stringResource(R.string.mac_terminal),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = state.terminalCwd?.let { TerminalScreenPolicy.shortPath(it) }
                        ?: stringResource(R.string.mac_terminal_cwd_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (connected && state.terminalStatus == TerminalStatus.RUNNING) {
                TerminalBadge(
                    Badge(stringResource(R.string.mac_terminal_running_short), MaterialTheme.macroid.warning),
                    stringResource(R.string.mac_terminal_running)
                )
            }
            if (state.terminalTranscript.blocks.isNotEmpty()) {
                val wrapState = stringResource(if (wrap) R.string.state_on else R.string.state_off)
                IconButton(
                    onClick = { onWrapChange(!wrap) },
                    modifier = Modifier.semantics { stateDescription = wrapState }
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.WrapText,
                        contentDescription = stringResource(R.string.mac_terminal_wrap),
                        tint = if (wrap) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
                ToolButton(Icons.Outlined.DeleteSweep, R.string.mac_terminal_clear_output, true, onClearOutput)
            }
        }
        terminalProblem(state)?.let { problem ->
            Text(
                text = problem,
                modifier = Modifier.padding(horizontal = MacroidSpacing.screen, vertical = MacroidSpacing.grid),
                color = if (connected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        HorizontalDivider(color = MaterialTheme.macroid.divider)
    }
}

private data class Badge(val text: String, val color: Color)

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

/** What keeps commands from running, or null. How a command ended is shown next to it. */
@Composable
private fun terminalProblem(state: MacroidUiState): String? {
    if (state.connection != ConnectionStatus.CONNECTED) {
        return stringResource(R.string.mac_terminal_disconnected)
    }
    return when (state.terminalStatus) {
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
        else -> null
    }
}
