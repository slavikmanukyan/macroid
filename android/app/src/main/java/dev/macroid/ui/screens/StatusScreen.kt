package dev.macroid.ui.screens

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.service.ConnectionStatus
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.ConnectionTone
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.SyncedClipboardItem
import dev.macroid.ui.TailscaleHint
import dev.macroid.ui.canRetryConnection
import dev.macroid.ui.connectionTone
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.StatusConnectingDark
import dev.macroid.ui.theme.StatusConnectingLight
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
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
    onCopyHost: (String) -> Boolean = { false },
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
    onFeedbackShown: () -> Unit = {}
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val hostCopied = stringResource(R.string.host_copied)
    LaunchedEffect(state.feedbackNonce) {
        val message = state.feedback
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            onFeedbackShown()
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            MacroidTopBar(
                title = stringResource(R.string.app_name),
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.settings)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = MacroidSpacing.screen)
                .padding(top = MacroidSpacing.grid, bottom = MacroidSpacing.hero)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            if (!state.isPaired) {
                PairHeroCard(onPair = onPair)
            }
            if (showNotificationRationale) {
                NotificationPermissionBanner(
                    onAllow = onAllowNotifications,
                    onDismiss = onDismissNotificationRationale
                )
            }
            ConnectionCard(
                state = state,
                onRetry = onRetryConnection,
                onCopyHost = { host ->
                    if (onCopyHost(host)) {
                        scope.launch { snackbarHostState.showSnackbar(hostCopied) }
                    }
                }
            )
            if (state.isPaired) {
                PrimaryActionRow(
                    enabled = state.syncEnabled && !state.paused,
                    onPushClipboard = onPushClipboard,
                    onSendFile = onSendFile
                )
                OutlinedButton(
                    onClick = onOpenScreen,
                    enabled = state.connection == ConnectionStatus.CONNECTED && state.syncEnabled && !state.paused,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.view_mac_screen))
                }
                OutlinedButton(
                    onClick = onOpenTerminal,
                    enabled = state.connection == ConnectionStatus.CONNECTED && state.syncEnabled && !state.paused,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.mac_terminal))
                }
                if (state.terminalStatus == "running") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
                    ) {
                        Text(
                            stringResource(R.string.mac_terminal_home_running),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            stringResource(R.string.mac_terminal_running),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onStopTerminal,
                            enabled = state.connection == ConnectionStatus.CONNECTED,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.mac_terminal_stop))
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onOpenDownloads,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.open_downloads))
            }
            TransferCard(
                state = state,
                onAccept = onAcceptFileDrop,
                onDecline = onDeclineFileDrop,
                onCancelFileDrop = onCancelFileDrop,
                onCancelMedia = onCancelMedia,
                onOpenDownloads = onOpenDownloads
            )
            SyncToggleCard(
                checked = state.syncEnabled,
                onCheckedChange = onSyncEnabledChange
            )
            QuickActionsCard(
                enabled = state.isPaired && state.syncEnabled && !state.paused,
                onQuickAction = onQuickAction,
                onOpenUrl = onOpenUrl
            )
            if (TailscaleHint.isVisible(state.tailscaleHint)) {
                HintBanner(
                    text = state.tailscaleHint,
                    icon = Icons.Outlined.Info
                )
            }
            FileHistoryList(
                items = state.fileHistory,
                onClear = onClearFileHistory
            )
            RecentList(
                items = state.recentItems,
                onCopy = onCopyRecent,
                onClear = onClearRecent
            )
        }
    }
}

@Composable
private fun PairHeroCard(onPair: () -> Unit) {
    MacroidCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Icon(
            imageVector = Icons.Outlined.Devices,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(32.dp)
        )
        Text(
            stringResource(R.string.pair_with_mac),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            stringResource(R.string.not_paired_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Button(onClick = onPair, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pair_with_mac))
        }
    }
}

