package dev.macroid.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalScreenPolicyTest {
    private fun follows(following: Boolean, previous: Int, position: Int, end: Int) =
        TerminalScreenPolicy.follows(following, previous, position, end, slack = 10)

    @Test
    fun followsThroughNewOutputAndTheKeyboard() {
        assertTrue(follows(true, previous = 100, position = 100, end = 100))
        assertTrue(follows(true, previous = 100, position = 100, end = 900))
        assertTrue(follows(true, previous = 900, position = 100, end = 100))
    }

    @Test
    fun scrollingUpLetsGoUntilTheEndIsReachedAgain() {
        assertFalse(follows(true, previous = 900, position = 700, end = 900))
        assertFalse(follows(false, previous = 700, position = 700, end = 1500))
        assertFalse(follows(false, previous = 700, position = 800, end = 1500))
        assertTrue(follows(false, previous = 800, position = 1495, end = 1500))
    }

    @Test
    fun historyIsNewestFirstWithoutRepeatsAndNarrowsAsYouType() {
        val history = listOf("ls", "git status", "ls", "git log")
        assertEquals(listOf("git log", "ls", "git status"), TerminalScreenPolicy.historyMatches(history, ""))
        assertEquals(listOf("git log", "git status"), TerminalScreenPolicy.historyMatches(history, "GIT "))
        assertEquals(3, TerminalScreenPolicy.historyMatches(history, "nothing like it").size)
    }

    @Test
    fun pathKeepsTheFolderYouAreIn() {
        assertEquals("~", TerminalScreenPolicy.shortPath("/Users/alice"))
        assertEquals("~/work/macroid", TerminalScreenPolicy.shortPath("/Users/alice/work/macroid"))
        assertEquals("/Users/Shared/x", TerminalScreenPolicy.shortPath("/Users/Shared/x"))
        assertEquals("/", TerminalScreenPolicy.shortPath("/"))
        assertEquals("…/main/java", TerminalScreenPolicy.shortPath("/Users/a/projects/app/src/main/java", 13))
    }
}
