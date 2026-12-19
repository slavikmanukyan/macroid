package dev.macroid.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardDigestTest {
    @Test
    fun helloHashMatchesGoldenVector() {
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            ClipboardDigest.sha256("hello")
        )
        assertEquals(5, ClipboardDigest.snapshot("hello").byteLength)
    }

    @Test
    fun emptyHash() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ClipboardDigest.sha256("")
        )
    }

    @Test
    fun unicodeIsUtf8Bytes() {
        val snapshot = ClipboardDigest.snapshot("café ☕")
        assertEquals(9, snapshot.byteLength)
        assertEquals(
            "a7e46d54289812af2aa5b08c2fbab5d24bccfc6586df55b187272c8a2a31c85f",
            snapshot.sha256
        )
    }

    @Test
    fun mismatchIsRejected() {
        val update = ClipboardUpdate(
            text = "hello",
            sha256 = "a".repeat(64),
            byteLength = 5
        )
        assertFalse(ClipboardDigest.matches(update))
        assertTrue(ClipboardDigest.matches(ClipboardUpdate.utf8("hello")))
    }
}

private fun ClipboardUpdate.Companion.utf8(text: String): ClipboardUpdate {
    val snapshot = ClipboardDigest.snapshot(text)
    return ClipboardUpdate(text = text, sha256 = snapshot.sha256, byteLength = snapshot.byteLength)
}
