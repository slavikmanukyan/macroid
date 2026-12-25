package dev.macroid.screen

/** Turns finger travel into pointer travel: slow is precise, fast crosses the screen. */
object ScreenPointerMotion {
    private const val SLOW_DP_PER_MS = 0.2f
    private const val FAST_DP_PER_MS = 1.6f
    private const val SLOW_GAIN = 0.8f
    private const val FAST_GAIN = 2.2f

    fun gain(distanceDp: Float, elapsedMs: Long): Float {
        val speed = distanceDp / elapsedMs.coerceAtLeast(1L)
        val progress = ((speed - SLOW_DP_PER_MS) / (FAST_DP_PER_MS - SLOW_DP_PER_MS)).coerceIn(0f, 1f)
        return SLOW_GAIN + (FAST_GAIN - SLOW_GAIN) * progress
    }

    /** Moves a normalized coordinate by [pixels] on a frame drawn [drawn] pixels long. */
    fun move(point: Float, pixels: Float, drawn: Float): Float {
        if (drawn <= 0f) return point
        return (point + pixels / drawn).coerceIn(0f, 1f)
    }
}

/** Counts taps close together in time as double and triple clicks. */
class ScreenClickCounter(private val windowMs: Long) {
    private var lastAtMs: Long? = null
    private var count = 0

    fun next(nowMs: Long): Int {
        val last = lastAtMs
        count = if (last != null && nowMs - last <= windowMs && count < 3) count + 1 else 1
        lastAtMs = nowMs
        return count
    }

    /** The pointer went somewhere else, so the next tap starts over. */
    fun reset() {
        lastAtMs = null
        count = 0
    }
}
