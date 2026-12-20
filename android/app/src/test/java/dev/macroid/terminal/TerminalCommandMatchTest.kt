package dev.macroid.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalCommandMatchTest {
    @Test
    fun matchingCommandIdApplies() {
        assertTrue(TerminalCommandMatch.applies("cmd-1", "cmd-1"))
    }

    @Test
    fun mismatchedCommandIdIsDropped() {
        assertFalse(TerminalCommandMatch.applies("cmd-old", "cmd-new"))
    }

    @Test
    fun lateMessageAfterClearIsDropped() {
        assertFalse(TerminalCommandMatch.applies("cmd-old", null))
    }

    @Test
    fun statusWithoutCommandIdStillApplies() {
        assertTrue(TerminalCommandMatch.applies(null, "cmd-1"))
        assertTrue(TerminalCommandMatch.applies(null, null))
    }
}
