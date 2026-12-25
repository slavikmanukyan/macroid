package dev.macroid.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import dev.macroid.R
import dev.macroid.ui.CameraScanAvailability
import dev.macroid.ui.CameraScanPolicy
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.PairingError
import dev.macroid.ui.PairingScreenPolicy
import dev.macroid.ui.theme.MacroidSpacing

@Composable
fun PairingScreen(
    state: MacroidUiState,
    onBack: () -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onTlsChange: (Boolean) -> Unit,
    onQrPayloadChange: (String) -> Unit,
    onFillFromPaste: () -> Unit,
    onScannedPayload: (String) -> Unit,
    onSubmit: () -> Unit
) {
    var pasteExpanded by remember { mutableStateOf(false) }
    var manualExpanded by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    // One filled button at a time: scanning, until a code is in the form.
    val formReady = state.pairing.pairingCode.length == 6
    val context = LocalContext.current
    val cameraDeniedText = stringResource(R.string.pairing_scan_permission_denied)
    val noCameraText = stringResource(R.string.pairing_scan_no_camera)

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scanMessage = null
            scanning = true
        } else {
            scanning = false
            scanMessage = cameraDeniedText
        }
    }

    LaunchedEffect(state.pairingError) {
        if (PairingScreenPolicy.shouldExpandManualDetails(state.pairingError)) {
            manualExpanded = true
        }
        if (state.pairingError == PairingError.MAGICDNS_REQUIRED) {
            advancedExpanded = true
        }
    }

    // A macroid://pair link or a pasted one fills the form; show it ready to confirm.
    LaunchedEffect(formReady) {
        if (formReady) manualExpanded = true
    }

    if (scanning) {
        BackHandler { scanning = false }
        PairingQrScanner(
            onPayload = { payload ->
                scanning = false
                onScannedPayload(payload)
            },
            onCancel = { scanning = false }
        )
        return
    }

    MacroidPage(title = stringResource(R.string.pair_title), onBack = onBack) {
        Text(
            stringResource(R.string.pairing_lead),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        state.pairingError?.let { error ->
            MacroidNotice(
                emphasis = Emphasis.ERROR,
                icon = Icons.Outlined.ErrorOutline,
                title = pairingErrorText(error),
                message = if (PairingScreenPolicy.showMagicDnsDetails(error)) {
                    stringResource(R.string.pairing_magicdns_details)
                } else {
                    null
                }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)) {
            MacroidButton(
                text = stringResource(R.string.pairing_scan_qr),
                icon = Icons.Outlined.QrCodeScanner,
                kind = if (formReady) ButtonKind.SECONDARY else ButtonKind.PRIMARY,
                enabled = !state.pairingInProgress,
                onClick = {
                    val availability = cameraAvailability(context)
                    when {
                        CameraScanPolicy.canOpenScanner(availability) -> {
                            scanMessage = null
                            scanning = true
                        }
                        CameraScanPolicy.shouldRequestPermission(availability) -> {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                        else -> scanMessage = noCameraText
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = scanMessage ?: stringResource(R.string.pairing_magicdns_short),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = MacroidSpacing.tight)
            )
        }

        MacroidGroup {
            ExpanderRow(
                title = stringResource(R.string.pairing_paste_title),
                expanded = pasteExpanded,
                onToggle = { pasteExpanded = !pasteExpanded }
            )
            AnimatedVisibility(pasteExpanded) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = MacroidSpacing.card)
                        .padding(bottom = MacroidSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)
                ) {
                    Text(
                        stringResource(R.string.pairing_paste_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MacroidTextField(
                        value = state.pairing.qrPayload,
                        onValueChange = onQrPayloadChange,
                        label = stringResource(R.string.pairing_qr_paste),
                        singleLine = false
                    )
                    MacroidButton(
                        text = stringResource(R.string.pairing_fill_from_paste),
                        onClick = onFillFromPaste,
                        enabled = state.pairing.qrPayload.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            RowDivider()
            ExpanderRow(
                title = stringResource(R.string.pairing_manual_details),
                expanded = manualExpanded,
                onToggle = { manualExpanded = !manualExpanded }
            )
            AnimatedVisibility(manualExpanded) {
                Column {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = MacroidSpacing.card)
                            .padding(bottom = MacroidSpacing.card),
                        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)
                    ) {
                        MacroidTextField(
                            value = state.pairing.host,
                            onValueChange = onHostChange,
                            label = stringResource(R.string.pairing_host),
                            placeholder = "my-mac.tailnet.ts.net",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.stack)) {
                            MacroidTextField(
                                value = state.pairing.pairingCode,
                                onValueChange = onCodeChange,
                                label = stringResource(R.string.pairing_code),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1.7f)
                            )
                            MacroidTextField(
                                value = state.pairing.port,
                                onValueChange = onPortChange,
                                label = stringResource(R.string.pairing_port),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    RowDivider()
                    ExpanderRow(
                        title = stringResource(R.string.pairing_advanced),
                        expanded = advancedExpanded,
                        onToggle = { advancedExpanded = !advancedExpanded }
                    )
                    AnimatedVisibility(advancedExpanded) {
                        MacroidSwitchRow(
                            title = stringResource(R.string.pairing_tls),
                            subtitle = null,
                            checked = state.pairing.useTls,
                            onCheckedChange = onTlsChange
                        )
                    }
                    MacroidButton(
                        text = if (state.pairingInProgress) {
                            stringResource(R.string.pairing_in_progress)
                        } else {
                            stringResource(R.string.pairing_submit)
                        },
                        onClick = onSubmit,
                        kind = if (formReady) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                        enabled = !state.pairingInProgress,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(MacroidSpacing.card)
                    )
                }
            }
        }
    }
}

private fun cameraAvailability(context: android.content.Context): CameraScanAvailability {
    val packageManager = context.packageManager
    val hasCamera = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA)
    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    return CameraScanPolicy.availability(hasCamera, granted)
}

@Composable
private fun ExpanderRow(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val expandedState = stringResource(
        if (expanded) R.string.section_expanded else R.string.section_collapsed
    )
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "expander")
    MacroidRow(
        title = title,
        modifier = Modifier.semantics { stateDescription = expandedState },
        onClick = onToggle,
        trailing = {
            Icon(
                imageVector = Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(rotation)
            )
        }
    )
}

@Composable
private fun pairingErrorText(error: PairingError): String = when (error) {
    PairingError.INVALID_HOST -> stringResource(R.string.pairing_error_host)
    PairingError.MAGICDNS_REQUIRED -> stringResource(R.string.pairing_error_magicdns)
    PairingError.INVALID_PORT -> stringResource(R.string.pairing_error_port)
    PairingError.INVALID_CODE -> stringResource(R.string.pairing_error_code)
    PairingError.INVALID_QR -> stringResource(R.string.pairing_error_qr)
    PairingError.EXPIRED_CODE -> stringResource(R.string.pairing_error_expired)
    PairingError.ALREADY_PAIRED -> stringResource(R.string.pairing_error_already_paired)
    PairingError.NOT_ON_TAILNET -> stringResource(R.string.pairing_error_not_on_tailnet)
    PairingError.INVALID_PAYLOAD -> stringResource(R.string.pairing_error_invalid_payload)
    PairingError.RATE_LIMITED -> stringResource(R.string.pairing_error_rate_limited)
    PairingError.UNREACHABLE -> stringResource(R.string.pairing_error_unreachable)
}
