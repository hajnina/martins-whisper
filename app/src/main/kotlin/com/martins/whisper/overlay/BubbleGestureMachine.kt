package com.martins.whisper.overlay

import kotlin.math.abs

/**
 * Pure touch state machine for the bubble. Tap commits on UP, hold-to-record starts only after the hold
 * timer fires with the finger still down and not moved, and a drag past the slop never starts the mic.
 * Coordinates are raw screen pixels (stable while the window moves).
 */
class BubbleGestureMachine(
    private val slopPx: Float,
    private val sink: Sink,
) {

    interface Sink {
        fun touchDown(rawX: Float, rawY: Float, latched: Boolean) = Unit
        fun press() = Unit
        fun release() = Unit
        /** The press that was started by a hold is abandoned (touch cancelled, system took the gesture). */
        fun abandonPress() = Unit
        fun dragStart() = Unit
        fun drag(dx: Float, dy: Float, rawX: Float, rawY: Float) = Unit
        fun dragEnd(vxPxPerS: Float, vyPxPerS: Float) = Unit
        fun dragCancel() = Unit
    }

    private enum class Phase { Idle, Down, Dragging }

    private var phase = Phase.Idle
    private var downX = 0f
    private var downY = 0f
    private var latched = false
    private var holdStarted = false

    val isTracking: Boolean get() = phase != Phase.Idle
    val isDragging: Boolean get() = phase == Phase.Dragging

    fun down(rawX: Float, rawY: Float, latched: Boolean) {
        phase = Phase.Down
        downX = rawX
        downY = rawY
        this.latched = latched
        holdStarted = false
        sink.touchDown(rawX, rawY, latched)
    }

    fun move(rawX: Float, rawY: Float) {
        if (phase == Phase.Idle) return
        val dx = rawX - downX
        val dy = rawY - downY
        if (phase == Phase.Down && (abs(dx) > slopPx || abs(dy) > slopPx)) {
            phase = Phase.Dragging
            sink.dragStart()
        }
        if (phase == Phase.Dragging) sink.drag(dx, dy, rawX, rawY)
    }

    /** The hold timer fired: still down, never moved, nothing latched. */
    fun holdElapsed() {
        if (phase != Phase.Down || latched || holdStarted) return
        holdStarted = true
        sink.press()
    }

    fun up(vxPxPerS: Float, vyPxPerS: Float) {
        when (phase) {
            Phase.Idle -> return
            Phase.Dragging -> sink.dragEnd(vxPxPerS, vyPxPerS)
            Phase.Down -> if (holdStarted || latched) sink.release() else sink.press()
        }
        reset()
    }

    fun cancel() {
        when (phase) {
            Phase.Idle -> return
            Phase.Dragging -> sink.dragCancel()
            Phase.Down -> if (holdStarted) sink.abandonPress()
        }
        reset()
    }

    private fun reset() {
        phase = Phase.Idle
        holdStarted = false
        latched = false
    }
}

/** Velocity from raw pointer samples over the last [WINDOW_MS]; the window moves, so view coordinates would lie. */
class RawVelocityTracker {
    private val t = LongArray(CAP)
    private val x = FloatArray(CAP)
    private val y = FloatArray(CAP)
    private var n = 0
    private var head = 0

    fun reset() { n = 0; head = 0 }

    fun add(timeMs: Long, rawX: Float, rawY: Float) {
        t[head] = timeMs; x[head] = rawX; y[head] = rawY
        head = (head + 1) % CAP
        if (n < CAP) n++
    }

    /** px/s (x, y), zero with fewer than two samples inside the window. */
    fun velocity(): Pair<Float, Float> {
        if (n < 2) return 0f to 0f
        val last = (head - 1 + CAP) % CAP
        val tLast = t[last]
        var oldest = last
        for (k in 1 until n) {
            val i = (last - k + CAP) % CAP
            if (tLast - t[i] > WINDOW_MS) break
            oldest = i
        }
        val dt = (tLast - t[oldest]) / 1000f
        if (dt <= 0f) return 0f to 0f
        return (x[last] - x[oldest]) / dt to (y[last] - y[oldest]) / dt
    }

    private companion object {
        const val CAP = 12
        const val WINDOW_MS = 100L
    }
}
