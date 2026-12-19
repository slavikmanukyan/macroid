package dev.macroid.clipboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class ClipboardImageReadCapTest {
    @Test
    fun readCappedReturnsBytesWithinLimit() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val read = AndroidClipboardAccess.readCapped(ByteArrayInputStream(bytes), 8)
        assertArrayEquals(bytes, read)
    }

    @Test
    fun readCappedRejectsStreamsOverLimit() {
        val bytes = ByteArray(32) { 7 }
        assertNull(AndroidClipboardAccess.readCapped(ByteArrayInputStream(bytes), 16))
    }
}
