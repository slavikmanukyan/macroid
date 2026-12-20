package dev.macroid.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.macroid.R
import dev.macroid.ui.CameraScanAvailability
import dev.macroid.ui.CameraScanPolicy
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.PairingError
import dev.macroid.ui.PairingScreenPolicy
import dev.macroid.ui.theme.MacroidSpacing

@OptIn(ExperimentalMaterial3Api::class)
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
    var manualExpanded by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf<String?>(null) }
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            MacroidTopBar(
                title = stringResource(R.string.pair_title),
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
            verticalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            Text(
                stringResource(R.string.pairing_lead),
                style = MaterialTheme.typography.bodyLarge
            )
            HintBanner(
                text = stringResource(R.string.pairing_magicdns_short),
                icon = Icons.Outlined.Info
            )

            MacroidCard {
                Text(
                    stringResource(R.string.pairing_scan_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(R.string.pairing_scan_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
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
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.pairingInProgress
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(end = MacroidSpacing.grid)
                            .size(18.dp)
                    )
                    Text(stringResource(R.string.pairing_scan_qr))
                }
                scanMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            MacroidCard {
                Text(
                    stringResource(R.string.pairing_paste_title),
                    style = MaterialTheme.typography.titleMedium
                )
                OutlinedTextField(
                    value = state.pairing.qrPayload,
                    onValueChange = onQrPayloadChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.pairing_qr_paste)) },
                    minLines = 3
                )
                OutlinedButton(
                    onClick = onFillFromPaste,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.pairing.qrPayload.isNotBlank()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(end = MacroidSpacing.grid)
                            .size(18.dp)
                    )
                    Text(stringResource(R.string.pairing_fill_from_paste))
                }
                Text(
                    stringResource(R.string.pairing_paste_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            MacroidCard {
                ExpanderHeader(
                    title = stringResource(R.string.pairing_manual_details),
                    expanded = manualExpanded,
                    onToggle = { manualExpanded = !manualExpanded }
                )
                if (manualExpanded) {
                    OutlinedTextField(
                        value = state.pairing.host,
                        onValueChange = onHostChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.pairing_host)) },
                        placeholder = { Text("my-mac.tailnet.ts.net") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = state.pairing.port,
                        onValueChange = onPortChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.pairing_port)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = state.pairing.pairingCode,
                        onValueChange = onCodeChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.pairing_code)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    ExpanderHeader(
                        title = stringResource(R.string.pairing_advanced),
                        expanded = advancedExpanded,
                        onToggle = { advancedExpanded = !advancedExpanded }
                    )
                    if (advancedExpanded) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                stringResource(R.string.pairing_tls),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Switch(checked = state.pairing.useTls, onCheckedChange = onTlsChange)
                        }
                    }
                }
            }

            state.pairingError?.let { error ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Column(
                        modifier = Modifier.padding(MacroidSpacing.section),
                        verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
                    ) {
                        Text(
                            text = pairingErrorText(error),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (PairingScreenPolicy.showMagicDnsDetails(error)) {
                            Text(
                                text = stringResource(R.string.pairing_magicdns_details),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
            Button(
                onClick = onSubmit,
                enabled = !state.pairingInProgress,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (state.pairingInProgress) {
                        stringResource(R.string.pairing_in_progress)
                    } else {
                        stringResource(R.string.pairing_submit)
                    }
                )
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
private fun ExpanderHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val expandedState = stringResource(
        if (expanded) R.string.section_expanded else R.string.section_collapsed
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { stateDescription = expandedState }
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun pairingErrorText(error: PairingError): String = when (error) {
    PairingError.INVALID_HOST -> stringResource(R.string.pairing_error_host)
    PairingError.MAGICDNS_REQUIRED -> stringResource(R.string.pairing_error_magicdns)
    PairingError.INVALID_PORT -> stringResource(R.string.pairing_error_port)
    PairingError.INVALID_CODE -> stringResource(R.string.pairing_error_code)
    PairingError.INVALID_QR -> stringResource(R.string.pairing_error_qr)
    PairingError.EXPIRED_CODE -> stringResource(R.string.pairing_error_expired)
    PairingError.RATE_LIMITED -> stringResource(R.string.pairing_error_rate_limited)
    PairingError.UNREACHABLE -> stringResource(R.string.pairing_error_unreachable)
}
