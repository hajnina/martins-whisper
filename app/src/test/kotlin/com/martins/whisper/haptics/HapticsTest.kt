package com.martins.whisper.haptics

import android.os.VibrationEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class HapticsTest {

    private class FakeDevice(
        var vibrator: Boolean = true,
        var amplitude: Boolean = true,
        var primitives: Boolean = true,
    ) : HapticDevice {
        val played = mutableListOf<VibrationEffect>()
        var throwOnce = false
        override fun hasVibrator() = vibrator
        override fun hasAmplitudeControl() = amplitude
        override fun areAllPrimitivesSupported(ids: IntArray) = primitives
        override fun vibrate(effect: VibrationEffect, touchAttributes: Boolean) {
            if (throwOnce) { throwOnce = false; throw IllegalArgumentException("bad effect") }
            played += effect
        }
    }

    private var now = 1_000L
    private fun haptics(d: FakeDevice, enabled: Boolean = true, system: Boolean = true, sdk: Int = 34) =
        VibratorHaptics(d, { enabled }, { system }, sdk, { now })

    @Test
    fun `every event has a well formed pattern`() {
        for (e in HapticEvent.entries) {
            val p = Patterns.forEvent(e)
            assertTrue("$e prims", p.prims.isNotEmpty())
            assertTrue("$e scales", p.prims.all { it.scale in 0f..1f })
            assertEquals("$e timings/amps", p.timings.size, p.amps.size)
            assertTrue("$e under 400 ms", p.compositionMs < 400)
            assertTrue("$e one-shot short", p.oneShotMs <= 100)
        }
    }

    @Test
    fun `tier ladder prefers composition then waveform then predefined`() {
        val p = Patterns.forEvent(HapticEvent.SUCCESS)
        assertEquals(Tier.COMPOSITION, Patterns.tierFor(p, FakeDevice(), 34))
        assertEquals(Tier.WAVEFORM, Patterns.tierFor(p, FakeDevice(primitives = false), 34))
        assertEquals(Tier.WAVEFORM, Patterns.tierFor(p, FakeDevice(), 29))
        assertEquals(Tier.PREDEFINED, Patterns.tierFor(p, FakeDevice(amplitude = false, primitives = false), 34))
    }

    @Test
    fun `play vibrates once and honours both enable switches`() {
        val d = FakeDevice()
        haptics(d).play(HapticEvent.ERROR)
        assertEquals(1, d.played.size)
        haptics(d, enabled = false).play(HapticEvent.SUCCESS)
        haptics(d, system = false).play(HapticEvent.SUCCESS)
        haptics(FakeDevice(vibrator = false)).play(HapticEvent.SUCCESS)
        assertEquals(1, d.played.size)
    }

    @Test
    fun `same event inside 40 ms is debounced, other events and later repeats play`() {
        val d = FakeDevice()
        val h = haptics(d)
        h.play(HapticEvent.EDGE_SNAP)
        now += 10
        h.play(HapticEvent.EDGE_SNAP)
        h.play(HapticEvent.BUTTON)
        assertEquals(2, d.played.size)
        now += VibratorHaptics.MIN_GAP_MS
        h.play(HapticEvent.EDGE_SNAP)
        assertEquals(3, d.played.size)
    }

    @Test
    fun `a rejected effect falls back to a one-shot`() {
        val d = FakeDevice().apply { throwOnce = true }
        haptics(d).play(HapticEvent.ERROR)
        assertEquals(1, d.played.size)
    }

    @Test
    fun `recording double keeps event order`() {
        val r = RecordingHaptics()
        r.play(HapticEvent.PRESS); r.play(HapticEvent.RECORD_START)
        assertEquals(listOf(HapticEvent.PRESS, HapticEvent.RECORD_START), r.events)
    }
}
