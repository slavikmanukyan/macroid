package dev.macroid.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.service.ConnectionStatus
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.ChecklistMark
import dev.macroid.ui.ImageCapLimits
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.NotificationSetupChecklist
import dev.macroid.ui.SetupChecklistStep
import dev.macroid.ui.ShizukuSetupAction
import dev.macroid.ui.ShizukuSetupChecklist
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
    onPairAnother: () -> Unit,
    onUnpair: () -> Unit
) {
    val context = LocalContext.current
    var confirmUnpair by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            MacroidTopBar(
                title = stringResource(R.string.settings),
                onBack = onBack
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = MacroidSpacing.screen)
                .padding(top = MacroidSpacing.grid, bottom = MacroidSpacing.hero)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.hero)
        ) {
            SettingsSection(title = stringResource(R.string.settings_section_clipboard)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.auto_sync_on_focus),
                    body = stringResource(R.string.auto_sync_on_focus_body),
                    checked = state.autoSyncOnFocus,
                    onCheckedChange = onAutoSyncChange
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.sync_sensitive),
                    body = stringResource(R.string.sync_sensitive_body),
                    checked = state.syncSensitive,
                    onCheckedChange = onSyncSensitiveChange
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.sync_media),
                    body = stringResource(R.string.sync_media_body),
                    checked = state.syncMedia,
                    onCheckedChange = onSyncMediaChange
                )
                ImageCapStepper(
                    label = stringResource(R.string.max_image_size, state.maxImageBytes / ImageCapLimits.BYTE_STEP),
                    rangeHint = stringResource(R.string.max_image_size_range),
                    decreaseDescription = stringResource(R.string.decrease_max_image_size),
                    increaseDescription = stringResource(R.string.increase_max_image_size),
                    enabled = state.syncMedia,
                    canDecrease = state.syncMedia && ImageCapLimits.canDecreaseBytes(state.maxImageBytes),
                    canIncrease = state.syncMedia && ImageCapLimits.canIncreaseBytes(state.maxImageBytes),
                    onDecrease = { onMaxImageBytesChange(state.maxImageBytes - ImageCapLimits.BYTE_STEP) },
                    onIncrease = { onMaxImageBytesChange(state.maxImageBytes + ImageCapLimits.BYTE_STEP) }
                )
                ImageCapStepper(
                    label = stringResource(R.string.max_image_dimension, state.maxImageDimension),
                    rangeHint = stringResource(R.string.max_image_dimension_range),
                    decreaseDescription = stringResource(R.string.decrease_max_image_dimension),
                    increaseDescription = stringResource(R.string.increase_max_image_dimension),
                    enabled = state.syncMedia,
                    canDecrease = state.syncMedia && ImageCapLimits.canDecreaseDimension(state.maxImageDimension),
                    canIncrease = state.syncMedia && ImageCapLimits.canIncreaseDimension(state.maxImageDimension),
                    onDecrease = { onMaxImageDimensionChange(state.maxImageDimension - ImageCapLimits.DIMENSION_STEP) },
                    onIncrease = { onMaxImageDimensionChange(state.maxImageDimension + ImageCapLimits.DIMENSION_STEP) }
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_background_sync)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.shizuku_auto_sync),
                    body = stringResource(R.string.shizuku_auto_sync_body),
                    checked = state.shizukuAutoSync,
                    onCheckedChange = onShizukuAutoSyncChange
                )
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
                    SetupChecklist(
                        steps = ShizukuSetupChecklist.steps(state.shizukuStatus),
                        labelFor = { key -> shizukuStepLabel(key) }
                    )
                    when (ShizukuSetupChecklist.action(state.shizukuStatus)) {
                        ShizukuSetupAction.GRANT_PERMISSION -> {
                            Button(onClick = onRequestShizukuPermission, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.shizuku_grant_permission))
                            }
                        }
                        ShizukuSetupAction.OPEN_SHIZUKU -> {
                            OutlinedButton(onClick = onOpenShizuku, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.shizuku_open_manager))
                            }
                        }
                        ShizukuSetupAction.NONE -> Unit
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_notifications)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.notification_mirroring),
                    body = stringResource(R.string.notification_mirroring_body),
                    checked = state.notificationMirroring,
                    onCheckedChange = onNotificationMirroringChange
                )
                if (state.notificationMirroring) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.notification_full_text),
                        body = stringResource(R.string.notification_full_text_body),
                        checked = state.notificationFullText,
                        onCheckedChange = onNotificationFullTextChange
                    )
                }
                SetupChecklist(
                    steps = NotificationSetupChecklist.steps(
                        mirroringEnabled = state.notificationMirroring,
                        accessGranted = state.notificationAccessGranted
                    ),
                    labelFor = { key -> notificationStepLabel(key) }
                )
                if (state.notificationMirroring && !state.notificationAccessGranted) {
                    Text(
                        stringResource(R.string.notification_access_required),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onOpenNotificationAccess, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.notification_access_grant))
                    }
                }
                Text(
                    stringResource(R.string.macroid_own_notifications),
                    style = MaterialTheme.typography.titleSmall
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.notification_settings))
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_devices)) {
                Text(
                    stringResource(R.string.connection_status),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(connectionLabel(state), style = MaterialTheme.typography.titleLarge)
                if (state.isPaired) {
                    Text(
                        state.peerName ?: stringResource(R.string.paired_mac),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        state.pairedHost.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onPairAnother, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.pair_another))
                    }
                    Button(
                        onClick = { confirmUnpair = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Text(stringResource(R.string.unpair_device))
                    }
                } else {
                    EmptyState(
                        icon = Icons.Outlined.Devices,
                        title = stringResource(R.string.no_paired_devices_title),
                        body = stringResource(R.string.no_paired_devices),
                        action = {
                            Button(onClick = onPairAnother, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.pair_with_mac))
                            }
                        }
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.about)) {
                AboutRow(
                    label = stringResource(R.string.about_app_version),
                    value = state.appVersion
                )
                AboutRow(
                    label = stringResource(R.string.about_protocol_version),
                    value = state.protocolVersion.toString()
                )
            }
        }
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text(stringResource(R.string.unpair_confirm_title)) },
            text = { Text(stringResource(R.string.unpair_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUnpair = false
                        onUnpair()
                    }
                ) {
                    Text(
                        stringResource(R.string.unpair_confirm_action),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnpair = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        MacroidCard {
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f).padding(end = MacroidSpacing.section)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ImageCapStepper(
    label: String,
    rangeHint: String,
    decreaseDescription: String,
    increaseDescription: String,
    enabled: Boolean,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    val labelColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        Text(label, color = labelColor, style = MaterialTheme.typography.bodyLarge)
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
        Text(
            rangeHint,
            style = MaterialTheme.typography.bodySmall,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            }
        )
    }
}

@Composable
private fun SetupChecklist(
    steps: List<SetupChecklistStep>,
    labelFor: @Composable (String) -> String
) {
    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
        steps.forEachIndexed { index, step ->
            val color = when (step.mark) {
                ChecklistMark.COMPLETE -> MaterialTheme.colorScheme.primary
                ChecklistMark.CURRENT -> MaterialTheme.colorScheme.onSurface
                ChecklistMark.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val stateLabel = when (step.mark) {
                ChecklistMark.COMPLETE -> stringResource(R.string.checklist_step_complete)
                ChecklistMark.CURRENT -> stringResource(R.string.checklist_step_current)
                ChecklistMark.PENDING -> stringResource(R.string.checklist_step_pending)
            }
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
            ) {
                if (step.mark == ChecklistMark.COMPLETE) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Surface(
                        shape = CircleShape,
                        color = if (step.mark == ChecklistMark.CURRENT) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        modifier = Modifier.size(20.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (step.mark == ChecklistMark.PENDING) {
                                Icon(
                                    imageVector = Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = color,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Text(
                                    "${index + 1}",
                                    color = color,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
                Text(
                    "${labelFor(step.key)} · $stateLabel",
                    color = color,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, style = MaterialTheme.typography.bodyLarge)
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

@Composable
private fun shizukuStepLabel(key: String): String = stringResource(
    when (key) {
        ShizukuSetupChecklist.INSTALLED -> R.string.shizuku_step_installed
        ShizukuSetupChecklist.RUNNING -> R.string.shizuku_step_running
        ShizukuSetupChecklist.PERMISSION -> R.string.shizuku_step_permission
        else -> R.string.shizuku_step_active
    }
)

@Composable
private fun notificationStepLabel(key: String): String = stringResource(
    when (key) {
        NotificationSetupChecklist.TOGGLE -> R.string.notification_step_toggle
        NotificationSetupChecklist.GRANT -> R.string.notification_step_grant
        else -> R.string.notification_step_granted
    }
)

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
