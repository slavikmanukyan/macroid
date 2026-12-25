package dev.macroid.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenScrollMapperTest {
    @Test
    fun contentFollowsTheFingers() {
        val mapper = ScreenScrollMapper(pixelsPerLine = 20f)
        assertEquals(2.0 to -1.0, mapper.offer(panX = 40f, panY = -20f))
    }

    @Test
    fun slowTravelAddsUpToALine() {
        val mapper = ScreenScrollMapper(pixelsPerLine = 20f)
        assertNull(mapper.offer(0f, 8f))
        assertNull(mapper.offer(0f, 8f))
        assertEquals(0.0 to 1.0, mapper.offer(0f, 8f))
        assertNull("the 4px left over is not a line yet", mapper.offer(0f, 8f))
        assertEquals(0.0 to 1.0, mapper.offer(0f, 8f))
    }

    @Test
    fun hugePanIsClampedToTheProtocolLimit() {
        val mapper = ScreenScrollMapper(pixelsPerLine = 1f)
        assertEquals(-100.0 to 100.0, mapper.offer(-10_000f, 10_000f))
    }

    @Test
    fun resetDropsTheRemainder() {
        val mapper = ScreenScrollMapper(pixelsPerLine = 20f)
        mapper.offer(0f, 19f)
        mapper.reset()
        assertNull(mapper.offer(0f, 19f))
    }
}
