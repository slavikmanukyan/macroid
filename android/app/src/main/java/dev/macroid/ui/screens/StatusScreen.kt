package dev.macroid.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.filedrop.FileTransferHistoryEntry
import dev.macroid.service.ConnectionStatus
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.SyncedClipboardItem
import dev.macroid.ui.TailscaleHint
import dev.macroid.ui.canRetryConnection
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.macroid
import java.text.DateFormat
import kotlinx.coroutines.launch

enum class ActivityTab { CLIPBOARD, FILES }

@Composable
fun StatusScreen(
    state: MacroidUiState,
    showNotificationRationale: Boolean = false,
    onAllowNotifications: () -> Unit = {},
    onDismissNotificationRationale: () -> Unit = {},
    onPair: () -> Unit,
    onSettings: () -> Unit,
    onPushClipboard: () -> Unit,
    onSyncEnabledChange: (Boolean) -> Unit,
    onCopyRecent: (SyncedClipboardItem) -> Unit,
    onClearRecent: () -> Unit,
    onClearFileHistory: () -> Unit = {},
    onCancelMedia: () -> Unit = {},
    onSendFile: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onAcceptFileDrop: () -> Unit = {},
    onDeclineFileDrop: () -> Unit = {},
    onCancelFileDrop: () -> Unit = {},
    onQuickAction: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenScreen: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
    onStopTerminal: () -> Unit = {},
    onRetryConnection: () -> Unit = {},
    onFeedbackShown: () -> Unit = {},
    initialTab: ActivityTab = ActivityTab.CLIPBOARD
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.feedbackNonce) {
        val message = state.feedback
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            onFeedbackShown()
        }
    }
    val syncing = state.syncEnabled && !state.paused
    val live = state.connection == ConnectionStatus.CONNECTED && syncing
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HomeHeader(state = state, onSettings = onSettings) },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        MacroidColumn(padding, spacing = MacroidSpacing.stack) {
            ConnectionNotice(state = state, onRetry = onRetryConnection)
            if (showNotificationRationale) {
                MacroidNotice(
                    emphasis = Emphasis.STANDARD,
                    icon = Icons.Outlined.Notifications,
                    title = stringResource(R.string.notification_permission_title),
                    message = stringResource(R.string.notification_permission_body)
                ) {
                    MacroidButton(
                        text = stringResource(R.string.notification_permission_allow),
                        onClick = onAllowNotifications,
                        kind = ButtonKind.PRIMARY,
                        compact = true
                    )
                    MacroidButton(
                        text = stringResource(R.string.notification_permission_later),
                        onClick = onDismissNotificationRationale,
                        kind = ButtonKind.LINK,
                        compact = true
                    )
                }
            }
            if (!state.isPaired) {
                OnboardingCard(onPair = onPair)
            }
            TransferCard(
                state = state,
                onAccept = onAcceptFileDrop,
                onDecline = onDeclineFileDrop,
                onCancelFileDrop = onCancelFileDrop,
                onCancelMedia = onCancelMedia,
                onOpenDownloads = onOpenDownloads
            )
            if (state.terminalStatus == "running") {
                MacroidNotice(
                    emphasis = Emphasis.STANDARD,
                    icon = Icons.Outlined.Terminal,
                    title = stringResource(R.string.mac_terminal_home_running)
                ) {
                    MacroidButton(
                        text = stringResource(R.string.mac_terminal_stop),
                        onClick = onStopTerminal,
                        enabled = state.connection == ConnectionStatus.CONNECTED,
                        compact = true
                    )
                }
            }
            if (state.isPaired) {
                Actions(
                    syncing = syncing,
                    live = live,
                    onPushClipboard = onPushClipboard,
                    onSendFile = onSendFile,
                    onOpenScreen = onOpenScreen,
                    onOpenTerminal = onOpenTerminal
                )
                QuickActions(
                    enabled = live,
                    onQuickAction = onQuickAction,
                    onOpenUrl = onOpenUrl
                )
                MacroidGroup {
                    MacroidSwitchRow(
                        title = stringResource(R.string.sync_toggle),
                        subtitle = if (
                            state.shizukuAutoSync && state.shizukuStatus == ShizukuAutoSyncStatus.ACTIVE
                        ) {
                            stringResource(R.string.status_auto_sync_active)
                        } else {
                            stringResource(R.string.sync_toggle_body)
                        },
                        icon = Icons.Outlined.Sync,
                        checked = state.syncEnabled,
                        onCheckedChange = onSyncEnabledChange
                    )
                }
            }
            if (state.isPaired || state.recentItems.isNotEmpty() || state.fileHistory.isNotEmpty()) {
                Spacer(Modifier.height(MacroidSpacing.tight))
                ActivitySection(
                    initialTab = initialTab,
                    clips = state.recentItems,
                    files = state.fileHistory,
                    onCopy = onCopyRecent,
                    onClearClips = onClearRecent,
                    onClearFiles = onClearFileHistory,
                    onOpenDownloads = onOpenDownloads
                )
            }
        }
    }
}

