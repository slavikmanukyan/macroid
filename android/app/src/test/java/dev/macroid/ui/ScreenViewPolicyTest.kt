package dev.macroid.ui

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
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = false,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = false,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = true,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = false,
                paused = false,
                peerSupportsScreenView = true,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = true,
                peerSupportsScreenView = true,
            )
        )
        assertFalse(
            ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = true,
                socketConnected = true,
                syncEnabled = true,
                paused = false,
                peerSupportsScreenView = false,
            )
        )
    }

    @Test
    fun reconnectingStateOnlyWhileViewerIsOpen() {
        assertTrue(
            ScreenViewPolicy.shouldMarkReconnecting(true, SocketSessionState.RECONNECTING)
        )
        assertTrue(
            ScreenViewPolicy.shouldMarkReconnecting(true, SocketSessionState.CONNECTING)
        )
        assertTrue(
            ScreenViewPolicy.shouldMarkReconnecting(true, SocketSessionState.DISCONNECTED)
        )
        assertFalse(
            ScreenViewPolicy.shouldMarkReconnecting(true, SocketSessionState.CONNECTED)
        )
        assertFalse(
            ScreenViewPolicy.shouldMarkReconnecting(false, SocketSessionState.RECONNECTING)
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
