package dev.macroid.screen

import dev.macroid.protocol.MAX_SCREEN_POINTER_SCROLL_DELTA

/**
 * Converts a two-finger pan into protocol scroll deltas. Content follows the fingers, and a
 * positive delta moves it down and right.
 *
 * The Mac scrolls by whole lines, so travel short of a line is carried over to the next event.
 * Sending it as a fraction would have it rounded away and slow scrolling would do nothing.
 */
class ScreenScrollMapper(private val pixelsPerLine: Float) {
    private var restX = 0f
    private var restY = 0f

    fun offer(panX: Float, panY: Float): Pair<Double, Double>? {
        restX += panX
        restY += panY
        val linesX = (restX / pixelsPerLine).toInt()
        val linesY = (restY / pixelsPerLine).toInt()
        if (linesX == 0 && linesY == 0) return null
        restX -= linesX * pixelsPerLine
        restY -= linesY * pixelsPerLine
        return clamp(linesX) to clamp(linesY)
    }

    fun reset() {
        restX = 0f
        restY = 0f
    }

    private fun clamp(lines: Int): Double =
        lines.toDouble().coerceIn(-MAX_SCREEN_POINTER_SCROLL_DELTA, MAX_SCREEN_POINTER_SCROLL_DELTA)
}
