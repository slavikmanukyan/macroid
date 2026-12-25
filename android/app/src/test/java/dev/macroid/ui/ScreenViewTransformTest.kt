package dev.macroid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenViewTransformTest {
    @Test
    fun scaleStaysBetweenFitAndMaximum() {
        assertEquals(2f, ScreenViewTransform.nextScale(1f, 2f), 0.001f)
        assertEquals(ScreenViewTransform.MAX_SCALE, ScreenViewTransform.nextScale(5f, 4f), 0.001f)
        assertEquals(ScreenViewTransform.MIN_SCALE, ScreenViewTransform.nextScale(1.2f, 0.1f), 0.001f)
    }

    @Test
    fun frameIsFittedIntoTheView() {
        assertEquals(400f to 250f, ScreenViewTransform.fitSize(400f, 800f, 1600, 1000))
        assertEquals(640f to 400f, ScreenViewTransform.fitSize(900f, 400f, 1600, 1000))
        assertEquals(0f to 0f, ScreenViewTransform.fitSize(400f, 800f, 0, 0))
    }

    @Test
    fun controlZoomsInOnPortraitButNotLandscape() {
        assertEquals(1.984f, ScreenViewTransform.controlScale(fitHeight = 250f, viewHeight = 800f), 0.001f)
        assertEquals(1f, ScreenViewTransform.controlScale(fitHeight = 400f, viewHeight = 400f), 0.001f)
        assertEquals(1f, ScreenViewTransform.controlScale(fitHeight = 0f, viewHeight = 400f), 0.001f)
    }

    @Test
    fun panStopsAtTheFrameEdge() {
        assertEquals(50f, ScreenViewTransform.clampOffset(80f, drawn = 200f, view = 100f), 0.001f)
        assertEquals(-50f, ScreenViewTransform.clampOffset(-80f, drawn = 200f, view = 100f), 0.001f)
        assertEquals("a letterboxed axis stays centered", 0f, ScreenViewTransform.clampOffset(30f, 60f, 100f), 0.001f)
        assertEquals(-70f, ScreenViewTransform.clampOffset(-80f, 200f, 100f, insetEnd = 20f), 0.001f)
    }

    @Test
    fun zoomKeepsThePointUnderTheFingers() {
        val before = ScreenViewTransform.toView(0.75f, offset = 10f, drawn = 100f, view = 100f)
        val offset = ScreenViewTransform.zoomOffset(10f, focus = before - 50f, ratio = 2f)
        assertEquals(before, ScreenViewTransform.toView(0.75f, offset, drawn = 200f, view = 100f), 0.001f)
    }

    @Test
    fun viewFollowsThePointerOnlyNearAnEdge() {
        fun follow(point: Float) =
            ScreenViewTransform.follow(0f, point, drawn = 400f, view = 200f, insetStart = 40f, insetEnd = 40f)
        assertEquals(0f, follow(0.5f), 0.001f)
        assertEquals(0f, follow(0.6f), 0.001f)
        assertEquals(-60f, follow(0.8f), 0.001f)
        assertEquals("shows past the frame edge to stay clear", -140f, follow(1f), 0.001f)
    }

    @Test
    fun pointerCanBeLiftedAboveTheControls() {
        val offset = ScreenViewTransform.follow(
            0f, point = 1f, drawn = 200f, view = 200f, insetStart = 0f, insetEnd = 60f
        )
        assertEquals(140f, ScreenViewTransform.toView(1f, offset, 200f, 200f), 0.001f)
    }
}
