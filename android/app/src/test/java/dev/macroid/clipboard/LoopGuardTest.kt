package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardDigest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopGuardTest {
    @Test
    fun suppressesRemoteApplyEcho() {
        val guard = LoopGuard()
        val hash = ClipboardDigest.sha256("hello")
        assertTrue(guard.shouldEmitLocalChange(hash))
        guard.noteRemoteApply(hash)
        assertFalse(guard.shouldEmitLocalChange(hash))
    }

    @Test
    fun allowsRecopyAfterDistinctLocalChange() {
        val guard = LoopGuard()
        val hello = ClipboardDigest.sha256("hello")
        val world = ClipboardDigest.sha256("world")

        guard.noteRemoteApply(hello)
        assertFalse(guard.shouldEmitLocalChange(hello))

        assertTrue(guard.shouldEmitLocalChange(world))
        assertNull(guard.lastRemoteAppliedHash)

        assertTrue(guard.shouldEmitLocalChange(hello))
    }
}
