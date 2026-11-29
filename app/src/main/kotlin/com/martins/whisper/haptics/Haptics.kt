package com.martins.whisper.haptics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/** Every haptic moment in the app. Call sites name the moment; [Patterns] owns the feel. */
enum class HapticEvent {
    PRESS, RECORD_START, RECORD_STOP, SUCCESS, NOTHING_HEARD, ERROR,
    DRAG_START, MAGNET_ENTER, MAGNET_LEAVE, DISMISSED, RESTORED, EDGE_SNAP,
    TOGGLE_ON, TOGGLE_OFF, BUTTON,
}

/** The only thing call sites depend on. Fake it in tests with RecordingHaptics. */
interface Haptics {
    fun play(e: HapticEvent)
}

object NoHaptics : Haptics {
    override fun play(e: HapticEvent) = Unit
}

/** One primitive of a composition: [id] is a VibrationEffect.Composition.PRIMITIVE_*, [delayMs] is the gap before it. */
data class Prim(val id: Int, val scale: Float, val delayMs: Int)

/** Pure data describing one event on every capability tier. */
class Pattern(
    val prims: List<Prim>,
    val predefined: Int,
    val timings: LongArray,
    val amps: IntArray,
    val oneShotMs: Long,
    val oneShotAmp: Int,
) {
    val compositionMs: Int get() = prims.sumOf { it.delayMs } + prims.size * 20
}

/** What the hardware can do; the real one wraps a [Vibrator]. */
interface HapticDevice {
    fun hasVibrator(): Boolean
    fun hasAmplitudeControl(): Boolean
    fun areAllPrimitivesSupported(ids: IntArray): Boolean
    fun vibrate(effect: VibrationEffect, touchAttributes: Boolean)
}

enum class Tier { COMPOSITION, WAVEFORM, PREDEFINED, ONE_SHOT }

object Patterns {
    private const val P_CLICK = VibrationEffect.Composition.PRIMITIVE_CLICK
    private const val P_THUD = VibrationEffect.Composition.PRIMITIVE_THUD
    private const val P_QUICK_RISE = VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
    private const val P_SLOW_RISE = VibrationEffect.Composition.PRIMITIVE_SLOW_RISE
    private const val P_QUICK_FALL = VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
    private const val P_TICK = VibrationEffect.Composition.PRIMITIVE_TICK
    private const val P_LOW_TICK = VibrationEffect.Composition.PRIMITIVE_LOW_TICK

    private const val E_CLICK = VibrationEffect.EFFECT_CLICK
    private const val E_DOUBLE_CLICK = VibrationEffect.EFFECT_DOUBLE_CLICK
    private const val E_TICK = VibrationEffect.EFFECT_TICK
    private const val E_HEAVY_CLICK = VibrationEffect.EFFECT_HEAVY_CLICK

    private fun p(prims: List<Prim>, effect: Int, t: LongArray, a: IntArray, ms: Long, amp: Int) =
        Pattern(prims, effect, t, a, ms, amp)

    fun forEvent(e: HapticEvent): Pattern = when (e) {
        HapticEvent.PRESS -> p(listOf(Prim(P_TICK, 0.5f, 0)), E_TICK, longArrayOf(0, 12), intArrayOf(0, 80), 12, 80)
        HapticEvent.RECORD_START -> p(
            listOf(Prim(P_CLICK, 0.7f, 0), Prim(P_CLICK, 1.0f, 60)),
            E_DOUBLE_CLICK, longArrayOf(0, 18, 50, 24), intArrayOf(0, 120, 0, 220), 30, 200,
        )
        HapticEvent.RECORD_STOP -> p(
            listOf(Prim(P_CLICK, 1.0f, 0), Prim(P_CLICK, 0.6f, 60)),
            E_DOUBLE_CLICK, longArrayOf(0, 24, 50, 18), intArrayOf(0, 220, 0, 120), 30, 160,
        )
        HapticEvent.SUCCESS -> p(
            listOf(Prim(P_LOW_TICK, 0.4f, 0), Prim(P_TICK, 0.7f, 45), Prim(P_CLICK, 1.0f, 45)),
            E_HEAVY_CLICK, longArrayOf(0, 10, 45, 10, 45, 28), intArrayOf(0, 60, 0, 110, 0, 230), 35, 200,
        )
        HapticEvent.NOTHING_HEARD -> p(
            listOf(Prim(P_LOW_TICK, 0.5f, 0), Prim(P_LOW_TICK, 0.3f, 140)),
            E_TICK, longArrayOf(0, 14, 140, 10), intArrayOf(0, 90, 0, 60), 15, 90,
        )
        HapticEvent.ERROR -> p(
            listOf(Prim(P_THUD, 1.0f, 0), Prim(P_THUD, 1.0f, 70), Prim(P_THUD, 0.7f, 70)),
            E_HEAVY_CLICK, longArrayOf(0, 35, 70, 35, 70, 25), intArrayOf(0, 255, 0, 255, 0, 180), 90, 255,
        )
        HapticEvent.DRAG_START -> p(
            listOf(Prim(P_QUICK_RISE, 0.5f, 0), Prim(P_CLICK, 0.4f, 10)),
            E_CLICK, longArrayOf(0, 15, 10, 10), intArrayOf(0, 90, 0, 140), 20, 120,
        )
        HapticEvent.MAGNET_ENTER -> p(listOf(Prim(P_CLICK, 0.9f, 0)), E_CLICK, longArrayOf(0, 22), intArrayOf(0, 200), 25, 180)
        HapticEvent.MAGNET_LEAVE -> p(listOf(Prim(P_LOW_TICK, 0.4f, 0)), E_TICK, longArrayOf(0, 10), intArrayOf(0, 70), 10, 70)
        HapticEvent.DISMISSED -> p(
            listOf(Prim(P_QUICK_FALL, 0.6f, 0), Prim(P_THUD, 1.0f, 20)),
            E_HEAVY_CLICK, longArrayOf(0, 20, 20, 45), intArrayOf(0, 120, 0, 255), 50, 255,
        )
        HapticEvent.RESTORED -> p(
            listOf(Prim(P_SLOW_RISE, 0.5f, 0), Prim(P_CLICK, 0.8f, 30)),
            E_CLICK, longArrayOf(0, 40, 30, 20), intArrayOf(0, 60, 0, 200), 25, 150,
        )
        HapticEvent.EDGE_SNAP -> p(
            listOf(Prim(P_CLICK, 0.6f, 0), Prim(P_LOW_TICK, 0.3f, 35)),
            E_TICK, longArrayOf(0, 16, 35, 8), intArrayOf(0, 150, 0, 60), 18, 130,
        )
        HapticEvent.TOGGLE_ON -> p(listOf(Prim(P_TICK, 0.6f, 0)), E_TICK, longArrayOf(0, 12), intArrayOf(0, 100), 12, 90)
        HapticEvent.TOGGLE_OFF -> p(listOf(Prim(P_LOW_TICK, 0.4f, 0)), E_TICK, longArrayOf(0, 12), intArrayOf(0, 60), 12, 90)
        HapticEvent.BUTTON -> p(listOf(Prim(P_TICK, 0.5f, 0)), E_TICK, longArrayOf(0, 10), intArrayOf(0, 80), 10, 80)
    }

