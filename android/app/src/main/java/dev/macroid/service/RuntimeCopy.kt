package dev.macroid.service

import dev.macroid.R
import dev.macroid.i18n.StringResolver
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.MacroidUiState

/**
 * User-facing runtime copy resolved from string resources so [MacroidRuntime]
 * stays free of hard-coded English and JVM tests can inject a catalog.
 */
object RuntimeCopy {
    fun receivingImage(strings: StringResolver): String =
        strings.get(R.string.media_receiving)

    fun sendingImage(strings: StringResolver): String =
        strings.get(R.string.media_sending)

    fun pairedMac(strings: StringResolver): String =
        strings.get(R.string.paired_mac)

    fun clipboardImageRecent(
        strings: StringResolver,
        mimeType: String,
        width: Int,
        height: Int,
    ): String = strings.get(R.string.clipboard_image_recent, mimeType, width, height)

    fun incomingFileNeedsConfirmation(strings: StringResolver, filename: String): String =
        strings.get(R.string.feedback_incoming_file, filename)

    fun savedToDownloads(strings: StringResolver, filename: String): String =
        strings.get(R.string.file_drop_received_body, filename)

    fun savedFile(strings: StringResolver, filename: String): String =
        strings.get(R.string.feedback_saved_file, filename)

    fun fileDelivered(strings: StringResolver, filename: String): String =
        strings.get(R.string.feedback_file_delivered, filename)

    fun fileWaitingAck(strings: StringResolver, filename: String): String =
        strings.get(R.string.feedback_file_waiting_ack, filename)

    fun mediaTransferCancelled(strings: StringResolver): String =
        strings.get(R.string.feedback_media_cancelled)

    fun fileUnreadable(strings: StringResolver): String =
        strings.get(R.string.feedback_file_unreadable)

    fun openDownloadsFailed(strings: StringResolver): String =
        strings.get(R.string.open_downloads_failed)

    fun fileAcceptFailed(strings: StringResolver): String =
        strings.get(R.string.feedback_file_accept_failed)

    fun fileDeclined(strings: StringResolver): String =
        strings.get(R.string.feedback_file_declined)

    fun fileDeclineFailed(strings: StringResolver): String =
        strings.get(R.string.feedback_file_decline_failed)

    fun fileTransferCancelled(strings: StringResolver): String =
        strings.get(R.string.feedback_file_cancelled)

    fun pairBeforeSendingFile(strings: StringResolver): String =
        strings.get(R.string.feedback_pair_before_file)

    fun fileOffered(strings: StringResolver, filename: String): String =
        strings.get(R.string.feedback_file_offered, filename)

    fun fileSent(strings: StringResolver, filename: String): String =
        strings.get(R.string.feedback_file_sent, filename)

    fun fileTransferStartFailed(strings: StringResolver): String =
        strings.get(R.string.feedback_file_start_failed)

    fun pairBeforeQuickActions(strings: StringResolver): String =
        strings.get(R.string.feedback_pair_before_actions)

    fun quickActionTimedOut(strings: StringResolver): String =
        strings.get(R.string.feedback_action_timeout)

    fun serviceTimedOut(strings: StringResolver): String =
        strings.get(R.string.feedback_service_timeout)

    fun pairBeforePush(strings: StringResolver): String =
        strings.get(R.string.feedback_pair_before_push)

    fun syncOff(strings: StringResolver): String =
        strings.get(R.string.feedback_sync_off)

    fun syncPaused(strings: StringResolver): String =
        strings.get(R.string.feedback_sync_paused)

    fun clipboardPushed(strings: StringResolver): String =
        strings.get(R.string.feedback_clipboard_pushed)

    fun clipboardImagePushed(strings: StringResolver): String =
        strings.get(R.string.feedback_clipboard_image_pushed)

    fun peerUnreachable(strings: StringResolver): String =
        strings.get(R.string.feedback_peer_unreachable)

    fun peerMissingImageCapability(strings: StringResolver): String =
        strings.get(R.string.feedback_peer_no_image)

    fun imageUnreadable(strings: StringResolver): String =
        strings.get(R.string.feedback_image_unreadable)

    fun imageSyncOff(strings: StringResolver): String =
        strings.get(R.string.feedback_image_sync_off)

    fun clipboardFromMac(strings: StringResolver): String =
        strings.get(R.string.feedback_clipboard_from_mac)

    fun clipboardEmpty(strings: StringResolver): String =
        strings.get(R.string.push_clipboard_empty)

    fun clipboardTooLarge(strings: StringResolver): String =
        strings.get(R.string.feedback_clipboard_too_large)

    fun skipMessage(strings: StringResolver, reason: SkipReason): String? = when (reason) {
        SkipReason.UNCHANGED -> null
        SkipReason.EMPTY -> clipboardEmpty(strings)
        SkipReason.TOO_LARGE -> clipboardTooLarge(strings)
        SkipReason.REMOTE_ECHO -> null
        SkipReason.DUPLICATE_TRIGGER -> null
        SkipReason.AUTO_SYNC_OFF -> null
        SkipReason.NOT_PAIRED,
        SkipReason.PAUSED,
        SkipReason.SYNC_OFF,
        SkipReason.SENSITIVE,
        -> null
    }

    fun tailscaleHint(
        strings: StringResolver,
        tailscaleUp: Boolean,
        status: ConnectionStatus,
    ): String = dev.macroid.ui.TailscaleHint.message(strings, tailscaleUp, status)

    fun notificationStatusText(strings: StringResolver, state: MacroidUiState): String = when {
        !state.syncEnabled -> strings.get(R.string.status_sync_off)
        state.paused -> strings.get(R.string.status_paused)
        state.connection == ConnectionStatus.CONNECTED -> {
            val peer = state.peerName ?: state.pairedHost ?: pairedMac(strings)
            if (state.shizukuStatus == ShizukuAutoSyncStatus.ACTIVE) {
                strings.get(R.string.notification_status_connected_autosync, peer)
            } else {
                strings.get(R.string.notification_status_connected, peer)
            }
        }
        state.connection == ConnectionStatus.CONNECTING ->
            strings.get(R.string.notification_status_connecting)
        state.connection == ConnectionStatus.UNREACHABLE ->
            strings.get(R.string.status_unreachable)
        state.pairedHost != null ->
            strings.get(R.string.notification_status_waiting, state.pairedHost)
        else -> strings.get(R.string.status_unpaired)
    }
}
