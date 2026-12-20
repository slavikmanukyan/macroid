package dev.macroid.ui

import dev.macroid.transport.SocketSessionState

/**
 * Phone-side rules for the Mac screen viewer. Zoom stays local. Capture
 * resumes after a Tailscale reconnect only while the screen route is open.
 */
object ScreenViewPolicy {
    fun shouldResumeAfterReconnect(
        screenViewOpen: Boolean,
        socketConnected: Boolean,
        syncEnabled: Boolean,
        paused: Boolean,
        peerSupportsScreenView: Boolean,
    ): Boolean =
        screenViewOpen &&
            socketConnected &&
            syncEnabled &&
            !paused &&
            peerSupportsScreenView

    fun shouldMarkReconnecting(
        screenViewOpen: Boolean,
        socketState: SocketSessionState,
    ): Boolean {
        if (!screenViewOpen) return false
        return socketState == SocketSessionState.RECONNECTING ||
            socketState == SocketSessionState.CONNECTING ||
            socketState == SocketSessionState.DISCONNECTED
    }

    fun framesLive(
        hasDecodedFrame: Boolean,
        streaming: Boolean,
        reconnecting: Boolean,
    ): Boolean = hasDecodedFrame && streaming && !reconnecting
}
