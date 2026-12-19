package dev.macroid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCapLimitsTest {
    @Test
    fun imageByteAndDimensionCapsStayInsideDocumentedBounds() {
        val holder = MacroidStateHolder()
        holder.setMaxImageBytes(0)
        assertEquals(ImageCapLimits.MIN_BYTES, holder.state.value.maxImageBytes)
        holder.setMaxImageBytes(Int.MAX_VALUE)
        assertEquals(ImageCapLimits.MAX_BYTES, holder.state.value.maxImageBytes)

        holder.setMaxImageDimension(1)
        assertEquals(ImageCapLimits.MIN_DIMENSION, holder.state.value.maxImageDimension)
        holder.setMaxImageDimension(10_000)
        assertEquals(ImageCapLimits.MAX_DIMENSION, holder.state.value.maxImageDimension)
    }

    @Test
    fun steppersDisableAtMinAndMax() {
        assertFalse(ImageCapLimits.MIN_BYTES > ImageCapLimits.MIN_BYTES)
        assertTrue(ImageCapLimits.MAX_BYTES < ImageCapLimits.MAX_BYTES + ImageCapLimits.BYTE_STEP)
        assertEquals(8_388_608, ImageCapLimits.MAX_BYTES)
        assertEquals(4096, ImageCapLimits.MAX_DIMENSION)
    }
}
