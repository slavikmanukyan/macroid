package dev.macroid.ui.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import kotlin.math.abs

internal interface TrackpadListener {
    fun onMove(delta: Offset, elapsedMs: Long)
    fun onMoveEnd()
    fun onTap(uptimeMs: Long)

    /** The finger has rested long enough: lifting now is a right click, sliding is a drag. */
    fun onHold()
    fun onRightClick()
    fun onDragStart()
    fun onDragEnd()
    fun onScroll(pan: Offset)
    fun onZoom(centroid: Offset, factor: Float)
    fun onGestureEnd()
}

private enum class Touch { UNDECIDED, MOVE, HELD, DRAG, TWO_FINGERS, SCROLL, ZOOM }

/**
 * The whole surface is a trackpad. Each gesture settles on one meaning and keeps it until every
 * finger is up, so a scroll never turns into a zoom and a lifted finger never turns into a click.
 */
internal suspend fun PointerInputScope.detectTrackpadGestures(listener: TrackpadListener) {
    val slop = viewConfiguration.touchSlop
    val holdMs = viewConfiguration.longPressTimeoutMillis
    awaitEachGesture {
        val down = awaitFirstDown()
        var touch = Touch.UNDECIDED
        var travelled = Offset.Zero
        var spread = 1f
        var nowMs = down.uptimeMillis
        try {
            while (true) {
                val event = if (touch == Touch.UNDECIDED) {
                    val remaining = (down.uptimeMillis + holdMs - nowMs).coerceAtLeast(1L)
                    withTimeoutOrNull(remaining) { awaitPointerEvent() }
                } else {
                    awaitPointerEvent()
                }
                if (event == null) {
                    touch = Touch.HELD
                    travelled = Offset.Zero
                    listener.onHold()
                    continue
                }
                nowMs = event.changes.first().uptimeMillis
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    when (touch) {
                        Touch.UNDECIDED -> listener.onTap(nowMs)
                        Touch.HELD, Touch.TWO_FINGERS -> listener.onRightClick()
                        Touch.MOVE -> listener.onMoveEnd()
                        else -> Unit
                    }
                    event.changes.forEach { it.consume() }
                    break
                }
                if (pressed.size > 1 && touch != Touch.HELD && touch != Touch.DRAG) {
                    if (touch == Touch.UNDECIDED || touch == Touch.MOVE) {
                        // A finger that already moved the pointer is not part of a two-finger tap.
                        if (touch == Touch.MOVE) listener.onMoveEnd()
                        touch = Touch.TWO_FINGERS
                        travelled = Offset.Zero
                    }
                    val pan = event.calculatePan()
                    val zoom = event.calculateZoom()
                    if (touch == Touch.TWO_FINGERS) {
                        travelled += pan
                        spread *= zoom
                        val spreadBy = abs(1f - spread) * event.calculateCentroidSize(useCurrent = false)
                        if (spreadBy > slop) {
                            touch = Touch.ZOOM
                        } else if (travelled.getDistance() > slop) {
                            touch = Touch.SCROLL
                        }
                    }
                    if (touch == Touch.SCROLL) listener.onScroll(pan)
                    if (touch == Touch.ZOOM) listener.onZoom(event.calculateCentroid(useCurrent = false), zoom)
                } else {
                    val change = pressed.firstOrNull { it.id == down.id }
                    if (change != null) {
                        val delta = change.position - change.previousPosition
                        val elapsed = change.uptimeMillis - change.previousUptimeMillis
                        if (touch == Touch.UNDECIDED || touch == Touch.HELD) {
                            travelled += delta
                            if (travelled.getDistance() > slop) {
                                if (touch == Touch.HELD) {
                                    touch = Touch.DRAG
                                    listener.onDragStart()
                                } else {
                                    touch = Touch.MOVE
                                }
                            }
                        }
                        if (touch == Touch.MOVE || touch == Touch.DRAG) listener.onMove(delta, elapsed)
                    }
                }
                event.changes.forEach { it.consume() }
            }
        } finally {
            // Also runs when control stops mid-drag, so the Mac never keeps a button held.
            if (touch == Touch.DRAG) listener.onDragEnd()
            listener.onGestureEnd()
        }
    }
}