/** The Mac this phone talks to is the title; its state sits right under it. */
@Composable
private fun HomeHeader(state: MacroidUiState, onSettings: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = MacroidSpacing.maxContentWidth)
                .fillMaxWidth()
                .padding(horizontal = MacroidSpacing.screen)
                .padding(top = MacroidSpacing.section, bottom = MacroidSpacing.stack),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = MacroidSpacing.tight),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (state.isPaired) {
                        state.peerName ?: stringResource(R.string.paired_mac)
                    } else {
                        stringResource(R.string.app_name)
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                StatusLine(state)
            }
            Box(
                modifier = Modifier
                    .pressable(true, CircleShape, Role.Button, onSettings)
                    .size(48.dp)
                    .cardSurface(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.settings),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/** The header names the state. This explains it when something needs fixing. */
@Composable
private fun ConnectionNotice(state: MacroidUiState, onRetry: () -> Unit) {
    val canRetry = canRetryConnection(state.connection, state.isPaired, state.syncEnabled, state.paused)
    val hasHint = TailscaleHint.isVisible(state.tailscaleHint)
    if (!canRetry && !hasHint) return
    MacroidNotice(
        emphasis = if (canRetry) Emphasis.ERROR else Emphasis.WARNING,
        icon = if (canRetry) Icons.Outlined.ErrorOutline else Icons.Outlined.WarningAmber,
        title = if (canRetry) {
            stringResource(R.string.status_unreachable)
        } else {
            stringResource(R.string.tailscale_check_title)
        },
        message = if (hasHint) state.tailscaleHint else stringResource(R.string.tailscale_hint_unreachable),
        actions = if (canRetry) {
            {
                MacroidButton(
                    text = stringResource(R.string.retry_connection),
                    onClick = onRetry,
                    kind = ButtonKind.PRIMARY,
                    compact = true
                )
            }
        } else {
            null
        }
    )
}

/** The launcher icon, drawn as the tile people will look for on their home screen. */
@Composable
private fun AppMark() {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(colorResource(R.color.macroid_icon_background))
            .border(1.dp, MaterialTheme.macroid.divider, MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center
    ) {
        // The adaptive icon's outer third is bleed, so it is drawn past the tile and clipped.
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.requiredSize(84.dp)
        )
    }
}

