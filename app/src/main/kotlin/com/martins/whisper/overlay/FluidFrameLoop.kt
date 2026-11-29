package com.martins.whisper.overlay

import com.martins.whisper.core.fluid.FluidRing

/**
 * The water's frame loop, with the frame clock injected so it is testable. It requests a frame ONLY while
 * something is moving: [driving] (recording / spinning) or the ring is awake. When both are false the loop
 * returns, so an idle bubble produces zero frames and zero physics steps (D10 amendment 4).
 * Compose side: `LaunchedEffect(wake) { loop.run { withFrameNanos { it } } }`.
 */
class FluidFrameLoop(
    private val ring: FluidRing,
    private val driving: () -> Boolean,
    private val recording: () -> Boolean,
    private val micLevel: () -> Float,
    private val onFrame: (dtSeconds: Float) -> Unit,
) {
    /** Frames requested over the life of this loop, for tests. */
    var framesRequested = 0
        private set

    suspend fun run(nextFrameNanos: suspend () -> Long) {
        var last = 0L
        while (driving() || ring.isAwake) {
            val now = nextFrameNanos()
            framesRequested++
            val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            if (recording()) ring.drive(0f, micLevel(), 0f)
            ring.step(dt)
            onFrame(dt)
        }
    }
}
