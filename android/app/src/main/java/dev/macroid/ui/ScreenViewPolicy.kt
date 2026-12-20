package dev.macroid.ui

import dev.macroid.protocol.ScreenStatus
import dev.macroid.transport.SocketSessionState

/**
 * Phone-side rules for the Mac screen viewer. Zoom stays local. Capture
 * resumes after a Tailscale reconnect only while the screen route is open
 * and the host has not already ended the stream.
 */
object ScreenViewPolicy {
    fun shouldResumeAfterReconnect(
        screenViewOpen: Boolean,
        socketConnected: Boolean,
        syncEnabled: Boolean,
        paused: Boolean,
        peerSupportsScreenView: Boolean,
        screenStatus: String?,
        screenReconnecting: Boolean,
    ): Boolean =
        screenViewOpen &&
            socketConnected &&
            syncEnabled &&
            !paused &&
            peerSupportsScreenView &&
            shouldResumeHostStream(screenStatus, screenReconnecting)

    fun shouldMarkReconnecting(
        screenViewOpen: Boolean,
        socketState: SocketSessionState,
        screenStatus: String?,
        screenReconnecting: Boolean,
    ): Boolean {
        if (!screenViewOpen) return false
        val socketDropped = socketState == SocketSessionState.RECONNECTING ||
            socketState == SocketSessionState.CONNECTING ||
            socketState == SocketSessionState.DISCONNECTED
        return socketDropped && shouldResumeHostStream(screenStatus, screenReconnecting)
    }

    fun shouldResumeHostStream(
        screenStatus: String?,
        screenReconnecting: Boolean,
    ): Boolean {
        if (screenReconnecting) return true
        return screenStatus == null ||
            screenStatus == "connecting" ||
            screenStatus == ScreenStatus.STREAMING
    }

    fun framesLive(
        hasDecodedFrame: Boolean,
        streaming: Boolean,
        reconnecting: Boolean,
    ): Boolean = hasDecodedFrame && streaming && !reconnecting
}
