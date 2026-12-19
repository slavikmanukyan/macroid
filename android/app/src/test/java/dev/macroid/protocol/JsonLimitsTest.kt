package dev.macroid.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JsonLimitsTest {
    @Test
    fun allowsProtocolDepth() {
        val raw = """{"version":1,"payload":{"limits":{"maxClipboardBytes":1048576}}}"""
        JsonLimits.assertSafe(raw)
        assertTrue(JsonLimits.measuredDepth(raw) <= JsonLimits.MAX_DEPTH)
    }

    @Test
    fun rejectsDeepNesting() {
        val nested = "{\"a\":".repeat(40) + "1" + "}".repeat(40)
        try {
            JsonLimits.assertSafe(nested)
            fail("expected depth rejection")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("nesting"))
        }
        try {
            MacroidJson.decodeEnvelope(nested)
            fail("expected envelope decode to reject depth")
        } catch (_: Exception) {
            // expected
        }
    }

    @Test
    fun bracesInsideStringsDoNotCount() {
        val raw = "{\"text\":\"{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{\"}"
        JsonLimits.assertSafe(raw)
        assertEquals(1, JsonLimits.measuredDepth(raw))
    }
}
