package dev.macroid.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import dev.macroid.ui.theme.MacroidSpacing

@Composable
fun TransferCard(
    state: MacroidUiState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onCancelFileDrop: () -> Unit,
    onCancelMedia: () -> Unit,
    onOpenDownloads: () -> Unit = {}
) {
    val pending = state.pendingFileDrop
    val fileProgress = state.fileDropProgress
    val mediaProgress = state.mediaProgress
    val saved = state.lastReceivedFile
    val delivered = state.lastDeliveredFile
    if (pending == null && fileProgress == null && mediaProgress == null && saved == null && delivered == null) {
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.grid), modifier = Modifier.fillMaxWidth()) {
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
            MacroidCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        stringResource(R.string.file_drop_saved, name),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
        delivered?.let { name ->
            AssistChip(
                onClick = {},
                label = { Text(stringResource(R.string.file_drop_delivered, name)) }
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
    MacroidCard {
        Text(stringResource(R.string.file_drop_incoming_title), style = MaterialTheme.typography.titleMedium)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.section)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.tight)) {
                Text(pending.filename, style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.file_drop_incoming_body, size, pending.senderName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onDecline, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.file_drop_decline))
            }
            Button(onClick = onAccept, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.file_drop_accept))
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
    MacroidCard {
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
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = MacroidSpacing.grid)
            )
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.file_drop_cancel)
                )
            }
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth()
        )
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
