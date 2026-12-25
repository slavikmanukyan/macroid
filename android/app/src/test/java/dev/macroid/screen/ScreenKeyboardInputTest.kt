package dev.macroid.screen

import dev.macroid.protocol.ScreenKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenKeyboardInputTest {
    private val anchor = ScreenKeyboardInput.ANCHOR
    private val command = listOf(ScreenKey.COMMAND)

    @Test
    fun typingSendsText() {
        assertEquals(
            listOf(ScreenKeystroke(text = "lo")),
            ScreenKeyboardInput.strokes("${anchor}hel", "${anchor}hello")
        )
    }

    @Test
    fun autocorrectReplacesTheWord() {
        assertEquals(
            listOf(
                ScreenKeystroke(key = "Backspace"),
                ScreenKeystroke(key = "Backspace"),
                ScreenKeystroke(text = "he")
            ),
            ScreenKeyboardInput.strokes("${anchor}teh", "${anchor}the")
        )
    }

    @Test
    fun backspaceInAnEmptyFieldStillReachesTheMac() {
        assertEquals(listOf(ScreenKeystroke(key = "Backspace")), ScreenKeyboardInput.strokes(anchor, ""))
        assertTrue(ScreenKeyboardInput.shouldReset(""))
    }

    @Test
    fun returnBecomesEnter() {
        assertEquals(
            listOf(ScreenKeystroke(text = "ls"), ScreenKeystroke(key = "Enter")),
            ScreenKeyboardInput.strokes(anchor, "${anchor}ls\n")
        )
        assertTrue(ScreenKeyboardInput.shouldReset("${anchor}ls\n"))
    }

    @Test
    fun modifierAppliesToTheFirstPressOnly() {
        assertEquals(
            listOf(ScreenKeystroke(key = "c", modifiers = command)),
            ScreenKeyboardInput.strokes(anchor, "${anchor}c", command)
        )
        assertEquals(
            listOf(ScreenKeystroke(key = "c", modifiers = command), ScreenKeystroke(text = "at")),
            ScreenKeyboardInput.strokes(anchor, "${anchor}cat", command)
        )
        assertEquals(
            listOf(ScreenKeystroke(key = "Backspace", modifiers = command)),
            ScreenKeyboardInput.strokes("${anchor}a", anchor, command)
        )
    }

    @Test
    fun longPasteIsSplitWithoutBreakingEmoji() {
        val text = "a".repeat(63) + "😀" + "b"
        val strokes = ScreenKeyboardInput.strokes(anchor, anchor + text)
        assertEquals(text, strokes.joinToString("") { it.text.orEmpty() })
        assertTrue(strokes.none { it.text.orEmpty().last().isHighSurrogate() })
    }

    @Test
    fun fieldStartsOverOnlyBetweenWords() {
        assertFalse(ScreenKeyboardInput.shouldReset(anchor + "a".repeat(200)))
        assertTrue(ScreenKeyboardInput.shouldReset(anchor + "a".repeat(200) + " "))
        assertFalse(ScreenKeyboardInput.shouldReset("${anchor}hi "))
    }
}
