package dev.macroid.ui

import dev.macroid.protocol.ScreenStatus
import dev.macroid.transport.SocketSessionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenViewPolicyTest {
    @Test
    fun resumeRequiresOpenViewerAndLivePairedSocket() {
        assertTrue(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = false,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = false,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = false,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = true,
                peerSupportsScreenView = true,
                screenStatus = ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = false,
                screenStatus = ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
    }

    @Test
    fun hostStopStaysFinalUntilTheViewerIsReopened() {
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = ScreenStatus.STOPPED,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = ScreenStatus.UNAVAILABLE,
                screenReconnecting = false,
            )
        )
        assertTrue(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = "connecting",
                screenReconnecting = false,
            )
        )
        assertTrue(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
                screenStatus = "connecting",
                screenReconnecting = true,
            )
        )
    }

    @Test
    fun reconnectingStateOnlyWhileViewerIsOpenAndStreamWasLive() {
        assertTrue(
            ScreenViewPolicy.shouldMarkReconnecting(
                true,
                SocketSessionState.RECONNECTING,
                ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertTrue(
            ScreenViewPolicy.shouldMarkReconnecting(
                true,
                SocketSessionState.CONNECTING,
                "connecting",
                screenReconnecting = false,
            )
        )
        assertTrue(
            ScreenViewPolicy.shouldMarkReconnecting(
                true,
                SocketSessionState.DISCONNECTED,
                ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldMarkReconnecting(
                true,
                SocketSessionState.CONNECTED,
                ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldMarkReconnecting(
                false,
                SocketSessionState.RECONNECTING,
                ScreenStatus.STREAMING,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldMarkReconnecting(
                true,
                SocketSessionState.RECONNECTING,
                ScreenStatus.STOPPED,
                screenReconnecting = false,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldMarkReconnecting(
                true,
                SocketSessionState.RECONNECTING,
                ScreenStatus.UNAVAILABLE,
                screenReconnecting = false,
            )
        )
    }

    @Test
    fun liveFramesHideChromeOnlyWhileStreaming() {
        assertTrue(ScreenViewPolicy.framesLive(true, streaming = true, reconnecting = false))
        assertFalse(ScreenViewPolicy.framesLive(true, streaming = true, reconnecting = true))
        assertFalse(ScreenViewPolicy.framesLive(false, streaming = true, reconnecting = false))
        assertFalse(ScreenViewPolicy.framesLive(true, streaming = false, reconnecting = false))
    }
}
