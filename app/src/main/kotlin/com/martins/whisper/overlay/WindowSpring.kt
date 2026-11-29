package com.martins.whisper.overlay

import android.view.Choreographer
import kotlin.math.sqrt

/** One frame callback at a time; the real one is vsync driven, tests drive it by hand. */
interface FrameScheduler {
    fun request(callback: (frameTimeNanos: Long) -> Unit)
}

class ChoreographerFrames : FrameScheduler {
    override fun request(callback: (frameTimeNanos: Long) -> Unit) {
        Choreographer.getInstance().postFrameCallback { callback(it) }
    }
}

/** Spring parameters (unit mass): the M3 expressive spatial roles plus the drag-specific captures. */
object OverlayMotionSpecs {
    data class Spec(val damping: Float, val stiffness: Float)

    /** MotionScheme.expressive().defaultSpatialSpec equivalent: used for fling + edge snap. */
    val Fling = Spec(0.8f, 380f)
    /** Snappy pull into the X target. */
    val Capture = Spec(0.55f, 700f)
    /** Peel off the target back to the finger. */
    val Peel = Spec(0.8f, 800f)
    /** Out of the sliver back to the saved spot. */
    val Restore = Spec(0.65f, 450f)
}

/**
 * Springs the overlay WINDOW position (the window itself moves, so this cannot live in Compose). Frames are
 * requested only while a spring is unsettled, so a parked bubble costs nothing.
 */
class WindowSpring(
    private val frames: FrameScheduler,
    private val apply: (x: Int, y: Int) -> Unit,
) {
    private var px = SpringValue(0f)
    private var py = SpringValue(0f)
    private var tx = 0f
    private var ty = 0f
    private var stiffness = OverlayMotionSpecs.Fling.stiffness
    private var damping = 0f
    private var lastNanos = 0L
    private var pending = false

    var running = false
        private set

    val x: Int get() = px.position.toInt()
    val y: Int get() = py.position.toInt()

    /** Park at exactly this position, stopping any spring. */
    fun jumpTo(x: Int, y: Int) {
        running = false
        px = SpringValue(x.toFloat())
        py = SpringValue(y.toFloat())
        tx = x.toFloat(); ty = y.toFloat()
        apply(x, y)
    }

    fun springTo(x: Int, y: Int, spec: OverlayMotionSpecs.Spec, vx: Float = 0f, vy: Float = 0f) {
        tx = x.toFloat(); ty = y.toFloat()
        stiffness = spec.stiffness
        damping = 2f * spec.damping * sqrt(spec.stiffness)
        px = SpringValue(px.position, vx)
        py = SpringValue(py.position, vy)
        running = true
        lastNanos = 0L
        schedule()
    }

    /** Move the target of a running spring without resetting velocity. */
    fun retarget(x: Int, y: Int) {
        tx = x.toFloat(); ty = y.toFloat()
        if (!running) springTo(x, y, OverlayMotionSpecs.Peel)
    }

    fun stop() { running = false }

    /** Set the live position without moving the target (position known from outside, e.g. window resize). */
    fun reset(x: Int, y: Int) {
        px = SpringValue(x.toFloat()); py = SpringValue(y.toFloat())
        tx = x.toFloat(); ty = y.toFloat()
    }

    private fun schedule() {
        if (pending) return
        pending = true
        frames.request { now ->
            pending = false
            if (running) onFrame(now)
        }
    }

    private fun onFrame(now: Long) {
        val dt = if (lastNanos == 0L) 0f else (now - lastNanos) / 1_000_000_000f
        lastNanos = now
        px = SpringSolver.step(px, tx, dt, stiffness, damping)
        py = SpringSolver.step(py, ty, dt, stiffness, damping)
        if (SpringSolver.settled(px, tx, 0.5f) && SpringSolver.settled(py, ty, 0.5f)) {
            running = false
            px = SpringValue(tx); py = SpringValue(ty)
            apply(tx.toInt(), ty.toInt())
            return
        }
        apply(px.position.toInt(), py.position.toInt())
        schedule()
    }
}
