package dev.macroid.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
    onCancelMedia: () -> Unit = {},
    onSendFile: () -> Unit = {},
    onAcceptFileDrop: () -> Unit = {},
    onDeclineFileDrop: () -> Unit = {},
    onCancelFileDrop: () -> Unit = {},
    onQuickAction: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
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
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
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
                .padding(MacroidSpacing.screen)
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
            }
            FileDropSection(
                state = state,
                onAccept = onAcceptFileDrop,
                onDecline = onDeclineFileDrop,
                onCancel = onCancelFileDrop
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.sync_toggle), style = MaterialTheme.typography.titleMedium)
                Switch(checked = state.syncEnabled, onCheckedChange = onSyncEnabledChange)
            }
            QuickActionsCard(
                enabled = state.isPaired && state.syncEnabled && !state.paused,
                onQuickAction = onQuickAction,
                onOpenUrl = onOpenUrl
            )
            if (TailscaleHint.isVisible(state.tailscaleHint)) {
                Text(
                    text = state.tailscaleHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.mediaProgress?.let { progress ->
                Text(state.mediaTransferLabel ?: stringResource(R.string.media_sending))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = onCancelMedia, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.media_transfer_cancel))
                }
            }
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MacroidSpacing.card),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            Text(stringResource(R.string.pair_with_mac), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.not_paired_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onPair, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.pair_with_mac))
            }
        }
    }
}

@Composable
private fun PrimaryActionRow(
    enabled: Boolean,
    onPushClipboard: () -> Unit,
    onSendFile: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
    ) {
        Button(
            onClick = onPushClipboard,
            enabled = enabled,
            modifier = Modifier.weight(1f)
        ) {
            Text(stringResource(R.string.push_clipboard))
        }
        OutlinedButton(
            onClick = onSendFile,
            enabled = enabled,
            modifier = Modifier.weight(1f)
        ) {
            Text(stringResource(R.string.send_file))
        }
    }
}

@Composable
private fun FileDropSection(
    state: MacroidUiState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onCancel: () -> Unit
) {
    state.pendingFileDrop?.let { pending ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(MacroidSpacing.card),
                verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
            ) {
                Text(stringResource(R.string.file_drop_incoming_title), style = MaterialTheme.typography.titleMedium)
                Text(pending.filename, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.file_drop_incoming_body, pending.byteLength, pending.senderName),
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
                    Button(onClick = onAccept) { Text(stringResource(R.string.file_drop_accept)) }
                    OutlinedButton(onClick = onDecline) { Text(stringResource(R.string.file_drop_decline)) }
                }
            }
        }
    }
    state.fileDropProgress?.let { progress ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(MacroidSpacing.card),
                verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
            ) {
                Text(
                    if (progress.direction == "in") {
                        stringResource(R.string.file_drop_receiving, progress.filename)
                    } else {
                        stringResource(R.string.file_drop_sending, progress.filename)
                    }
                )
                LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
                Text("${progress.bytesTransferred} / ${progress.byteLength}")
                TextButton(onClick = onCancel) { Text(stringResource(R.string.file_drop_cancel)) }
            }
        }
    }
    state.lastReceivedFile?.let { name ->
        Text(
            stringResource(R.string.file_drop_saved, name),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NotificationPermissionBanner(
    onAllow: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MacroidSpacing.card),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            Text(
                stringResource(R.string.notification_permission_title),
                style = MaterialTheme.typography.titleMedium
            )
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MacroidSpacing.card),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            Text(stringResource(R.string.connection_status), style = MaterialTheme.typography.titleMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(statusColor, CircleShape)
                        .semantics { contentDescription = statusDescription }
                )
                Icon(
                    imageVector = statusIcon,
                    contentDescription = statusDescription,
                    tint = statusColor,
                    modifier = Modifier.size(24.dp)
                )
                Text(connectionLabel(state), style = MaterialTheme.typography.headlineSmall)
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
                AssistChip(
                    onClick = { onCopyHost(host) },
                    label = { Text(host) },
                    modifier = Modifier.semantics { contentDescription = copyHostLabel }
                )
                Text(
                    text = state.peerName ?: stringResource(R.string.paired_mac),
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text(
                    stringResource(R.string.not_paired_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MacroidSpacing.card),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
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
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = { confirmLock = true }
                )
                CompactActionChip(
                    label = stringResource(R.string.action_pause_media),
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickAction("pause_media") }
                )
                CompactActionChip(
                    label = stringResource(R.string.action_toggle_mute),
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
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2)
    }
}

@Composable
private fun RecentList(
    items: List<SyncedClipboardItem>,
    onCopy: (SyncedClipboardItem) -> Unit,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.recent_items), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onClear, enabled = items.isNotEmpty()) {
            Text(stringResource(R.string.clear_recent))
        }
    }
    if (items.isEmpty()) {
        Text(
            stringResource(R.string.recent_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        items.forEach { item ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCopy(item) }
            ) {
                Column(Modifier.padding(MacroidSpacing.section)) {
                    Text(item.preview.ifBlank { stringResource(R.string.empty_clipboard) })
                    Spacer(Modifier.height(4.dp))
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
