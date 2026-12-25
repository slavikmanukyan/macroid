package dev.macroid.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.LaptopMac
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.ChecklistMark
import dev.macroid.ui.ImageCapLimits
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.NotificationSetupChecklist
import dev.macroid.ui.SetupChecklistStep
import dev.macroid.ui.ShizukuSetupAction
import dev.macroid.ui.ShizukuSetupChecklist
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.macroid
import kotlinx.coroutines.launch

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
    onUnpair: () -> Unit,
    onCopyHost: (String) -> Boolean = { false }
) {
    val context = LocalContext.current
    var confirmUnpair by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val hostCopied = stringResource(R.string.host_copied)
    MacroidPage(
        title = stringResource(R.string.settings),
        onBack = onBack,
        snackbarHostState = snackbarHostState
    ) {
        MacroidGroup(title = stringResource(R.string.settings_section_devices)) {
            if (state.isPaired) {
                val host = state.pairedHost.orEmpty()
                MacroidRow(
                    title = state.peerName ?: stringResource(R.string.paired_mac),
                    subtitle = host,
                    icon = Icons.Outlined.LaptopMac,
                    onClick = {
                        if (onCopyHost(host)) {
                            scope.launch { snackbarHostState.showSnackbar(hostCopied) }
                        }
                    },
                    onClickLabel = stringResource(R.string.copy_host),
                    trailing = {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
                RowDivider()
                MacroidRow(
                    title = stringResource(R.string.pair_another),
                    icon = Icons.Outlined.Add,
                    onClick = onPairAnother
                )
                RowDivider()
                MacroidRow(
                    title = stringResource(R.string.unpair_device),
                    titleColor = MaterialTheme.colorScheme.error,
                    icon = Icons.Outlined.LinkOff,
                    iconTint = MaterialTheme.colorScheme.error,
                    onClick = { confirmUnpair = true }
                )
            } else {
                MacroidRow(
                    title = stringResource(R.string.pair_with_mac),
                    subtitle = stringResource(R.string.no_paired_devices),
                    icon = Icons.Outlined.QrCodeScanner,
                    iconTint = MaterialTheme.colorScheme.primary,
                    onClick = onPairAnother,
                    trailing = { Chevron() }
                )
            }
        }

        MacroidGroup(title = stringResource(R.string.settings_section_clipboard)) {
            MacroidSwitchRow(
                title = stringResource(R.string.auto_sync_on_focus),
                subtitle = stringResource(R.string.auto_sync_on_focus_body),
                checked = state.autoSyncOnFocus,
                onCheckedChange = onAutoSyncChange
            )
            RowDivider()
            MacroidSwitchRow(
                title = stringResource(R.string.sync_sensitive),
                subtitle = stringResource(R.string.sync_sensitive_body),
                checked = state.syncSensitive,
                onCheckedChange = onSyncSensitiveChange
            )
            RowDivider()
            MacroidSwitchRow(
                title = stringResource(R.string.sync_media),
                subtitle = stringResource(R.string.sync_media_body),
                checked = state.syncMedia,
                onCheckedChange = onSyncMediaChange
            )
            AnimatedVisibility(state.syncMedia) {
                Column {
                    RowDivider()
                    StepperRow(
                        title = stringResource(R.string.max_image_size),
                        value = stringResource(
                            R.string.max_image_size_value,
                            state.maxImageBytes / ImageCapLimits.BYTE_STEP
                        ),
                        range = stringResource(R.string.max_image_size_range),
                        decreaseDescription = stringResource(R.string.decrease_max_image_size),
                        increaseDescription = stringResource(R.string.increase_max_image_size),
                        canDecrease = ImageCapLimits.canDecreaseBytes(state.maxImageBytes),
                        canIncrease = ImageCapLimits.canIncreaseBytes(state.maxImageBytes),
                        onDecrease = { onMaxImageBytesChange(state.maxImageBytes - ImageCapLimits.BYTE_STEP) },
                        onIncrease = { onMaxImageBytesChange(state.maxImageBytes + ImageCapLimits.BYTE_STEP) }
                    )
                    RowDivider()
                    StepperRow(
                        title = stringResource(R.string.max_image_dimension),
                        value = stringResource(R.string.max_image_dimension_value, state.maxImageDimension),
                        range = stringResource(R.string.max_image_dimension_range),
                        decreaseDescription = stringResource(R.string.decrease_max_image_dimension),
                        increaseDescription = stringResource(R.string.increase_max_image_dimension),
                        canDecrease = ImageCapLimits.canDecreaseDimension(state.maxImageDimension),
                        canIncrease = ImageCapLimits.canIncreaseDimension(state.maxImageDimension),
                        onDecrease = {
                            onMaxImageDimensionChange(state.maxImageDimension - ImageCapLimits.DIMENSION_STEP)
                        },
                        onIncrease = {
                            onMaxImageDimensionChange(state.maxImageDimension + ImageCapLimits.DIMENSION_STEP)
                        }
                    )
                }
            }
        }

        MacroidGroup(title = stringResource(R.string.settings_section_notifications)) {
            MacroidSwitchRow(
                title = stringResource(R.string.notification_mirroring),
                subtitle = stringResource(R.string.notification_mirroring_body),
                checked = state.notificationMirroring,
                onCheckedChange = onNotificationMirroringChange
            )
            AnimatedVisibility(state.notificationMirroring) {
                Column {
                    RowDivider()
                    MacroidSwitchRow(
                        title = stringResource(R.string.notification_full_text),
                        subtitle = stringResource(R.string.notification_full_text_body),
                        checked = state.notificationFullText,
                        onCheckedChange = onNotificationFullTextChange
                    )
                    if (!state.notificationAccessGranted) {
                        RowDivider()
                        SetupBlock(
                            hint = stringResource(R.string.notification_access_required),
                            steps = NotificationSetupChecklist.steps(
                                mirroringEnabled = true,
                                accessGranted = false
                            ),
                            labelFor = { key -> notificationStepLabel(key) },
                            actionLabel = stringResource(R.string.notification_access_grant),
                            onAction = onOpenNotificationAccess
                        )
                    }
                }
            }
            RowDivider()
            MacroidRow(
                title = stringResource(R.string.macroid_own_notifications),
                subtitle = stringResource(R.string.notification_settings),
                onClick = {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    runCatching { context.startActivity(intent) }
                },
                trailing = { Chevron() }
            )
        }

        MacroidGroup(title = stringResource(R.string.settings_section_background_sync)) {
            MacroidSwitchRow(
                title = stringResource(R.string.shizuku_auto_sync),
                subtitle = stringResource(R.string.shizuku_auto_sync_body),
                checked = state.shizukuAutoSync,
                onCheckedChange = onShizukuAutoSyncChange
            )
            AnimatedVisibility(state.shizukuAutoSync) {
                Column {
                    RowDivider()
                    ValueRow(
                        label = stringResource(R.string.shizuku_status_label),
                        value = shizukuStatusLabel(state.shizukuStatus)
                    )
                    if (state.shizukuStatus != ShizukuAutoSyncStatus.ACTIVE) {
                        RowDivider()
                        val action = ShizukuSetupChecklist.action(state.shizukuStatus)
                        SetupBlock(
                            hint = stringResource(R.string.shizuku_setup_hint),
                            steps = ShizukuSetupChecklist.steps(state.shizukuStatus),
                            labelFor = { key -> shizukuStepLabel(key) },
                            actionLabel = when (action) {
                                ShizukuSetupAction.GRANT_PERMISSION ->
                                    stringResource(R.string.shizuku_grant_permission)
                                ShizukuSetupAction.OPEN_SHIZUKU ->
                                    stringResource(R.string.shizuku_open_manager)
                                ShizukuSetupAction.NONE -> null
                            },
                            onAction = when (action) {
                                ShizukuSetupAction.GRANT_PERMISSION -> onRequestShizukuPermission
                                else -> onOpenShizuku
                            }
                        )
                    }
                }
            }
        }

        MacroidGroup(title = stringResource(R.string.about)) {
            ValueRow(
                label = stringResource(R.string.about_app_version),
                value = state.appVersion
            )
            RowDivider()
            ValueRow(
                label = stringResource(R.string.about_protocol_version),
                value = state.protocolVersion.toString()
            )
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
private fun Chevron() {
    Icon(
        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
private fun ValueRow(label: String, value: String) {
    MacroidRow(
        title = label,
        modifier = Modifier.semantics(mergeDescendants = true) {},
        trailing = {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    )
}

@Composable
private fun StepperRow(
    title: String,
    value: String,
    range: String,
    decreaseDescription: String,
    increaseDescription: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    MacroidRow(
        title = title,
        subtitle = range,
        trailing = {
            Row(
                modifier = Modifier.background(MaterialTheme.macroid.controlFill, MaterialTheme.shapes.medium),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepButton(Icons.Outlined.Remove, decreaseDescription, canDecrease, onDecrease)
                Text(
                    value,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 56.dp)
                )
                StepButton(Icons.Outlined.Add, increaseDescription, canIncrease, onIncrease)
            }
        }
    )
}

@Composable
private fun StepButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .pressable(enabled, MaterialTheme.shapes.medium, Role.Button, onClick)
            .size(width = 40.dp, height = 44.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(18.dp))
    }
}

/** What is left to do before an optional feature works, plus the button that does it. */
@Composable
private fun SetupBlock(
    hint: String,
    steps: List<SetupChecklistStep>,
    labelFor: @Composable (String) -> String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(MacroidSpacing.card),
        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
    ) {
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            steps.forEachIndexed { index, step -> ChecklistRow(index, step, labelFor(step.key)) }
        }
        if (actionLabel != null) {
            MacroidButton(
                text = actionLabel,
                onClick = onAction,
                kind = ButtonKind.PRIMARY,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ChecklistRow(index: Int, step: SetupChecklistStep, label: String) {
    val state = stringResource(
        when (step.mark) {
            ChecklistMark.COMPLETE -> R.string.checklist_step_complete
            ChecklistMark.CURRENT -> R.string.checklist_step_current
            ChecklistMark.PENDING -> R.string.checklist_step_pending
        }
    )
    val current = step.mark == ChecklistMark.CURRENT
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)
    ) {
        if (step.mark == ChecklistMark.COMPLETE) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.macroid.success,
                modifier = Modifier.size(22.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(
                        if (current) MaterialTheme.colorScheme.primary else MaterialTheme.macroid.controlFill,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "${index + 1}",
                    color = if (current) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        Text(
            label,
            color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            style = if (current) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium
        )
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
