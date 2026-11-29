package com.martins.whisper.overlay

import kotlin.math.abs

/**
 * Pure touch state machine for the bubble. Only a TAP (up within [tapMaxMs], never moved past [slopPx])
 * presses (idle) or releases (latched: loading/recording). A drag past the slop only moves the bubble: it
 * never starts the mic and never stops a running recording. Coordinates are raw screen pixels.
 */
class BubbleGestureMachine(
    private val slopPx: Float,
    private val sink: Sink,
    private val tapMaxMs: Long = TAP_MAX_MS,
) {

    interface Sink {
        fun touchDown(rawX: Float, rawY: Float, latched: Boolean) = Unit
        fun press() = Unit
        fun release() = Unit
        fun dragStart() = Unit
        fun drag(dx: Float, dy: Float, rawX: Float, rawY: Float) = Unit
        fun dragEnd(vxPxPerS: Float, vyPxPerS: Float) = Unit
        fun dragCancel() = Unit
    }

    private enum class Phase { Idle, Down, Dragging }

    private var phase = Phase.Idle
    private var downX = 0f
    private var downY = 0f
    private var downMs = 0L
    private var latched = false

    val isTracking: Boolean get() = phase != Phase.Idle
    val isDragging: Boolean get() = phase == Phase.Dragging

    fun down(rawX: Float, rawY: Float, latched: Boolean, timeMs: Long = 0L) {
        phase = Phase.Down
        downX = rawX
        downY = rawY
        downMs = timeMs
        this.latched = latched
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

    fun up(vxPxPerS: Float, vyPxPerS: Float, timeMs: Long = 0L) {
        when (phase) {
            Phase.Idle -> return
            Phase.Dragging -> sink.dragEnd(vxPxPerS, vyPxPerS)
            Phase.Down -> if (timeMs - downMs <= tapMaxMs) { if (latched) sink.release() else sink.press() }
        }
        reset()
    }

    fun cancel() {
        if (phase == Phase.Dragging) sink.dragCancel()
        reset()
    }

    private fun reset() {
        phase = Phase.Idle
        latched = false
    }

    companion object {
        /** A still press held longer than this is not a tap and does nothing. */
        const val TAP_MAX_MS = 600L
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
