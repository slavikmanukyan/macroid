package dev.macroid.screen

/**
 * Maps a touch on a ContentScale.Fit image onto normalized Mac display coordinates.
 * Returns null when the touch lands in the letterbox around the frame.
 */
object ScreenPointerMapper {
    fun mapFit(
        touchX: Float,
        touchY: Float,
        viewWidth: Float,
        viewHeight: Float,
        imageWidth: Int,
        imageHeight: Int
    ): Pair<Double, Double>? {
        if (viewWidth <= 0f || viewHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) {
            return null
        }
        val scale = minOf(viewWidth / imageWidth.toFloat(), viewHeight / imageHeight.toFloat())
        val drawnWidth = imageWidth * scale
        val drawnHeight = imageHeight * scale
        val offsetX = (viewWidth - drawnWidth) / 2f
        val offsetY = (viewHeight - drawnHeight) / 2f
        val localX = touchX - offsetX
        val localY = touchY - offsetY
        if (localX < 0f || localY < 0f || localX > drawnWidth || localY > drawnHeight) {
            return null
        }
        val x = (localX / drawnWidth).toDouble().coerceIn(0.0, 1.0)
        val y = (localY / drawnHeight).toDouble().coerceIn(0.0, 1.0)
        return x to y
    }

    /**
     * Converts a touch on a zoomed/panned viewer back into the untransformed
     * ContentScale.Fit layout coordinates used by [mapFit].
     */
    fun unapplyViewerTransform(
        touchX: Float,
        touchY: Float,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        translationX: Float,
        translationY: Float
    ): Pair<Float, Float> {
        if (scale == 0f || viewWidth <= 0f || viewHeight <= 0f) {
            return touchX to touchY
        }
        val centerX = viewWidth / 2f
        val centerY = viewHeight / 2f
        val x = (touchX - centerX - translationX) / scale + centerX
        val y = (touchY - centerY - translationY) / scale + centerY
        return x to y
    }
}