    /** Capability ladder: composition, then waveform (needs amplitude control), then predefined, then one-shot. */
    fun tierFor(pattern: Pattern, device: HapticDevice, sdk: Int): Tier = when {
        sdk >= Build.VERSION_CODES.R && device.areAllPrimitivesSupported(pattern.prims.map { it.id }.toIntArray()) -> Tier.COMPOSITION
        device.hasAmplitudeControl() -> Tier.WAVEFORM
        else -> Tier.PREDEFINED
    }

    fun effectFor(pattern: Pattern, tier: Tier): VibrationEffect = when (tier) {
        Tier.COMPOSITION -> {
            val c = VibrationEffect.startComposition()
            pattern.prims.forEach { c.addPrimitive(it.id, it.scale, it.delayMs) }
            c.compose()
        }
        Tier.WAVEFORM -> VibrationEffect.createWaveform(pattern.timings, pattern.amps, -1)
        Tier.PREDEFINED -> VibrationEffect.createPredefined(pattern.predefined)
        Tier.ONE_SHOT -> VibrationEffect.createOneShot(pattern.oneShotMs, pattern.oneShotAmp)
    }
}

class VibratorHaptics(
    private val device: HapticDevice,
    private val enabled: () -> Boolean,
    private val systemTouchFeedback: () -> Boolean,
    private val sdk: Int = Build.VERSION.SDK_INT,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : Haptics {
    private val last = HashMap<HapticEvent, Long>()

    override fun play(e: HapticEvent) {
        if (!enabled() || !systemTouchFeedback() || !device.hasVibrator()) return
        val now = clock()
        val prev = last[e]
        if (prev != null && now - prev < MIN_GAP_MS) return
        last[e] = now
        val pattern = Patterns.forEvent(e)
        val tier = Patterns.tierFor(pattern, device, sdk)
        val touch = sdk >= Build.VERSION_CODES.TIRAMISU
        runCatching { device.vibrate(Patterns.effectFor(pattern, tier), touch) }
            .onFailure { runCatching { device.vibrate(Patterns.effectFor(pattern, Tier.ONE_SHOT), touch) } }
    }

    companion object {
        const val MIN_GAP_MS = 40L

        fun from(ctx: Context, enabled: () -> Boolean): VibratorHaptics {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.getSystemService(VibratorManager::class.java).defaultVibrator
            } else {
                @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
            }
            val system = {
                Settings.System.getInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 1
            }
            return VibratorHaptics(VibratorDevice(vibrator), enabled, system)
        }
    }
}

internal class VibratorDevice(private val v: Vibrator) : HapticDevice {
    override fun hasVibrator() = v.hasVibrator()
    override fun hasAmplitudeControl() = v.hasAmplitudeControl()
    override fun areAllPrimitivesSupported(ids: IntArray) =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && v.areAllPrimitivesSupported(*ids)

    override fun vibrate(effect: VibrationEffect, touchAttributes: Boolean) {
        if (touchAttributes && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            v.vibrate(effect)
        }
    }
}