@Composable
private fun PrimaryActionRow(
    enabled: Boolean,
    onPushClipboard: () -> Unit,
    onSendFile: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
    ) {
        Button(
            onClick = onPushClipboard,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = null,
                modifier = Modifier
                    .padding(end = MacroidSpacing.grid)
                    .size(18.dp)
            )
            Text(stringResource(R.string.push_clipboard))
        }
        OutlinedButton(
            onClick = onSendFile,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.UploadFile,
                contentDescription = null,
                modifier = Modifier
                    .padding(end = MacroidSpacing.grid)
                    .size(18.dp)
            )
            Text(stringResource(R.string.send_file))
        }
    }
}

@Composable
private fun NotificationPermissionBanner(
    onAllow: () -> Unit,
    onDismiss: () -> Unit
) {
    MacroidCard {
        Row(
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Notifications,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                stringResource(R.string.notification_permission_title),
                style = MaterialTheme.typography.titleMedium
            )
        }
        Text(
            stringResource(R.string.notification_permission_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
            Button(onClick = onAllow) {
                Text(stringResource(R.string.notification_permission_allow))
            }
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.notification_permission_later))
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    state: MacroidUiState,
    onRetry: () -> Unit,
    onCopyHost: (String) -> Unit
) {
    val tone = connectionTone(state.connection, state.syncEnabled, state.paused)
    val statusColor = connectionToneColor(tone)
    val statusIcon = connectionToneIcon(tone)
    val statusDescription = connectionToneDescription(tone)
    MacroidCard {
        Text(
            stringResource(R.string.connection_status),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            Surface(
                shape = CircleShape,
                color = statusColor.copy(alpha = 0.16f),
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = statusDescription,
                    tint = statusColor,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.tight)) {
                Text(connectionLabel(state), style = MaterialTheme.typography.headlineSmall)
                if (state.isPaired) {
                    Text(
                        text = state.peerName ?: stringResource(R.string.paired_mac),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (canRetryConnection(state.connection, state.isPaired, state.syncEnabled, state.paused)) {
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.retry_connection))
            }
        }
        if (state.shizukuAutoSync && state.shizukuStatus == ShizukuAutoSyncStatus.ACTIVE) {
            Text(
                stringResource(R.string.status_auto_sync_active),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (state.isPaired) {
            val host = state.pairedHost ?: stringResource(R.string.unknown_host)
            val copyHostLabel = stringResource(R.string.copy_host)
            Surface(
                onClick = { onCopyHost(host) },
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.semantics { contentDescription = copyHostLabel }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(host, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun SyncToggleCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    MacroidCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = MacroidSpacing.section),
                verticalArrangement = Arrangement.spacedBy(MacroidSpacing.tight)
            ) {
                Text(stringResource(R.string.sync_toggle), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.sync_toggle_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun connectionToneColor(tone: ConnectionTone): Color {
    val dark = isSystemInDarkTheme()
    return when (tone) {
        ConnectionTone.CONNECTED -> MaterialTheme.colorScheme.primary
        ConnectionTone.CONNECTING -> if (dark) StatusConnectingDark else StatusConnectingLight
        ConnectionTone.ERROR -> MaterialTheme.colorScheme.error
        ConnectionTone.DISCONNECTED -> MaterialTheme.colorScheme.outline
    }
}

private fun connectionToneIcon(tone: ConnectionTone): ImageVector = when (tone) {
    ConnectionTone.CONNECTED -> Icons.Filled.CheckCircle
    ConnectionTone.CONNECTING -> Icons.Filled.Sync
    ConnectionTone.ERROR -> Icons.Filled.Error
    ConnectionTone.DISCONNECTED -> Icons.Outlined.CloudOff
}

@Composable
private fun connectionToneDescription(tone: ConnectionTone): String = when (tone) {
    ConnectionTone.CONNECTED -> stringResource(R.string.connection_status_connected)
    ConnectionTone.CONNECTING -> stringResource(R.string.connection_status_connecting)
    ConnectionTone.ERROR -> stringResource(R.string.connection_status_error)
    ConnectionTone.DISCONNECTED -> stringResource(R.string.connection_status_disconnected)
}

@Composable
private fun QuickActionsCard(
    enabled: Boolean,
    onQuickAction: (String) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var urlDraft by remember { mutableStateOf("") }
    var urlExpanded by remember { mutableStateOf(false) }
    var confirmLock by remember { mutableStateOf(false) }
    MacroidCard {
        Text(stringResource(R.string.quick_actions), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.quick_actions_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            CompactActionChip(
                label = stringResource(R.string.action_lock_mac),
                icon = Icons.Filled.Lock,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                onClick = { confirmLock = true }
            )
            CompactActionChip(
                label = stringResource(R.string.action_pause_media),
                icon = Icons.Filled.Pause,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                onClick = { onQuickAction("pause_media") }
            )
            CompactActionChip(
                label = stringResource(R.string.action_toggle_mute),
                icon = Icons.AutoMirrored.Filled.VolumeOff,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                onClick = { onQuickAction("toggle_mute") }
            )
        }
        TextButton(
            onClick = { urlExpanded = !urlExpanded },
            enabled = enabled
        ) {
            Text(stringResource(R.string.action_open_url_expand))
        }
        if (urlExpanded) {
            OutlinedTextField(
                value = urlDraft,
                onValueChange = { urlDraft = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.action_open_url_hint)) },
                singleLine = true,
                enabled = enabled
            )
            OutlinedButton(
                onClick = { onOpenUrl(urlDraft) },
                enabled = enabled && urlDraft.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.action_open_url)) }
        }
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
}

@Composable
private fun CompactActionChip(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.tight)
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2)
        }
    }
}

