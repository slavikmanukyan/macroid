package dev.macroid.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenPointerMoveThrottleTest {
    @Test
    fun dropsMovesInsideThirtyMillisecondsAndFlushesLatest() {
        var now = 1_000L
        val throttle = ScreenPointerMoveThrottle(minIntervalMs = 30L, nowMs = { now })

        assertEquals(0.1 to 0.1, throttle.offer(0.1, 0.1))
        now += 10
        assertNull(throttle.offer(0.2, 0.2))
        now += 10
        assertNull(throttle.offer(0.3, 0.3))
        assertEquals(0.3 to 0.3, throttle.flush())
        now += 30
        assertEquals(0.4 to 0.4, throttle.offer(0.4, 0.4))
    }
}
