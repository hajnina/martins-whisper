package com.martins.whisper.core.voice

import kotlin.math.exp
import kotlin.math.log10

/** Mic RMS (0..1 full scale) -> 0..1 loudness on a dBFS scale, so quiet speech still reads. */
object MicLevel {
    const val FLOOR_DB = -50f
    const val CEILING_DB = -15f

    fun fromRms(rms: Float): Float {
        if (!(rms > 0f)) return 0f
        val db = 20f * log10(rms)
        return ((db - FLOOR_DB) / (CEILING_DB - FLOOR_DB)).coerceIn(0f, 1f)
    }
}

/** One-pole follower: fast attack, slower release, frame-rate independent. Snaps to 0 when tiny. */
class LevelFollower(private val attackS: Float = ATTACK_S, private val releaseS: Float = RELEASE_S) {
    var value = 0f
        private set

    fun update(target: Float, dtSeconds: Float): Float {
        val t = target.coerceIn(0f, 1f)
        val tau = if (t > value) attackS else releaseS
        value += (t - value) * (1f - exp(-dtSeconds.coerceAtLeast(0f) / tau))
        if (t == 0f && value < 1e-3f) value = 0f
        return value
    }

    companion object {
        const val ATTACK_S = 0.04f
        const val RELEASE_S = 0.25f
    }
}
