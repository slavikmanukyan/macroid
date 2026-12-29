package dev.macroid.ui

import dev.macroid.service.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroidStateHolderTest {
    @Test
    fun pairingValidationUpdatesErrorState() {
        val holder = MacroidStateHolder()
        holder.updatePairing { it.copy(host = "100.64.0.10", pairingCode = "482917", useTls = false) }
        val error = holder.validatePairing()
        assertEquals(PairingError.MAGICDNS_REQUIRED, error)
        assertEquals(PairingError.MAGICDNS_REQUIRED, holder.state.value.pairingError)
    }

    @Test
    fun successfulPairingClearsErrorAndMarksHost() {
        val holder = MacroidStateHolder()
        holder.setPairingError(PairingError.UNREACHABLE)
        holder.markPaired("my-mac.tailnet.ts.net", "My Mac", ConnectionStatus.CONNECTED)
        val state = holder.state.value
        assertTrue(state.isPaired)
        assertEquals("my-mac.tailnet.ts.net", state.pairedHost)
        assertEquals(ConnectionStatus.CONNECTED, state.connection)
        assertNull(state.pairingError)
    }

    @Test
    fun syncTogglePauseAndUnpairTransitions() {
        val holder = MacroidStateHolder()
        holder.markPaired("my-mac.tailnet.ts.net", "My Mac", ConnectionStatus.CONNECTED)
        holder.setSyncEnabled(false)
        assertFalse(holder.state.value.syncEnabled)
        holder.setSyncEnabled(true)
        holder.setPaused(true)
        assertTrue(holder.state.value.paused)
        assertEquals(ConnectionStatus.PAUSED, holder.state.value.connection)
        holder.markUnpaired()
        assertFalse(holder.state.value.isPaired)
        assertEquals(ConnectionStatus.UNPAIRED, holder.state.value.connection)
    }

    @Test
    fun recentItemsDedupTapCopySourceAndClear() {
        val holder = MacroidStateHolder()
        holder.addRecent(SyncedClipboardItem("hello", "aaa", "out"))
        holder.addRecent(SyncedClipboardItem("world", "bbb", "in"))
        holder.addRecent(SyncedClipboardItem("hello", "aaa", "out"))
        assertEquals(listOf("aaa", "bbb"), holder.state.value.recentItems.map { it.sha256 })
        holder.clearRecent()
        assertTrue(holder.state.value.recentItems.isEmpty())
    }

    @Test
    fun syncSensitiveDefaultsOffAndCanBeEnabled() {
        val holder = MacroidStateHolder()
        assertFalse(holder.state.value.syncSensitive)
        holder.setSyncSensitive(true)
        assertTrue(holder.state.value.syncSensitive)
    }

    @Test
    fun shizukuAutoSyncDefaultsOffAndStatusCanMoveToActive() {
        val holder = MacroidStateHolder()
        assertFalse(holder.state.value.shizukuAutoSync)
        assertEquals(
            dev.macroid.shizuku.ShizukuAutoSyncStatus.DISABLED,
            holder.state.value.shizukuStatus,
        )
        holder.setShizukuAutoSync(true)
        holder.setShizukuStatus(dev.macroid.shizuku.ShizukuAutoSyncStatus.ACTIVE)
        assertTrue(holder.state.value.shizukuAutoSync)
        assertEquals(
            dev.macroid.shizuku.ShizukuAutoSyncStatus.ACTIVE,
            holder.state.value.shizukuStatus,
        )
    }

    @Test
    fun notificationMirroringDefaultsOffAndFullTextStaysIndependent() {
        val holder = MacroidStateHolder()
        assertFalse(holder.state.value.notificationMirroring)
        assertFalse(holder.state.value.notificationFullText)
        assertFalse(holder.state.value.notificationAccessGranted)
        holder.setNotificationMirroring(true)
        holder.setNotificationFullText(true)
        holder.setNotificationAccessGranted(true)
        assertTrue(holder.state.value.notificationMirroring)
        assertTrue(holder.state.value.notificationFullText)
        assertTrue(holder.state.value.notificationAccessGranted)
    }

    @Test
    fun feedbackNonceBumpsOnNewMessageAndClearsWithoutSticking() {
        val holder = MacroidStateHolder()
        assertNull(holder.state.value.feedback)
        assertEquals(0L, holder.state.value.feedbackNonce)

        holder.setFeedback("Clipboard pushed")
        assertEquals("Clipboard pushed", holder.state.value.feedback)
        assertEquals(1L, holder.state.value.feedbackNonce)

        holder.setConnection(ConnectionStatus.CONNECTED)
        assertEquals("Clipboard pushed", holder.state.value.feedback)
        assertEquals(1L, holder.state.value.feedbackNonce)

        holder.clearFeedback()
        assertNull(holder.state.value.feedback)
        assertEquals(1L, holder.state.value.feedbackNonce)

        holder.setFeedback("Clipboard pushed")
        assertEquals("Clipboard pushed", holder.state.value.feedback)
        assertEquals(2L, holder.state.value.feedbackNonce)

        holder.setFeedback(null)
        assertNull(holder.state.value.feedback)
        assertEquals(2L, holder.state.value.feedbackNonce)
    }

    @Test
    fun screenReconnectKeepsViewerOpenUntilClose() {
        val holder = MacroidStateHolder()
        holder.setScreenView(open = true, status = "streaming")
        holder.noteScreenFrame(1280, 800)
        holder.setScreenReconnecting(true)
        holder.setScreenStatus("connecting", null)
        assertTrue(holder.state.value.screenViewOpen)
        assertTrue(holder.state.value.screenReconnecting)
        holder.noteScreenFrame(1280, 800)
        assertFalse(holder.state.value.screenReconnecting)
        holder.clearScreenView()
        assertFalse(holder.state.value.screenViewOpen)
        assertFalse(holder.state.value.screenReconnecting)
    }

    @Test
    fun pairingFailureStatesAreDistinct() {
        val holder = MacroidStateHolder()
        holder.setPairingError(PairingError.EXPIRED_CODE)
        assertEquals(PairingError.EXPIRED_CODE, holder.state.value.pairingError)
        holder.setPairingError(PairingError.ALREADY_PAIRED)
        assertEquals(PairingError.ALREADY_PAIRED, holder.state.value.pairingError)
        holder.setPairingError(PairingError.NOT_ON_TAILNET)
        assertEquals(PairingError.NOT_ON_TAILNET, holder.state.value.pairingError)
        holder.setPairingError(PairingError.INVALID_PAYLOAD)
        assertEquals(PairingError.INVALID_PAYLOAD, holder.state.value.pairingError)
        holder.setPairingError(PairingError.RATE_LIMITED)
        assertEquals(PairingError.RATE_LIMITED, holder.state.value.pairingError)
        holder.setPairingError(PairingError.UNREACHABLE)
        assertEquals(PairingError.UNREACHABLE, holder.state.value.pairingError)
    }

    @Test
    fun applyQrFillsHostPortAndCodeFromPastedPayload() {
        val holder = MacroidStateHolder()
        holder.updatePairing { it.copy(qrPayload = "macroid://pair?host=my-mac.tailnet.ts.net") }
        holder.applyQr(
            PairingFormState(
                host = "my-mac.tailnet.ts.net",
                port = "17490",
                pairingCode = "482917",
                qrPayload = "macroid://pair?host=my-mac.tailnet.ts.net&port=17490&code=482917",
                useTls = false
            )
        )
        val pairing = holder.state.value.pairing
        assertEquals("my-mac.tailnet.ts.net", pairing.host)
        assertEquals("17490", pairing.port)
        assertEquals("482917", pairing.pairingCode)
        assertNull(holder.state.value.pairingError)
        assertNull(PairingValidator.validate(pairing))
    }

    @Test
    fun terminalHistoryStaysInMemoryAndSupportsRecallAndClear() {
        val holder = MacroidStateHolder()
        holder.beginTerminalCommand("cmd-1", "uname -a")
        holder.beginTerminalCommand("cmd-2", "pwd")
        assertEquals(listOf("uname -a", "pwd"), holder.state.value.terminalHistory)

        holder.recallTerminalHistory(older = true)
        assertEquals("pwd", holder.state.value.terminalCommandDraft)
        holder.recallTerminalHistory(older = true)
        assertEquals("uname -a", holder.state.value.terminalCommandDraft)
        holder.recallTerminalHistory(older = false)
        assertEquals("pwd", holder.state.value.terminalCommandDraft)

        holder.clearTerminalHistory()
        assertTrue(holder.state.value.terminalHistory.isEmpty())
        assertEquals("pwd", holder.state.value.terminalCommandDraft)
    }

    @Test
    fun terminalDisconnectClearsWorkingDirectoryAndKeepsHistory() {
        val holder = MacroidStateHolder()
        holder.beginTerminalCommand("cmd-1", "pwd")
        holder.setTerminalStatus("finished", exitCode = 0, cwd = "/Users/example")
        holder.markTerminalDisconnected()
        assertEquals("idle", holder.state.value.terminalStatus)
        assertNull(holder.state.value.terminalCwd)
        assertEquals(listOf("pwd"), holder.state.value.terminalHistory)
    }

    @Test
    fun runningACommandEmptiesTheInputAndReloadsTheField() {
        val holder = MacroidStateHolder()
        holder.setTerminalDraft("pwd")
        val revision = holder.state.value.terminalDraftRevision
        holder.beginTerminalCommand("cmd-1", "pwd")
        assertEquals("", holder.state.value.terminalCommandDraft)
        assertEquals(revision + 1, holder.state.value.terminalDraftRevision)
        holder.beginTerminalCommand("cmd-2", "pwd")
        assertEquals(listOf("pwd"), holder.state.value.terminalHistory)
        holder.recallTerminalHistory(older = true)
        assertEquals("pwd", holder.state.value.terminalCommandDraft)
        assertEquals(revision + 3, holder.state.value.terminalDraftRevision)
    }

    @Test
    fun terminalOutputBelongsToItsCommandAndCanBeCleared() {
        val holder = MacroidStateHolder()
        holder.beginTerminalCommand("cmd-1", "false")
        holder.appendTerminalOutput("oops\n", stderr = true)
        holder.setTerminalStatus("failed", exitCode = 1)
        val block = holder.state.value.terminalTranscript.blocks.single()
        assertEquals("oops", block.output)
        assertEquals("failed", block.status)
        assertEquals(1, block.exitCode)
        holder.clearTerminalOutput()
        assertTrue(holder.state.value.terminalTranscript.blocks.isEmpty())
        assertEquals(listOf("false"), holder.state.value.terminalHistory)
    }
}
