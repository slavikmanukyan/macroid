package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardSnapshot

/**
 * Writes inbound snapshots. On Android 10+ a foreground service MAY call
 * [ClipboardWriting.write] in the background. Reading the clipboard is
 * restricted — see [ClipboardPushTrigger].
 */
interface ClipboardWatching {
    var onLocalChange: ((ClipboardSnapshot) -> Unit)?
    fun start()
    fun stop()
}

interface ClipboardWriting {
    fun write(snapshot: ClipboardSnapshot)
}

interface ClipboardSyncing : ClipboardWatching, ClipboardWriting {
    var excludedOriginPackages: Set<String>
}

/**
 * Why a clipboard push was requested. Default v1 paths do not require
 * background clipboard read permission.
 */
enum class ClipboardPushReason {
    QUICK_SETTINGS_TILE,
    NOTIFICATION_ACTION,
    SHARE_SHEET,
    APP_FOCUS,
    /** Opt-in Shizuku background watcher; not enabled by default. */
    AUTO_WATCH
}

/**
 * Seam for pushing the current clipboard to the paired Mac.
 *
 * Default implementations obtain a one-shot focused read (tile / notification /
 * share / app focus). An optional auto-send mode can implement this later
 * without changing transport or protocol.
 */
interface ClipboardPushTrigger {
    fun requestPush(reason: ClipboardPushReason)
}

object ClipboardExclusions {
    val passwordManagers: Set<String> = setOf(
        "com.1password.android",
        "com.bitwarden.authenticator",
        "com.bitwarden.app",
        "com.lastpass.lpandroid",
        "com.kunzisoft.keepass.free"
    )
}

/**
 * Suppresses only the echo of the snapshot most recently applied from the peer.
 * Do not record outbound sends. A distinct local change clears suppression.
 */
class LoopGuard {
    var lastRemoteAppliedHash: String? = null
        private set

    fun noteRemoteApply(sha256: String) {
        lastRemoteAppliedHash = sha256
    }

    fun noteRemoteApply(snapshot: ClipboardSnapshot) = noteRemoteApply(snapshot.sha256)

    fun shouldEmitLocalChange(sha256: String): Boolean {
        if (sha256 == lastRemoteAppliedHash) return false
        lastRemoteAppliedHash = null
        return true
    }
}
