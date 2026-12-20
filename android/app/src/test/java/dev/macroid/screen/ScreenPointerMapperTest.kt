package dev.macroid.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenPointerMapperTest {
    @Test
    fun mapsCenterOfFittedImage() {
        val mapped = ScreenPointerMapper.mapFit(
            touchX = 100f,
            touchY = 50f,
            viewWidth = 200f,
            viewHeight = 100f,
            imageWidth = 200,
            imageHeight = 100
        )
        assertEquals(0.5, mapped!!.first, 0.0001)
        assertEquals(0.5, mapped.second, 0.0001)
    }

    @Test
    fun ignoresLetterboxTouches() {
        val mapped = ScreenPointerMapper.mapFit(
            touchX = 10f,
            touchY = 50f,
            viewWidth = 200f,
            viewHeight = 100f,
            imageWidth = 50,
            imageHeight = 100
        )
        assertNull(mapped)
    }

    @Test
    fun unzoomedTouchStaysInPlace() {
        val mapped = ScreenPointerMapper.unapplyViewerTransform(
            touchX = 40f,
            touchY = 20f,
            viewWidth = 200f,
            viewHeight = 100f,
            scale = 1f,
            translationX = 0f,
            translationY = 0f
        )
        assertEquals(40f, mapped.first, 0.0001f)
        assertEquals(20f, mapped.second, 0.0001f)
    }

    @Test
    fun zoomedTouchMapsBackTowardCenter() {
        val mapped = ScreenPointerMapper.unapplyViewerTransform(
            touchX = 150f,
            touchY = 50f,
            viewWidth = 200f,
            viewHeight = 100f,
            scale = 2f,
            translationX = 0f,
            translationY = 0f
        )
        assertEquals(125f, mapped.first, 0.0001f)
        assertEquals(50f, mapped.second, 0.0001f)
    }
}
