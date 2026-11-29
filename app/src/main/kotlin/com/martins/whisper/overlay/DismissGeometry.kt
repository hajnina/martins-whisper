package com.martins.whisper.overlay

import kotlin.math.hypot

/**
 * Pure drag-to-dismiss geometry (overlay.md section 4), all in px; [px] converts dp. The X target sits at
 * ([targetX], [targetY]). Reveal and capture both have hysteresis so the zone does not flicker.
 */
class DismissZone(
    private val px: (Float) -> Float,
    private val screenHeight: Float,
    val targetX: Float,
    val targetY: Float,
) {
    var revealed = false
        private set
    var captured = false
        private set

    sealed interface Change {
        data object Revealed : Change
        data object Hidden : Change
        data object Captured : Change
        data object Released : Change
    }

    /** Feed the bubble CENTRE, the finger travel since DOWN and vertical velocity (px/s). Returns edge-triggered changes. */
    fun update(cx: Float, cy: Float, travelPx: Float, vyPxPerS: Float): List<Change> {
        val out = ArrayList<Change>(2)
        if (!revealed) {
            val low = cy > screenHeight * REVEAL_FRACTION
            val falling = vyPxPerS > px(REVEAL_VY_DP)
            if (travelPx >= px(REVEAL_TRAVEL_DP) && (low || falling)) {
                revealed = true
                out += Change.Revealed
            }
        } else if (cy < screenHeight * HIDE_FRACTION && !captured) {
            revealed = false
            out += Change.Hidden
        }
        if (revealed) {
            val d = distance(cx, cy)
            if (!captured && d <= px(CAPTURE_DP)) {
                captured = true
                out += Change.Captured
            } else if (captured && d > px(RELEASE_DP)) {
                captured = false
                out += Change.Released
            }
        }
        return out
    }

    fun distance(cx: Float, cy: Float): Float = hypot(cx - targetX, cy - targetY)

    /** 1.0 at >= 160 dp, 1.35 when captured, linear between. */
    fun targetScale(cx: Float, cy: Float): Float {
        if (captured) return MAX_SCALE
        val d = distance(cx, cy)
        val far = px(SCALE_START_DP)
        val near = px(CAPTURE_DP)
        if (d >= far) return 1f
        if (d <= near) return MAX_SCALE
        return 1f + (MAX_SCALE - 1f) * (far - d) / (far - near)
    }

    /** Only a visible, captured target can dismiss; a stray fling at the bottom edge cannot. */
    fun dismissesOnRelease(): Boolean = revealed && captured

    companion object {
        const val REVEAL_TRAVEL_DP = 24f
        const val REVEAL_FRACTION = 0.55f
        const val HIDE_FRACTION = 0.45f
        const val REVEAL_VY_DP = 300f
        const val CAPTURE_DP = 96f
        const val RELEASE_DP = 120f
        const val SCALE_START_DP = 160f
        const val MAX_SCALE = 1.35f
    }
}
