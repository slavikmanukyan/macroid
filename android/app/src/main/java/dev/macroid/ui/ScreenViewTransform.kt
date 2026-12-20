package dev.macroid.ui

/** Local pinch-zoom and pan for the Mac screen viewer. */
object ScreenViewTransform {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 6f

    fun nextScale(current: Float, zoomChange: Float): Float =
        (current * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)

    fun nextOffset(scale: Float, current: Float, pan: Float, viewSize: Float): Float {
        if (scale <= MIN_SCALE) return 0f
        return clampOffset(scale, current + pan, viewSize)
    }

    fun clampOffset(scale: Float, offset: Float, viewSize: Float): Float {
        if (scale <= MIN_SCALE || viewSize <= 0f) return 0f
        val max = viewSize * (scale - 1f) / 2f
        return offset.coerceIn(-max, max)
    }
}
