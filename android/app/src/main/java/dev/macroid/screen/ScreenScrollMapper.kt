package dev.macroid.screen

import dev.macroid.protocol.MAX_SCREEN_POINTER_SCROLL_DELTA
import kotlin.math.abs

/**
 * Converts a two-finger pan in viewer pixels into protocol scroll deltas.
 * Finger motion is inverted so dragging up scrolls the Mac content down.
 */
object ScreenScrollMapper {
    const val PIXELS_PER_LINE = 24f

    fun deltas(panX: Float, panY: Float): Pair<Double, Double>? {
        val deltaX = clamp(-panX / PIXELS_PER_LINE)
        val deltaY = clamp(-panY / PIXELS_PER_LINE)
        if (deltaX == 0.0 && deltaY == 0.0) return null
        return deltaX to deltaY
    }

    fun clamp(value: Float): Double {
        val clamped = value.toDouble().coerceIn(-MAX_SCREEN_POINTER_SCROLL_DELTA, MAX_SCREEN_POINTER_SCROLL_DELTA)
        return if (abs(clamped) < 0.05) 0.0 else clamped
    }

    fun isPinch(zoom: Float): Boolean = abs(zoom - 1f) > 0.01f
}