@Composable
private fun FileHistoryList(
    items: List<dev.macroid.filedrop.FileTransferHistoryEntry>,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.file_history_title), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onClear, enabled = items.isNotEmpty()) {
            Text(stringResource(R.string.file_history_clear))
        }
    }
    if (items.isEmpty()) {
        Text(
            stringResource(R.string.file_history_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        items.take(8).forEach { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(MacroidSpacing.section)) {
                    Text(item.summary())
                }
            }
        }
    }
}

@Composable
private fun RecentList(
    items: List<SyncedClipboardItem>,
    onCopy: (SyncedClipboardItem) -> Unit,
    onClear: () -> Unit
) {
    SectionHeader(
        title = stringResource(R.string.recent_items),
        trailing = {
            TextButton(onClick = onClear, enabled = items.isNotEmpty()) {
                Text(stringResource(R.string.clear_recent))
            }
        }
    )
    if (items.isEmpty()) {
        MacroidCard {
            EmptyState(
                icon = Icons.Outlined.ContentPaste,
                title = stringResource(R.string.recent_empty_title),
                body = stringResource(R.string.recent_empty)
            )
        }
    } else {
        items.forEach { item ->
            MacroidCard(
                onClick = { onCopy(item) },
                onClickLabel = stringResource(R.string.copy_recent_item)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.section),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.tight)
                    ) {
                        Text(
                            item.preview.ifBlank { stringResource(R.string.empty_clipboard) },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = if (item.direction == "in") {
                                stringResource(R.string.direction_in)
                            } else {
                                stringResource(R.string.direction_out)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun connectionLabel(state: MacroidUiState): String {
    if (!state.syncEnabled) return stringResource(R.string.status_sync_off)
    if (state.paused) return stringResource(R.string.status_paused)
    return when (state.connection) {
        ConnectionStatus.CONNECTED -> stringResource(R.string.status_connected)
        ConnectionStatus.CONNECTING -> stringResource(R.string.status_connecting)
        ConnectionStatus.UNREACHABLE -> stringResource(R.string.status_unreachable)
        ConnectionStatus.PAUSED -> stringResource(R.string.status_paused)
        ConnectionStatus.DISCONNECTED -> stringResource(R.string.status_disconnected)
        ConnectionStatus.UNPAIRED -> stringResource(R.string.status_unpaired)
    }
}
