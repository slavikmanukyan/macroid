package dev.macroid.screen

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenKeyboardDiffTest {
    @Test
    fun appendDeleteAndReplacementUseCommonPrefix() {
        assertEquals(ScreenKeyboardDiff.Edit(0, "lo"), ScreenKeyboardDiff.diff("hel", "hello"))
        assertEquals(ScreenKeyboardDiff.Edit(2, ""), ScreenKeyboardDiff.diff("hello", "hel"))
        assertEquals(ScreenKeyboardDiff.Edit(2, "he"), ScreenKeyboardDiff.diff("teh", "the"))
        assertEquals(ScreenKeyboardDiff.Edit(2, "p"), ScreenKeyboardDiff.diff("hello", "help"))
        assertEquals(ScreenKeyboardDiff.Edit(0, "hello"), ScreenKeyboardDiff.diff("", "hello"))
    }

    @Test
    fun emojiReplacementDoesNotSplitSurrogatePairs() {
        val grin = "😀"
        val wink = "😉"
        val edit = ScreenKeyboardDiff.diff("hi$grin", "hi$wink")
        assertEquals(1, edit.backspaces)
        assertEquals(wink, edit.inserted)
    }
}