@Composable
private fun OnboardingCard(onPair: () -> Unit) {
    MacroidCard(emphasis = Emphasis.STANDARD, spacing = MacroidSpacing.section) {
        AppMark()
        Text(
            stringResource(R.string.onboarding_title),
            style = MaterialTheme.typography.headlineSmall
        )
        listOf(
            R.string.onboarding_step_tailscale,
            R.string.onboarding_step_mac,
            R.string.onboarding_step_scan
        ).forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(MaterialTheme.macroid.controlFill, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(stringResource(step), style = MaterialTheme.typography.bodyMedium)
            }
        }
        MacroidButton(
            text = stringResource(R.string.pair_with_mac),
            onClick = onPair,
            kind = ButtonKind.PRIMARY,
            icon = Icons.Outlined.QrCodeScanner,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun Actions(
    syncing: Boolean,
    live: Boolean,
    onPushClipboard: () -> Unit,
    onSendFile: () -> Unit,
    onOpenScreen: () -> Unit,
    onOpenTerminal: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        val shape = MaterialTheme.shapes.large
        // The loudest thing on screen is whatever helps most: pushing, or Retry when the Mac is gone.
        val ink = if (live) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressable(syncing, shape, Role.Button, onPushClipboard)
                .then(
                    if (live) {
                        Modifier.background(MaterialTheme.colorScheme.primary, shape)
                    } else {
                        Modifier.cardSurface(shape)
                    }
                )
                .heightIn(min = 68.dp)
                .padding(horizontal = MacroidSpacing.screen, vertical = MacroidSpacing.stack),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            Column(Modifier.weight(1f).padding(start = MacroidSpacing.tight)) {
                Text(
                    stringResource(R.string.push_clipboard),
                    style = MaterialTheme.typography.titleMedium,
                    color = ink
                )
                Text(
                    stringResource(R.string.push_clipboard_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = ink.copy(alpha = 0.68f)
                )
            }
            Icon(
                imageVector = Icons.Outlined.ArrowUpward,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(26.dp)
            )
        }
        Row(
            modifier = Modifier.height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            ActionTile(
                label = stringResource(R.string.send_file),
                icon = Icons.Outlined.UploadFile,
                enabled = live,
                onClick = onSendFile,
                modifier = Modifier.weight(1f)
            )
            ActionTile(
                label = stringResource(R.string.view_mac_screen),
                icon = Icons.Outlined.Monitor,
                enabled = live,
                onClick = onOpenScreen,
                modifier = Modifier.weight(1f)
            )
            ActionTile(
                label = stringResource(R.string.mac_terminal),
                icon = Icons.Outlined.Terminal,
                enabled = live,
                onClick = onOpenTerminal,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ActionTile(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .pressable(enabled, MaterialTheme.shapes.large, Role.Button, onClick)
            .cardSurface(MaterialTheme.shapes.large)
            .heightIn(min = 96.dp)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = MacroidSpacing.stack)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickActions(
    enabled: Boolean,
    onQuickAction: (String) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var confirmLock by remember { mutableStateOf(false) }
    var urlSheetOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MacroidSpacing.grid)
    ) {
        QuickAction(
            label = stringResource(R.string.action_lock_mac_short),
            icon = Icons.Outlined.Lock,
            enabled = enabled,
            onClick = { confirmLock = true },
            modifier = Modifier.weight(1f)
        )
        QuickAction(
            label = stringResource(R.string.action_pause_media_short),
            icon = Icons.Outlined.Pause,
            enabled = enabled,
            onClick = { onQuickAction("pause_media") },
            modifier = Modifier.weight(1f)
        )
        QuickAction(
            label = stringResource(R.string.action_toggle_mute_short),
            icon = Icons.AutoMirrored.Outlined.VolumeOff,
            enabled = enabled,
            onClick = { onQuickAction("toggle_mute") },
            modifier = Modifier.weight(1f)
        )
        QuickAction(
            label = stringResource(R.string.action_open_url_short),
            icon = Icons.Outlined.Link,
            enabled = enabled,
            onClick = { urlSheetOpen = true },
            modifier = Modifier.weight(1f)
        )
    }
    if (confirmLock) {
        AlertDialog(
            onDismissRequest = { confirmLock = false },
            title = { Text(stringResource(R.string.lock_mac_confirm_title)) },
            text = { Text(stringResource(R.string.lock_mac_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLock = false
                        onQuickAction("lock_mac")
                    }
                ) { Text(stringResource(R.string.lock_mac_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLock = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    if (urlSheetOpen) {
        OpenUrlSheet(
            enabled = enabled,
            onOpenUrl = onOpenUrl,
            onDismiss = { urlSheetOpen = false }
        )
    }
}

@Composable
private fun QuickAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.pressable(enabled, MaterialTheme.shapes.large, Role.Button, onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .cardSurface(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(22.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenUrlSheet(
    enabled: Boolean,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (enabled && draft.isNotBlank()) {
            onOpenUrl(draft)
            scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = MacroidSpacing.hero)
                .padding(bottom = MacroidSpacing.hero),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.tight)) {
                Text(stringResource(R.string.action_open_url), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.quick_actions_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            MacroidTextField(
                value = draft,
                onValueChange = { draft = it },
                label = stringResource(R.string.action_open_url_label),
                placeholder = stringResource(R.string.action_open_url_hint),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() })
            )
            MacroidButton(
                text = stringResource(R.string.action_open_url_short),
                onClick = submit,
                kind = ButtonKind.PRIMARY,
                enabled = enabled && draft.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ActivitySection(
    initialTab: ActivityTab,
    clips: List<SyncedClipboardItem>,
    files: List<FileTransferHistoryEntry>,
    onCopy: (SyncedClipboardItem) -> Unit,
    onClearClips: () -> Unit,
    onClearFiles: () -> Unit,
    onOpenDownloads: () -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MacroidSegmented(
                options = ActivityTab.entries,
                selected = tab,
                onSelect = { tab = it },
                label = {
                    stringResource(
                        when (it) {
                            ActivityTab.CLIPBOARD -> R.string.activity_tab_clipboard
                            ActivityTab.FILES -> R.string.activity_tab_files
                        }
                    )
                },
                modifier = Modifier.width(204.dp)
            )
            MacroidButton(
                text = stringResource(R.string.clear_recent),
                onClick = if (tab == ActivityTab.CLIPBOARD) onClearClips else onClearFiles,
                enabled = if (tab == ActivityTab.CLIPBOARD) clips.isNotEmpty() else files.isNotEmpty(),
                kind = ButtonKind.LINK,
                compact = true
            )
        }
        MacroidGroup(Modifier.animateContentSize()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "activity"
            ) { current ->
                Column {
                    when (current) {
                        ActivityTab.CLIPBOARD -> ClipRows(clips, onCopy)
                        ActivityTab.FILES -> FileRows(files, onOpenDownloads)
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipRows(items: List<SyncedClipboardItem>, onCopy: (SyncedClipboardItem) -> Unit) {
    if (items.isEmpty()) {
        EmptyRow(stringResource(R.string.recent_empty))
        return
    }
    items.forEachIndexed { index, item ->
        if (index > 0) RowDivider()
        val inbound = item.direction == "in"
        MacroidRow(
            title = item.preview.ifBlank { stringResource(R.string.empty_clipboard) },
            titleMaxLines = 1,
            titleOverflow = TextOverflow.Ellipsis,
            subtitle = stringResource(if (inbound) R.string.direction_in else R.string.direction_out),
            icon = directionIcon(inbound),
            onClick = { onCopy(item) },
            onClickLabel = stringResource(R.string.copy_recent_item)
        )
    }
}

@Composable
private fun FileRows(items: List<FileTransferHistoryEntry>, onOpenDownloads: () -> Unit) {
    if (items.isEmpty()) {
        EmptyRow(stringResource(R.string.file_history_empty))
    }
    items.take(8).forEachIndexed { index, item ->
        if (index > 0) RowDivider()
        MacroidRow(
            title = item.filename,
            titleMaxLines = 1,
            titleOverflow = TextOverflow.Ellipsis,
            subtitle = stringResource(
                R.string.file_history_detail,
                fileKindLabel(item.kind),
                android.text.format.DateUtils.formatSameDayTime(
                    item.recordedAtMs,
                    System.currentTimeMillis(),
                    DateFormat.MEDIUM,
                    DateFormat.SHORT
                )
            ),
            icon = when (item.kind) {
                FileTransferHistoryEntry.Kind.RECEIVED -> directionIcon(inbound = true)
                FileTransferHistoryEntry.Kind.SENT,
                FileTransferHistoryEntry.Kind.DELIVERED -> directionIcon(inbound = false)
                else -> Icons.Outlined.Close
            }
        )
    }
    RowDivider()
    MacroidRow(
        title = stringResource(R.string.open_downloads),
        titleColor = MaterialTheme.colorScheme.primary,
        icon = Icons.Outlined.Folder,
        iconTint = MaterialTheme.colorScheme.primary,
        onClick = onOpenDownloads
    )
}

internal fun directionIcon(inbound: Boolean): ImageVector =
    if (inbound) Icons.AutoMirrored.Outlined.CallReceived else Icons.AutoMirrored.Outlined.CallMade

@Composable
private fun fileKindLabel(kind: FileTransferHistoryEntry.Kind): String = stringResource(
    when (kind) {
        FileTransferHistoryEntry.Kind.RECEIVED -> R.string.file_kind_received
        FileTransferHistoryEntry.Kind.SENT -> R.string.file_kind_sent
        FileTransferHistoryEntry.Kind.DELIVERED -> R.string.file_kind_delivered
        FileTransferHistoryEntry.Kind.DECLINED -> R.string.file_kind_declined
        FileTransferHistoryEntry.Kind.CANCELLED -> R.string.file_kind_cancelled
        FileTransferHistoryEntry.Kind.FAILED -> R.string.file_kind_failed
    }
)
