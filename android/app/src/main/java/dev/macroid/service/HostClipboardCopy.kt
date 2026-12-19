package dev.macroid.service

import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardSnapshot

/**
 * Copies a paired host onto the local clipboard and records the digest in the
 * loop guard so focus / Shizuku auto-sync does not echo the hostname to the Mac.
 */
object HostClipboardCopy {
    fun copy(
        host: String?,
        write: (ClipboardSnapshot) -> Unit,
        coordinator: ClipboardPushCoordinator
    ): Boolean {
        val text = host?.trim().orEmpty()
        if (text.isEmpty()) return false
        val snapshot = ClipboardDigest.snapshot(text)
        write(snapshot)
        coordinator.noteRemoteApply(snapshot)
        return true
    }
}
