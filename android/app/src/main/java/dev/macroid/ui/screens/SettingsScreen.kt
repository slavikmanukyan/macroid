package dev.macroid.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.MacroidUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: MacroidUiState,
    onBack: () -> Unit,
    onAutoSyncChange: (Boolean) -> Unit,
    onSyncSensitiveChange: (Boolean) -> Unit,
    onSyncMediaChange: (Boolean) -> Unit,
    onMaxImageBytesChange: (Int) -> Unit,
    onMaxImageDimensionChange: (Int) -> Unit,
    onShizukuAutoSyncChange: (Boolean) -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onOpenShizuku: () -> Unit,
    onNotificationMirroringChange: (Boolean) -> Unit,
    onNotificationFullTextChange: (Boolean) -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onUnpair: () -> Unit,
    onPair: () -> Unit = {}
) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.auto_sync_on_focus), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.auto_sync_on_focus_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.autoSyncOnFocus, onCheckedChange = onAutoSyncChange)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sync_sensitive), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.sync_sensitive_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.syncSensitive, onCheckedChange = onSyncSensitiveChange)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sync_media), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.sync_media_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.syncMedia, onCheckedChange = onSyncMediaChange)
            }
            if (state.syncMedia) {
                Text(stringResource(R.string.max_image_size, state.maxImageBytes / 1_048_576))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onMaxImageBytesChange(state.maxImageBytes - 1_048_576) }) {
                        Text("−")
                    }
                    OutlinedButton(onClick = { onMaxImageBytesChange(state.maxImageBytes + 1_048_576) }) {
                        Text("+")
                    }
                }
                Text(stringResource(R.string.max_image_dimension, state.maxImageDimension))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onMaxImageDimensionChange(state.maxImageDimension - 256) }) {
                        Text("−")
                    }
                    OutlinedButton(onClick = { onMaxImageDimensionChange(state.maxImageDimension + 256) }) {
                        Text("+")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.shizuku_auto_sync), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.shizuku_auto_sync_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.shizukuAutoSync, onCheckedChange = onShizukuAutoSyncChange)
            }
            if (state.shizukuAutoSync) {
                Text(
                    stringResource(
                        R.string.shizuku_status_label,
                        shizukuStatusLabel(state.shizukuStatus)
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(R.string.shizuku_setup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.shizukuStatus == ShizukuAutoSyncStatus.PERMISSION_REQUIRED) {
                    Button(onClick = onRequestShizukuPermission, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.shizuku_grant_permission))
                    }
                }
                if (state.shizukuStatus == ShizukuAutoSyncStatus.NOT_INSTALLED ||
                    state.shizukuStatus == ShizukuAutoSyncStatus.NOT_RUNNING
                ) {
                    OutlinedButton(onClick = onOpenShizuku, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.shizuku_open_manager))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.notification_mirroring), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.notification_mirroring_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.notificationMirroring, onCheckedChange = onNotificationMirroringChange)
            }
            if (state.notificationMirroring) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.notification_full_text), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.notification_full_text_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = state.notificationFullText, onCheckedChange = onNotificationFullTextChange)
                }
                if (!state.notificationAccessGranted) {
                    Text(
                        stringResource(R.string.notification_access_required),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onOpenNotificationAccess, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.notification_access_grant))
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    context.startActivity(intent)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.notification_settings))
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.paired_devices), style = MaterialTheme.typography.titleMedium)
                    if (state.isPaired) {
                        Text(state.peerName ?: stringResource(R.string.paired_mac))
                        Text(
                            state.pairedHost.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onUnpair, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.unpair_device))
                        }
                        OutlinedButton(onClick = onPair, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.pair_another))
                        }
                    } else {
                        Text(stringResource(R.string.no_paired_devices))
                    }
                }
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.app_version_label, state.appVersion))
                    Text(stringResource(R.string.protocol_version_label, state.protocolVersion))
                }
            }
        }
    }
}

@Composable
private fun shizukuStatusLabel(status: ShizukuAutoSyncStatus): String {
    val res = when (status) {
        ShizukuAutoSyncStatus.DISABLED -> R.string.shizuku_status_disabled
        ShizukuAutoSyncStatus.NOT_INSTALLED -> R.string.shizuku_status_not_installed
        ShizukuAutoSyncStatus.NOT_RUNNING -> R.string.shizuku_status_not_running
        ShizukuAutoSyncStatus.UNSUPPORTED -> R.string.shizuku_status_unsupported
        ShizukuAutoSyncStatus.PERMISSION_REQUIRED -> R.string.shizuku_status_permission
        ShizukuAutoSyncStatus.CONNECTING -> R.string.shizuku_status_connecting
        ShizukuAutoSyncStatus.ACTIVE -> R.string.shizuku_status_active
        ShizukuAutoSyncStatus.DISCONNECTED -> R.string.shizuku_status_disconnected
    }
    return stringResource(res)
}
