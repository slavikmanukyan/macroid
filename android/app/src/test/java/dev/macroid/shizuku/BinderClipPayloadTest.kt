package dev.macroid.shizuku

import dev.macroid.protocol.MAX_CLIPBOARD_BYTES
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BinderClipPayloadTest {
    @Test
    fun ordinaryTextFitsInTheBinderBuffer() {
        assertTrue(BinderClipPayload.canParcel("hello"))
        assertTrue(BinderClipPayload.canParcel(null))
    }

    @Test
    fun asciiAtTheProtocolCapExceedsUtf16BinderBudget() {
        val ascii = "a".repeat(MAX_CLIPBOARD_BYTES)
        assertTrue(ascii.toByteArray(Charsets.UTF_8).size == MAX_CLIPBOARD_BYTES)
        assertFalse(BinderClipPayload.canParcel(ascii))
    }

    @Test
    fun utf16LengthIsTwoBytesPerCodeUnit() {
        assertTrue(BinderClipPayload.utf16Bytes("ab") == 4)
        val tooWide = "a".repeat((BinderClipPayload.BINDER_BUFFER_BYTES / 2))
        assertFalse(BinderClipPayload.canParcel(tooWide, maxUtf8Bytes = Int.MAX_VALUE))
    }
}
