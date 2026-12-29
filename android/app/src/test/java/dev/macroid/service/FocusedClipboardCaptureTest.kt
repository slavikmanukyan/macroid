package dev.macroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusedClipboardCaptureTest {
    @Test
    fun emptyClipDoesNotReadItemZero() {
        var accessed = false
        val text = FocusedClipboardCapture.capture(
            itemCount = 0,
            sdkInt = 34,
            extraIsSensitive = false,
            syncSensitive = false,
        ) {
            accessed = true
            "should-not-read"
        }
        assertNull(text)
        assertFalse(accessed)
    }

    @Test
    fun sensitiveClipIsSkippedUnlessSyncSensitiveEnabled() {
        var accessed = false
        val skipped = FocusedClipboardCapture.capture(
            itemCount = 1,
            sdkInt = 33,
            extraIsSensitive = true,
            syncSensitive = false,
        ) {
            accessed = true
            "password"
        }
        assertNull(skipped)
        assertFalse(accessed)

        val allowed = FocusedClipboardCapture.capture(
            itemCount = 1,
            sdkInt = 33,
            extraIsSensitive = true,
            syncSensitive = true,
        ) { "password" }
        assertEquals("password", allowed)
    }

    @Test
    fun sensitiveFlagIsIgnoredBelowApi33() {
        assertFalse(FocusedClipboardCapture.isSensitiveClip(sdkInt = 32, extraIsSensitive = true))
        val text = FocusedClipboardCapture.capture(
            itemCount = 1,
            sdkInt = 32,
            extraIsSensitive = true,
            syncSensitive = false,
        ) { "copied" }
        assertEquals("copied", text)
    }

    @Test
    fun ordinaryClipReturnsPrimaryText() {
        val text = FocusedClipboardCapture.capture(
            itemCount = 1,
            sdkInt = 34,
            extraIsSensitive = false,
            syncSensitive = false,
        ) { "hello" }
        assertEquals("hello", text)
        assertTrue(FocusedClipboardCapture.shouldReadPrimaryItem(1))
        assertFalse(FocusedClipboardCapture.shouldReadPrimaryItem(0))
    }

    @Test
    fun imageClipIsNotTreatedAsText() {
        assertTrue(FocusedClipboardCapture.isImageOnly(hasImageType = true, itemText = null))
        assertFalse(FocusedClipboardCapture.isImageOnly(hasImageType = true, itemText = "cell A1"))
        assertFalse(FocusedClipboardCapture.isImageOnly(hasImageType = false, itemText = null))
    }
}
