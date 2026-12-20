package dev.macroid.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenScrollMapperTest {
    @Test
    fun panConvertsToClampedLineDeltas() {
        val (dx, dy) = ScreenScrollMapper.deltas(panX = 48f, panY = -24f)!!
        assertEquals(-2.0, dx, 0.001)
        assertEquals(1.0, dy, 0.001)
    }

    @Test
    fun tinyPanIsIgnoredAndLargePanIsClamped() {
        assertNull(ScreenScrollMapper.deltas(0.4f, -0.4f))
        val (dx, dy) = ScreenScrollMapper.deltas(panX = -10_000f, panY = 10_000f)!!
        assertEquals(100.0, dx, 0.0)
        assertEquals(-100.0, dy, 0.0)
    }

    @Test
    fun pinchIsDetectedFromZoomChange() {
        assertFalse(ScreenScrollMapper.isPinch(1f))
        assertTrue(ScreenScrollMapper.isPinch(1.05f))
    }
}
