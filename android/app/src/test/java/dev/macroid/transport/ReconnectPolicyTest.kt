package dev.macroid.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReconnectPolicyTest {
    @Test
    fun exponentialBackoffCapsAtThirtySeconds() {
        val policy = ReconnectPolicy(jitterRatio = 0.0, random = Random(0))
        assertEquals(1_000L, policy.delayForAttempt(0))
        assertEquals(2_000L, policy.delayForAttempt(1))
        assertEquals(4_000L, policy.delayForAttempt(2))
        assertEquals(8_000L, policy.delayForAttempt(3))
        assertEquals(16_000L, policy.delayForAttempt(4))
        assertEquals(30_000L, policy.delayForAttempt(5))
        assertEquals(30_000L, policy.delayForAttempt(8))
    }

    @Test
    fun jitterStaysWithinHalfToFullDelay() {
        val policy = ReconnectPolicy(jitterRatio = 0.5, random = Random(1))
        repeat(20) {
            val delay = policy.delayForAttempt(3)
            assertTrue("delay=$delay", delay in 4_000L..8_000L)
        }
    }

    @Test
    fun resetClearsAttemptCounter() {
        val policy = ReconnectPolicy(jitterRatio = 0.0)
        policy.nextDelayMs()
        policy.nextDelayMs()
        assertEquals(2, policy.attempt)
        policy.reset()
        assertEquals(0, policy.attempt)
        assertEquals(1_000L, policy.nextDelayMs())
    }
}
