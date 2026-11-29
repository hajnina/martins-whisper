package com.martins.whisper.overlay

import com.martins.whisper.core.fluid.FluidRing
import com.martins.whisper.core.voice.LevelFollower

/**
 * The water's frame loop, with the frame clock injected so it is testable. It requests a frame ONLY while
 * something is moving: [driving] (recording / spinning) or the ring is awake. When both are false the loop
 * returns, so an idle bubble produces zero frames and zero physics steps (D10 amendment 4).
 * The mic level (already 0..1 dBFS-normalised) is smoothed per frame (fast attack, slower release) and
 * drives both the ripples (capped at [DRIVE_MAX] so loud speech stays liquid) and a whole-body swell
 * ([SWELL] of the radius), which is what makes quiet speech visible.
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

    private val level = LevelFollower()

    suspend fun run(nextFrameNanos: suspend () -> Long) {
        var last = 0L
        while (driving() || ring.isAwake || level.value > 0f) {
            val now = nextFrameNanos()
            framesRequested++
            val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            val live = recording()
            val l = level.update(if (live) micLevel() else 0f, dt)
            if (live) ring.drive(0f, l * DRIVE_MAX, 0f)
            ring.pressure = l * SWELL
            ring.step(dt)
            onFrame(dt)
        }
    }

    companion object {
        const val DRIVE_MAX = 0.85f
        const val SWELL = 0.07f
    }
}
