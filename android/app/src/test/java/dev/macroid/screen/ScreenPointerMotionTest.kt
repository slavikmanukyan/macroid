package dev.macroid.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenPointerMotionTest {
    @Test
    fun slowIsFinerThanFast() {
        val slow = ScreenPointerMotion.gain(distanceDp = 1f, elapsedMs = 16)
        val fast = ScreenPointerMotion.gain(distanceDp = 40f, elapsedMs = 16)
        assertTrue(slow < 1f)
        assertTrue(fast > 2f)
    }

    @Test
    fun zeroElapsedTimeIsSafe() {
        assertTrue(ScreenPointerMotion.gain(1f, 0).isFinite())
    }

    @Test
    fun pointerStopsAtTheEdges() {
        assertEquals(0.6f, ScreenPointerMotion.move(0.5f, 100f, drawn = 1000f), 0.0001f)
        assertEquals(1f, ScreenPointerMotion.move(0.95f, 100f, drawn = 1000f), 0f)
        assertEquals(0f, ScreenPointerMotion.move(0.05f, -100f, drawn = 1000f), 0f)
        assertEquals(0.5f, ScreenPointerMotion.move(0.5f, 100f, drawn = 0f), 0f)
    }

    @Test
    fun quickTapsCountUpToATripleClick() {
        val clicks = ScreenClickCounter(windowMs = 300)
        assertEquals(1, clicks.next(1_000))
        assertEquals(2, clicks.next(1_200))
        assertEquals(3, clicks.next(1_400))
        assertEquals(1, clicks.next(1_500))
        assertEquals(1, clicks.next(2_500))
    }

    @Test
    fun movingBetweenTapsStartsOver() {
        val clicks = ScreenClickCounter(windowMs = 300)
        clicks.next(1_000)
        clicks.reset()
        assertEquals(1, clicks.next(1_100))
    }
}
