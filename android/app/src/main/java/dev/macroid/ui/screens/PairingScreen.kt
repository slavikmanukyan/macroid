package dev.macroid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import dev.macroid.R
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.PairingError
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
    onApplyQr: () -> Unit,
    onScanQr: () -> Unit,
    onSubmit: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pair_title)) },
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
            Text(
                stringResource(R.string.pairing_magicdns_guidance),
                style = MaterialTheme.typography.bodyMedium
            )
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.pairing_tls))
                Switch(checked = state.pairing.useTls, onCheckedChange = onTlsChange)
            }
            OutlinedTextField(
                value = state.pairing.pairingCode,
                onValueChange = onCodeChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.pairing_code)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
            OutlinedTextField(
                value = state.pairing.qrPayload,
                onValueChange = onQrPayloadChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.pairing_qr_paste)) },
                minLines = 3
            )
            Row(horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)) {
                OutlinedButton(onClick = onApplyQr) { Text(stringResource(R.string.pairing_apply_qr)) }
                OutlinedButton(onClick = onScanQr) { Text(stringResource(R.string.pairing_scan_qr)) }
            }
            Text(
                stringResource(R.string.pairing_scan_hook),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            state.pairingError?.let { error ->
                Text(
                    text = pairingErrorText(error),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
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
