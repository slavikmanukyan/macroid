package dev.macroid.transport

import kotlin.math.min
import kotlin.random.Random

/**
 * Exponential backoff with jitter for WebSocket reconnects.
 *
 * Attempt 0 starts at [initialDelayMs] (1s). Each failure doubles the delay
 * up to [maxDelayMs] (30s). Jitter draws uniformly from
 * `[(1 - jitterRatio) * exp, exp]`. A healthy connection resets the attempt
 * counter via [reset].
 */
class ReconnectPolicy(
    val initialDelayMs: Long = 1_000L,
    val maxDelayMs: Long = 30_000L,
    val jitterRatio: Double = 0.5,
    private val random: Random = Random.Default
) {
    var attempt: Int = 0
        private set

    fun reset() {
        attempt = 0
    }

    fun nextDelayMs(): Long {
        val delay = delayForAttempt(attempt)
        attempt += 1
        return delay
    }

    fun delayForAttempt(attempt: Int): Long {
        val shift = attempt.coerceIn(0, 16)
        val exponential = min(maxDelayMs, initialDelayMs * (1L shl shift))
        val ratio = jitterRatio.coerceIn(0.0, 1.0)
        if (ratio == 0.0) return exponential
        val floor = (exponential * (1.0 - ratio)).toLong().coerceAtLeast(0L)
        val span = (exponential - floor).coerceAtLeast(0L)
        val jitter = if (span == 0L) 0L else (random.nextDouble() * (span + 1)).toLong().coerceAtMost(span)
        return (floor + jitter).coerceAtMost(maxDelayMs)
    }
}
