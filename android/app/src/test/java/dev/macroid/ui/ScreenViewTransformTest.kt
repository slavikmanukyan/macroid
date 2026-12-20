package dev.macroid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenViewTransformTest {
    @Test
    fun pinchZoomStaysWithinReadableRange() {
        assertEquals(2f, ScreenViewTransform.nextScale(1f, 2f), 0.001f)
        assertEquals(ScreenViewTransform.MAX_SCALE, ScreenViewTransform.nextScale(5f, 4f), 0.001f)
        assertEquals(ScreenViewTransform.MIN_SCALE, ScreenViewTransform.nextScale(1.2f, 0.1f), 0.001f)
    }

    @Test
    fun panResetsWhenZoomReturnsToFit() {
        assertEquals(12f, ScreenViewTransform.nextOffset(2f, 4f, 8f, viewSize = 100f), 0.001f)
        assertEquals(0f, ScreenViewTransform.nextOffset(1f, 40f, 8f, viewSize = 100f), 0.001f)
    }

    @Test
    fun panKeepsAnEdgeOfTheImageOnScreen() {
        assertEquals(50f, ScreenViewTransform.nextOffset(2f, 40f, 80f, viewSize = 100f), 0.001f)
        assertEquals(-50f, ScreenViewTransform.nextOffset(2f, -40f, -80f, viewSize = 100f), 0.001f)
        assertEquals(250f, ScreenViewTransform.clampOffset(6f, 400f, viewSize = 100f), 0.001f)
        assertEquals(0f, ScreenViewTransform.clampOffset(1f, 40f, viewSize = 100f), 0.001f)
    }
}
