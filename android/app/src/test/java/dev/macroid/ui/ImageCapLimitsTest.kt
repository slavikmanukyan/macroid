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
        assertFalse(ImageCapLimits.canDecreaseBytes(ImageCapLimits.MIN_BYTES))
        assertTrue(ImageCapLimits.canIncreaseBytes(ImageCapLimits.MIN_BYTES))
        assertTrue(ImageCapLimits.canDecreaseBytes(ImageCapLimits.MAX_BYTES))
        assertFalse(ImageCapLimits.canIncreaseBytes(ImageCapLimits.MAX_BYTES))
        assertTrue(ImageCapLimits.canDecreaseBytes(ImageCapLimits.MAX_BYTES - ImageCapLimits.BYTE_STEP))
        assertTrue(ImageCapLimits.canIncreaseBytes(ImageCapLimits.MIN_BYTES + ImageCapLimits.BYTE_STEP))

        assertFalse(ImageCapLimits.canDecreaseDimension(ImageCapLimits.MIN_DIMENSION))
        assertTrue(ImageCapLimits.canIncreaseDimension(ImageCapLimits.MIN_DIMENSION))
        assertTrue(ImageCapLimits.canDecreaseDimension(ImageCapLimits.MAX_DIMENSION))
        assertFalse(ImageCapLimits.canIncreaseDimension(ImageCapLimits.MAX_DIMENSION))
        assertTrue(
            ImageCapLimits.canDecreaseDimension(
                ImageCapLimits.MAX_DIMENSION - ImageCapLimits.DIMENSION_STEP
            )
        )
        assertTrue(
            ImageCapLimits.canIncreaseDimension(
                ImageCapLimits.MIN_DIMENSION + ImageCapLimits.DIMENSION_STEP
            )
        )
    }
}
