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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.ImageCapLimits
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.theme.MacroidSpacing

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
                .padding(MacroidSpacing.screen)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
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
                ImageCapStepper(
                    label = stringResource(R.string.max_image_size, state.maxImageBytes / ImageCapLimits.BYTE_STEP),
                    rangeHint = stringResource(R.string.max_image_size_range),
                    decreaseDescription = stringResource(R.string.decrease_max_image_size),
                    increaseDescription = stringResource(R.string.increase_max_image_size),
                    canDecrease = ImageCapLimits.canDecreaseBytes(state.maxImageBytes),
                    canIncrease = ImageCapLimits.canIncreaseBytes(state.maxImageBytes),
                    onDecrease = { onMaxImageBytesChange(state.maxImageBytes - ImageCapLimits.BYTE_STEP) },
                    onIncrease = { onMaxImageBytesChange(state.maxImageBytes + ImageCapLimits.BYTE_STEP) }
                )
                ImageCapStepper(
                    label = stringResource(R.string.max_image_dimension, state.maxImageDimension),
                    rangeHint = stringResource(R.string.max_image_dimension_range),
                    decreaseDescription = stringResource(R.string.decrease_max_image_dimension),
                    increaseDescription = stringResource(R.string.increase_max_image_dimension),
                    canDecrease = ImageCapLimits.canDecreaseDimension(state.maxImageDimension),
                    canIncrease = ImageCapLimits.canIncreaseDimension(state.maxImageDimension),
                    onDecrease = { onMaxImageDimensionChange(state.maxImageDimension - ImageCapLimits.DIMENSION_STEP) },
                    onIncrease = { onMaxImageDimensionChange(state.maxImageDimension + ImageCapLimits.DIMENSION_STEP) }
                )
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
                Column(
                    Modifier.padding(MacroidSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
                ) {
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
                Column(
                    Modifier.padding(MacroidSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.app_version_label, state.appVersion))
                    Text(stringResource(R.string.protocol_version_label, state.protocolVersion))
                }
            }
        }
    }
}

@Composable
private fun ImageCapStepper(
    label: String,
    rangeHint: String,
    decreaseDescription: String,
    increaseDescription: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        Text(label)
        Text(
            rangeHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
            OutlinedButton(onClick = onDecrease, enabled = canDecrease) {
                Icon(
                    imageVector = Icons.Filled.Remove,
                    contentDescription = decreaseDescription
                )
            }
            OutlinedButton(onClick = onIncrease, enabled = canIncrease) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = increaseDescription
                )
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
