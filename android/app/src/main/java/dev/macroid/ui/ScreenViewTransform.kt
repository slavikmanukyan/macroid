package dev.macroid.ui

import kotlin.math.max

/**
 * Zoom and pan for the Mac screen viewer, one axis at a time. The frame is centered in the
 * view, `drawn` is its on-screen length, and `offset` moves it away from the center.
 */
object ScreenViewTransform {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 6f

    /** A desktop squeezed onto a phone in portrait is unreadable, so control starts closer in. */
    private const val CONTROL_FILL = 0.62f
    private const val MAX_CONTROL_SCALE = 2.4f

    fun nextScale(current: Float, zoomChange: Float): Float =
        (current * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)

    /** Size of the frame at scale 1, fitted into the view. */
    fun fitSize(viewWidth: Float, viewHeight: Float, imageWidth: Int, imageHeight: Int): Pair<Float, Float> {
        if (viewWidth <= 0f || viewHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) return 0f to 0f
        val fit = minOf(viewWidth / imageWidth, viewHeight / imageHeight)
        return imageWidth * fit to imageHeight * fit
    }

    fun controlScale(fitHeight: Float, viewHeight: Float): Float {
        if (fitHeight <= 0f) return MIN_SCALE
        return (viewHeight * CONTROL_FILL / fitHeight).coerceIn(MIN_SCALE, MAX_CONTROL_SCALE)
    }

    /** [insetStart] and [insetEnd] let the frame slide out from under controls on that edge. */
    fun clampOffset(
        offset: Float,
        drawn: Float,
        view: Float,
        insetStart: Float = 0f,
        insetEnd: Float = 0f
    ): Float {
        val overflow = max(0f, (drawn - view) / 2f)
        return offset.coerceIn(-overflow - insetEnd, overflow + insetStart)
    }

    /** Keeps the point under the fingers still while zooming. [focus] is measured from the view center. */
    fun zoomOffset(offset: Float, focus: Float, ratio: Float): Float = focus - (focus - offset) * ratio

    /** Where a normalized frame coordinate sits in the view. */
    fun toView(point: Float, offset: Float, drawn: Float, view: Float): Float =
        view / 2f + offset + (point - 0.5f) * drawn

    /** Pans just far enough to keep [point] out of the insets, showing past the frame edge if it must. */
    fun follow(
        offset: Float,
        point: Float,
        drawn: Float,
        view: Float,
        insetStart: Float,
        insetEnd: Float
    ): Float {
        val position = toView(point, offset, drawn, view)
        val high = max(insetStart, view - insetEnd)
        val next = offset + (position.coerceIn(insetStart, high) - position)
        return clampOffset(next, drawn, view, insetStart, insetEnd)
    }
}
