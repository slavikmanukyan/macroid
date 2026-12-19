package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardSnapshot

/**
 * Watches [android.content.ClipboardManager] and writes inbound snapshots.
 * SHA-256 loop prevention lives in [LoopGuard].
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

object ClipboardExclusions {
    val passwordManagers: Set<String> = setOf(
        "com.1password.android",
        "com.bitwarden.authenticator",
        "com.bitwarden.app",
        "com.lastpass.lpandroid",
        "com.kunzisoft.keepass.free"
    )
}

class LoopGuard(private val capacity: Int = 16) {
    private val hashes = ArrayDeque<String>()

    fun shouldEmit(sha256: String): Boolean = sha256 !in hashes

    fun remember(sha256: String) {
        hashes.remove(sha256)
        hashes.addLast(sha256)
        while (hashes.size > capacity) {
            hashes.removeFirst()
        }
    }

    fun remember(snapshot: ClipboardSnapshot) = remember(snapshot.sha256)
}
