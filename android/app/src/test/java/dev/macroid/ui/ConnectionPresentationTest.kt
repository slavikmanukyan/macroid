package dev.macroid.ui

import dev.macroid.service.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionPresentationTest {
    @Test
    fun tonesDistinguishConnectedConnectingErrorAndDisconnected() {
        assertEquals(
            ConnectionTone.CONNECTED,
            connectionTone(ConnectionStatus.CONNECTED, syncEnabled = true, paused = false)
        )
        assertEquals(
            ConnectionTone.CONNECTING,
            connectionTone(ConnectionStatus.CONNECTING, syncEnabled = true, paused = false)
        )
        assertEquals(
            ConnectionTone.ERROR,
            connectionTone(ConnectionStatus.UNREACHABLE, syncEnabled = true, paused = false)
        )
        assertEquals(
            ConnectionTone.DISCONNECTED,
            connectionTone(ConnectionStatus.DISCONNECTED, syncEnabled = true, paused = false)
        )
        assertEquals(
            ConnectionTone.DISCONNECTED,
            connectionTone(ConnectionStatus.UNPAIRED, syncEnabled = true, paused = false)
        )
    }

    @Test
    fun pausedOrSyncOffMapsToDisconnectedTone() {
        assertEquals(
            ConnectionTone.DISCONNECTED,
            connectionTone(ConnectionStatus.CONNECTED, syncEnabled = false, paused = false)
        )
        assertEquals(
            ConnectionTone.DISCONNECTED,
            connectionTone(ConnectionStatus.CONNECTED, syncEnabled = true, paused = true)
        )
        assertEquals(
            ConnectionTone.DISCONNECTED,
            connectionTone(ConnectionStatus.PAUSED, syncEnabled = true, paused = false)
        )
    }

    @Test
    fun retryIsOfferedOnlyWhenPairedAndUnreachable() {
        assertTrue(
            canRetryConnection(
                status = ConnectionStatus.UNREACHABLE,
                isPaired = true,
                syncEnabled = true,
                paused = false
            )
        )
        assertFalse(
            canRetryConnection(
                status = ConnectionStatus.CONNECTED,
                isPaired = true,
                syncEnabled = true,
                paused = false
            )
        )
        assertFalse(
            canRetryConnection(
                status = ConnectionStatus.UNREACHABLE,
                isPaired = false,
                syncEnabled = true,
                paused = false
            )
        )
        assertFalse(
            canRetryConnection(
                status = ConnectionStatus.UNREACHABLE,
                isPaired = true,
                syncEnabled = false,
                paused = false
            )
        )
    }
}
