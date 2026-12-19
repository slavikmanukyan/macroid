package dev.macroid.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.ui.FileDropProgressUi
import dev.macroid.ui.IncomingFileDropUi
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.TransferUi

@Composable
fun TransferCard(
    state: MacroidUiState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onCancelFileDrop: () -> Unit,
    onCancelMedia: () -> Unit
) {
    val pending = state.pendingFileDrop
    val fileProgress = state.fileDropProgress
    val mediaProgress = state.mediaProgress
    val saved = state.lastReceivedFile
    if (pending == null && fileProgress == null && mediaProgress == null && saved == null) {
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        pending?.let {
            IncomingFileDropCard(pending = it, onAccept = onAccept, onDecline = onDecline)
        }
        fileProgress?.let { progress ->
            ActiveTransferRow(
                inbound = TransferUi.isInbound(progress.direction),
                title = if (progress.direction == "in") {
                    stringResource(R.string.file_drop_receiving, progress.filename)
                } else {
                    stringResource(R.string.file_drop_sending, progress.filename)
                },
                fraction = progress.fraction,
                bytesTransferred = progress.bytesTransferred,
                byteLength = progress.byteLength,
                onCancel = onCancelFileDrop
            )
        } ?: mediaProgress?.let { progress ->
            ActiveTransferRow(
                inbound = TransferUi.isInbound(direction = null, label = state.mediaTransferLabel),
                title = state.mediaTransferLabel ?: stringResource(R.string.media_sending),
                fraction = progress,
                bytesTransferred = null,
                byteLength = null,
                onCancel = onCancelMedia
            )
        }
        saved?.let { name ->
            AssistChip(
                onClick = {},
                label = { Text(stringResource(R.string.file_drop_saved, name)) }
            )
        }
    }
}

@Composable
private fun IncomingFileDropCard(
    pending: IncomingFileDropUi,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    val context = LocalContext.current
    val size = Formatter.formatShortFileSize(context, pending.byteLength.toLong())
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.file_drop_incoming_title), style = MaterialTheme.typography.titleMedium)
            Text(pending.filename, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.file_drop_incoming_body, size, pending.senderName),
                style = MaterialTheme.typography.bodyMedium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onDecline) { Text(stringResource(R.string.file_drop_decline)) }
                Button(
                    onClick = onAccept,
                    modifier = Modifier.padding(start = 8.dp)
                ) { Text(stringResource(R.string.file_drop_accept)) }
            }
        }
    }
}

@Composable
private fun ActiveTransferRow(
    inbound: Boolean,
    title: String,
    fraction: Float,
    bytesTransferred: Int?,
    byteLength: Int?,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val percent = TransferUi.percent(fraction)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (inbound) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                    contentDescription = if (inbound) {
                        stringResource(R.string.transfer_direction_in)
                    } else {
                        stringResource(R.string.transfer_direction_out)
                    },
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                IconButton(onClick = onCancel) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.file_drop_cancel)
                    )
                }
            }
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            Text(
                text = if (bytesTransferred != null && byteLength != null) {
                    stringResource(
                        R.string.file_drop_progress,
                        Formatter.formatShortFileSize(context, bytesTransferred.toLong()),
                        Formatter.formatShortFileSize(context, byteLength.toLong()),
                        percent
                    )
                } else {
                    stringResource(R.string.transfer_percent, percent)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
