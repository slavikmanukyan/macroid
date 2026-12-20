package dev.macroid.ui

/** Local pinch-zoom and pan for the Mac screen viewer. */
object ScreenViewTransform {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 6f

    fun nextScale(current: Float, zoomChange: Float): Float =
        (current * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)

    fun nextOffset(scale: Float, current: Float, pan: Float): Float =
        if (scale <= MIN_SCALE) 0f else current + pan
}
