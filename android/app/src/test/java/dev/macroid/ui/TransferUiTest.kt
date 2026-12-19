package dev.macroid.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferUiTest {
    @Test
    fun percentRoundsAndClamps() {
        assertEquals(0, TransferUi.percent(0f))
        assertEquals(50, TransferUi.percent(0.5f))
        assertEquals(100, TransferUi.percent(1.4f))
        assertEquals(25, TransferUi.percent(1, 4))
        assertEquals(100, TransferUi.percent(3, 0))
    }

    @Test
    fun inboundDetectionUsesDirectionThenLabel() {
        assertTrue(TransferUi.isInbound("in"))
        assertFalse(TransferUi.isInbound("out"))
        assertTrue(TransferUi.isInbound(direction = null, label = "Receiving image"))
        assertFalse(TransferUi.isInbound(direction = null, label = "Sending image"))
    }

    @Test
    fun completionChipClearsAfterDismissWindow() {
        assertFalse(TransferUi.shouldClearCompletion(shownAtMs = 1_000, nowMs = 8_999))
        assertTrue(TransferUi.shouldClearCompletion(shownAtMs = 1_000, nowMs = 9_000))
        assertEquals(8_000L, TransferUi.COMPLETION_DISMISS_MS)
    }

    @Test
    fun lastReceivedFileAutoDismissesAndCanBeReplaced() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val holder = MacroidStateHolder(
            completionAutoDismissMs = 40,
            completionScope = scope
        )
        holder.setLastReceivedFile("photo.jpg")
        assertEquals("photo.jpg", holder.state.value.lastReceivedFile)

        holder.setLastReceivedFile("notes.txt")
        assertEquals("notes.txt", holder.state.value.lastReceivedFile)
        delay(80)
        assertNull(holder.state.value.lastReceivedFile)
        scope.cancel()
    }

    @Test
    fun clearingLastReceivedFileCancelsPendingDismiss() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val holder = MacroidStateHolder(
            completionAutoDismissMs = 40,
            completionScope = scope
        )
        holder.setLastReceivedFile("photo.jpg")
        holder.setLastReceivedFile(null)
        delay(80)
        assertNull(holder.state.value.lastReceivedFile)
        scope.cancel()
    }
}
