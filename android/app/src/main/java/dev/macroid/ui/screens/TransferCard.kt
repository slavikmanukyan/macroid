package dev.macroid.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.macroid.R
import dev.macroid.ui.IncomingFileDropUi
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.TransferUi
import dev.macroid.ui.theme.MacroidSpacing
import dev.macroid.ui.theme.macroid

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

    Column(verticalArrangement = Arrangement.spacedBy(MacroidSpacing.stack), modifier = Modifier.fillMaxWidth()) {
        pending?.let {
            IncomingFileDropCard(pending = it, onAccept = onAccept, onDecline = onDecline)
        }
        fileProgress?.let { progress ->
            ActiveTransferCard(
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
            ActiveTransferCard(
                inbound = TransferUi.isInbound(direction = null, label = state.mediaTransferLabel),
                title = state.mediaTransferLabel ?: stringResource(R.string.media_sending),
                fraction = progress,
                bytesTransferred = null,
                byteLength = null,
                onCancel = onCancelMedia
            )
        }
        saved?.let { name ->
            MacroidNotice(
                emphasis = Emphasis.SUCCESS,
                icon = Icons.Outlined.CheckCircle,
                title = stringResource(R.string.file_drop_saved, name)
            ) {
                MacroidButton(
                    text = stringResource(R.string.open_downloads),
                    onClick = onOpenDownloads,
                    compact = true
                )
            }
        }
        delivered?.let { name ->
            MacroidNotice(
                emphasis = Emphasis.SUCCESS,
                icon = Icons.Outlined.CheckCircle,
                title = stringResource(R.string.file_drop_delivered, name)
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
    MacroidCard(spacing = MacroidSpacing.section) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.InsertDriveFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.file_drop_incoming_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(pending.filename, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.file_drop_incoming_body, size, pending.senderName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MacroidSpacing.grid)
        ) {
            MacroidButton(
                text = stringResource(R.string.file_drop_decline),
                onClick = onDecline,
                modifier = Modifier.weight(1f)
            )
            MacroidButton(
                text = stringResource(R.string.file_drop_accept),
                onClick = onAccept,
                kind = ButtonKind.PRIMARY,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ActiveTransferCard(
    inbound: Boolean,
    title: String,
    fraction: Float,
    bytesTransferred: Int?,
    byteLength: Int?,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val percent = TransferUi.percent(fraction)
    val shown by animateFloatAsState(fraction, label = "transfer")
    MacroidCard(spacing = 10.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = directionIcon(inbound),
                contentDescription = if (inbound) {
                    stringResource(R.string.transfer_direction_in)
                } else {
                    stringResource(R.string.transfer_direction_out)
                },
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.file_drop_cancel),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        LinearProgressIndicator(
            progress = { shown },
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 2.dp)
                .height(6.dp),
            trackColor = MaterialTheme.macroid.controlFill,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
    }
}
