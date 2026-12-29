package dev.macroid.terminal

import dev.macroid.protocol.TerminalStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalTranscriptTest {
    private fun running() = TerminalTranscript().begin("1", "make")
    private fun shown(vararg parts: String) =
        parts.fold(running()) { transcript, part -> transcript.append(part) }.blocks.last().output

    @Test
    fun keepsStreamsApartAndInOrder() {
        val block = running().append("a\n").append("b\n").append("bad\n", stderr = true).append("c\n").blocks.last()
        assertEquals(
            listOf(TerminalChunk("a\nb\n"), TerminalChunk("bad\n", stderr = true), TerminalChunk("c\n")),
            block.chunks
        )
        assertEquals("a\nb\nbad\nc", block.output)
    }

    @Test
    fun stripsColorsAndTitles() {
        assertEquals("red plain", shown("\u001B[1;31mred\u001B[0m plain\n"))
        assertEquals("ok", shown("\u001B]0;title\u0007ok"))
        assertEquals("ok", shown("\u001B]8;;http://x\u001B\\ok"))
        assertEquals("ok", shown("\u001B(Bok"))
    }

    @Test
    fun stripsAnEscapeSplitAcrossChunks() {
        assertEquals("red", shown("\u001B[3", "1mred"))
        assertEquals("red", shown("\u001B", "[31mred"))
    }

    @Test
    fun carriageReturnRedrawsTheLine() {
        assertEquals("start\n100%", shown("start\n10%\r55%\r100%\n"))
        assertEquals("a\nb", shown("a\r\nb\r\n"))
        assertEquals("a\nb", shown("a\r", "\nb"))
        assertEquals("100%", shown("10%\r", "100%"))
    }

    @Test
    fun backspaceOverstrikeReadsAsPlainText() {
        assertEquals("NAME", shown("N\bNA\bAM\bME\bE\n"))
    }

    @Test
    fun recordsHowACommandEndedOnce() {
        val done = running().finish(TerminalStatus.FAILED, 2)
        assertEquals(2, done.blocks.last().exitCode)
        assertEquals(done, done.finish(TerminalStatus.UNAVAILABLE))
        assertNull(running().finish(null).blocks.last().status)
    }

    @Test
    fun dropsOldestOutputFirst() {
        val transcript = TerminalTranscript(maxChars = 20)
            .begin("1", "one").append("1111111111")
            .begin("2", "two").append("2222222222")
        assertEquals(listOf("two"), transcript.blocks.map { it.command })
        val long = transcript.append("3333333333")
        assertEquals("22222223333333333", long.blocks.single().output)
        assertTrue(long.blocks.sumOf { it.size } <= 20)
    }

    @Test
    fun clearKeepsTheRunningCommand() {
        val transcript = running().append("x").finish(TerminalStatus.FINISHED, 0).begin("2", "tail").append("y")
        val cleared = transcript.cleared()
        assertEquals(listOf("tail"), cleared.blocks.map { it.command })
        assertEquals("", cleared.blocks.single().output)
        assertEquals("z", cleared.append("z").blocks.single().output)
    }
}
