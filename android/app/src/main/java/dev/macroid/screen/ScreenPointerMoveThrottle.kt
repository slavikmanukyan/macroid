package dev.macroid.screen

/** Caps drag MOVE traffic to about one event per [minIntervalMs]. */
class ScreenPointerMoveThrottle(
    private val minIntervalMs: Long = 30L,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastSentAtMs: Long? = null
    private var pending: Pair<Double, Double>? = null

    fun offer(x: Double, y: Double): Pair<Double, Double>? {
        pending = x to y
        val now = nowMs()
        val last = lastSentAtMs
        if (last != null && now - last < minIntervalMs) {
            return null
        }
        lastSentAtMs = now
        val point = pending
        pending = null
        return point
    }

    fun flush(): Pair<Double, Double>? {
        val point = pending ?: return null
        pending = null
        lastSentAtMs = nowMs()
        return point
    }

    fun reset() {
        lastSentAtMs = null
        pending = null
    }
}
