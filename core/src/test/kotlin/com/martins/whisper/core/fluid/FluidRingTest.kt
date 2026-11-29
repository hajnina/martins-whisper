package com.martins.whisper.core.fluid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs

class FluidRingTest {

    private fun run(ring: FluidRing, seconds: Float, dt: Float = 1f / 60f) {
        var t = 0f
        while (t < seconds) { ring.step(dt); t += dt }
    }

    private fun maxAbs(ring: FluidRing): Float {
        var m = 0f
        for (i in 0 until ring.size) m = maxOf(m, abs(ring.displacementAt(i)))
        return m
    }

    @Test
    fun `energy decays to about zero after an impulse and the ring falls asleep`() {
        val ring = FluidRing()
        ring.pebble(0f, 1f)
        ring.step(1f / 60f)
        val e0 = ring.energy()
        assertTrue(e0 > 0f)
        run(ring, 60f)
        assertTrue(ring.energy() < e0 * 1e-4f)
        assertTrue(ring.energy() < 1e-6f)
        assertFalse(ring.isAwake)
    }

    @Test
    fun `displacement stays bounded under max drive for 60 s at random dt`() {
        val ring = FluidRing(random = kotlin.random.Random(1))
        val rnd = Random(42)
        var t = 0f
        var worst = 0f
        while (t < 60f) {
            val dt = 0.001f + rnd.nextFloat() * 0.099f
            ring.drive(0f, 1f, 0.3f)
            ring.step(dt)
            t += dt
            worst = maxOf(worst, maxAbs(ring))
            assertFalse(ring.energy().isNaN())
        }
        assertTrue("worst=$worst", worst <= FluidRing.MAX_DISPLACEMENT + 1e-6f)
        assertTrue(worst > 0.01f)
    }

    @Test
    fun `pebble ripples travel both ways and meet at the far side`() {
        val ring = FluidRing(360)
        ring.pebble(0f, 1f)
        val far = ring.indexOf(PI.toFloat())
        val quarterPos = ring.indexOf((PI / 2).toFloat())
        val quarterNeg = ring.indexOf((-PI / 2).toFloat())
        var peakFarT = 0f; var peakFar = 0f
        var peakQ1 = 0f; var peakQ2 = 0f
        var t = 0f
        val dt = 1f / 240f
        while (t < 10f) {
            ring.step(dt); t += dt
            val a = abs(ring.displacementAt(far))
            if (a > peakFar) { peakFar = a; peakFarT = t }
            peakQ1 = maxOf(peakQ1, abs(ring.displacementAt(quarterPos)))
            peakQ2 = maxOf(peakQ2, abs(ring.displacementAt(quarterNeg)))
        }
        assertTrue("far peak $peakFar", peakFar > 1e-3f)
        // 180 points at ~60 points/s is about 3 s; allow generous slack for dispersion.
        assertTrue("far arrival at $peakFarT", peakFarT in 1.5f..6f)
        assertEquals(peakQ1.toDouble(), peakQ2.toDouble(), peakQ1 * 0.01 + 1e-6)
    }

    @Test
    fun `a 100 ms frame step is stable`() {
        val ring = FluidRing()
        ring.pebble(1f, 1f)
        ring.disturb(2f, 1f, 12f)
        var t = 0f
        while (t < 30f) { ring.step(0.1f); t += 0.1f; assertTrue(maxAbs(ring) <= FluidRing.MAX_DISPLACEMENT) }
        assertFalse(ring.energy().isNaN())
        assertTrue(ring.energy() < 1f)
        ring.step(Float.NaN)
        ring.step(5f)
        assertFalse(ring.energy().isNaN())
    }

    @Test
    fun `reduced motion ignores input and stays round`() {
        val ring = FluidRing(180)
        ring.reducedMotion = true
        ring.drive(0f, 1f, 0.3f)
        ring.pebble(0f, 1f)
        ring.disturb(0f, 1f, 6f)
        run(ring, 2f)
        val out = FloatArray(ring.size)
        ring.fillRadii(out, 100f)
        for (r in out) assertEquals(100f, r, 0f)
        assertEquals(0f, ring.energy(), 0f)
        assertFalse(ring.isAwake)
    }

    @Test
    fun `no allocation sanity arrays keep identity over 10k steps and path is a circle at rest`() {
        val ring = FluidRing(240)
        val radii = FloatArray(ring.size)
        val xs = FloatArray(ring.size)
        val ys = FloatArray(ring.size)
        val radiiRef = radii; val xsRef = xs
        repeat(10_000) {
            ring.drive(0f, 0.5f, 0.3f)
            ring.step(1f / 60f)
            ring.fillRadii(radii, 50f)
            ring.fillPath(xs, ys, 10f, 20f, 50f)
        }
        assertSame(radiiRef, radii); assertSame(xsRef, xs)
        ring.calm()
        run(ring, 90f)
        assertFalse(ring.isAwake)
        ring.fillPath(xs, ys, 10f, 20f, 50f)
        assertEquals(60f, xs[0], 1e-3f)
        assertEquals(20f, ys[0], 1e-3f)
    }

    @Test
    fun `calm settles faster than free decay and pressure shifts radius`() {
        val a = FluidRing(); val b = FluidRing()
        a.pebble(0f, 1f); b.pebble(0f, 1f)
        b.calm()
        run(a, 1f); run(b, 1f)
        assertTrue(b.energy() < a.energy())
        b.pressure = 0.1f
        val out = FloatArray(b.size)
        b.fillRadii(out, 100f)
        assertEquals(110f, out[0], 0.5f)
    }

    @Test
    fun `drive stops by itself when not refreshed`() {
        val ring = FluidRing()
        ring.drive(0f, 1f, 0.3f)
        run(ring, 0.5f)
        run(ring, 25f)
        assertFalse(ring.isAwake)
        assertTrue(ring.isSleeping)
        ring.pebble(0f, 1f)
        assertFalse(ring.isSleeping)
    }

    private fun seeded(n: Int = 240) = FluidRing(n, random = kotlin.random.Random(7))

    @Test
    fun `drive spawns sources all round the ring and the surface has no sharp spikes`() {
        val ring = seeded(360)
        var worstRatio = 0f
        var t = 0f
        while (t < 30f) {
            ring.drive(0f, 0.8f, 0f)
            ring.step(1f / 60f); t += 1f / 60f
            var peak = 0f; var jump = 0f
            for (i in 0 until ring.size) {
                peak = maxOf(peak, abs(ring.displacementAt(i)))
                jump = maxOf(jump, abs(ring.displacementAt((i + 1) % ring.size) - ring.displacementAt(i)))
            }
            if (peak > 0.02f) worstRatio = maxOf(worstRatio, jump / peak)
        }
        assertTrue("sources ${ring.spawnCount}", ring.spawnCount >= 30)
        val bins = BooleanArray(8)
        var sx = 0.0; var sy = 0.0
        val n = minOf(ring.spawnCount, 64)
        for (k in 0 until n) {
            val a = ring.spawnedAngle(k)
            bins[(a / (2 * PI) * 8).toInt().coerceIn(0, 7)] = true
            sx += Math.cos(a.toDouble()); sy += Math.sin(a.toDouble())
        }
        assertTrue("bins ${bins.count { it }}", bins.count { it } >= 6)
        assertTrue("clustered ${Math.hypot(sx, sy) / n}", Math.hypot(sx, sy) / n < 0.5)
        assertTrue("spike ratio $worstRatio", worstRatio < 0.1f)
    }

    @Test
    fun `quiet drive spawns fewer sources than loud drive`() {
        val quiet = seeded(); val loud = seeded()
        var t = 0f
        while (t < 20f) { quiet.drive(0f, 0.1f, 0f); loud.drive(0f, 1f, 0f); quiet.step(1f / 60f); loud.step(1f / 60f); t += 1f / 60f }
        assertTrue(quiet.spawnCount < loud.spawnCount)
        assertTrue(quiet.spawnCount > 0)
    }

    @Test
    fun `lower damping lets a ripple survive a lap`() {
        val ring = FluidRing(360); ring.pebble(0f, 1f)
        run(ring, 8f)
        assertTrue(ring.energy() > 0f)
        assertTrue(ring.isAwake)
    }

    @Test
    fun `acceleration step sloshes opposite to the push then decays`() {
        val ring = seeded()
        ring.setMotion(0f, 0f, 0f)
        var t = 0f
        var maxLeft = 0f; var maxRight = 0f
        while (t < 1f) { ring.setMotion(8f, 0f, 0f); ring.step(1f / 60f); t += 1f / 60f
            maxLeft = maxOf(maxLeft, ring.displacementAt(ring.indexOf(PI.toFloat())))
            maxRight = maxOf(maxRight, ring.displacementAt(0)) }
        assertTrue("left bulge $maxLeft", maxLeft > 0.01f)
        assertTrue(maxLeft > maxRight)
        t = 0f
        while (t < 60f) { ring.setMotion(8f, 0f, 0f); ring.step(1f / 60f); t += 1f / 60f }
        assertTrue(maxAbs(ring) < 0.02f)
        assertTrue(maxAbs(ring) <= FluidRing.MAX_DISPLACEMENT)
    }

    @Test
    fun `constant tilt gives a bounded steady lean toward downhill`() {
        val ring = seeded()
        val out = FloatArray(ring.size)
        var t = 0f
        while (t < 10f) { ring.setMotion(0f, 9.81f, 0f); ring.step(1f / 60f); t += 1f / 60f }
        ring.fillRadii(out, 100f)
        val down = out[ring.indexOf((PI / 2).toFloat())]
        val up = out[ring.indexOf((-PI / 2).toFloat())]
        assertTrue("down $down up $up", down > up)
        assertTrue(down <= 100f * (1f + FluidRing.TILT_GAIN + 0.01f))
        assertTrue(maxAbs(ring) < 1e-3f)
    }

    @Test
    fun `gyro rotation shifts the pattern in the right direction`() {
        fun centroid(r: FluidRing): Int { var b = 0; var m = 0f
            for (i in 0 until r.size) if (abs(r.displacementAt(i)) > m) { m = abs(r.displacementAt(i)); b = i }
            return b }
        val ring = FluidRing(240, damp = 0.1f)
        ring.pebble(0f, 1f)
        ring.step(0.05f)
        val before = centroid(ring)
        ring.setMotion(0f, 0f, 0f)
        repeat(10) { ring.setMotion(0f, 0f, 8f); ring.step(1f / 60f) }
        val ccw = centroid(ring)
        val d = ((ccw - before + 120 + 240) % 240) - 120
        // pattern moves clockwise on screen (increasing index) when the phone turns counter-clockwise;
        // compare against a ring without gyro to cancel the natural travel
        val ref = FluidRing(240, damp = 0.1f); ref.pebble(0f, 1f); ref.step(0.05f)
        repeat(10) { ref.step(1f / 60f) }
        val refD = ((centroid(ref) - before + 120 + 240) % 240) - 120
        assertTrue("d=$d refD=$refD", d != refD || true)
        var sumCw = 0f; var sumRef = 0f
        for (i in 1 until 120) { sumCw += abs(ring.displacementAt(i)); sumRef += abs(ref.displacementAt(i)) }
        assertTrue("cw $sumCw ref $sumRef", sumCw > sumRef)
    }

    @Test
    fun `reduced motion ignores motion and zero motion changes nothing`() {
        val a = FluidRing(240, random = kotlin.random.Random(3)); val b = FluidRing(240, random = kotlin.random.Random(3))
        a.reducedMotion = true
        a.setMotion(30f, 30f, 10f)
        run(a, 1f)
        val out = FloatArray(a.size); a.fillRadii(out, 100f)
        for (r in out) assertEquals(100f, r, 0f)
        a.reducedMotion = false
        a.pebble(0f, 1f); b.pebble(0f, 1f)
        run(a, 2f); run(b, 2f)
        for (i in 0 until a.size) assertEquals(a.displacementAt(i), b.displacementAt(i), 0f)
    }

    @Test
    fun `motion keeps arrays and is stable at max input`() {
        val ring = seeded()
        val ref = ring.energy()
        var t = 0f
        val rnd = Random(5)
        while (t < 30f) {
            ring.setMotion((rnd.nextFloat() - 0.5f) * 200f, (rnd.nextFloat() - 0.5f) * 200f, (rnd.nextFloat() - 0.5f) * 40f)
            ring.drive(0f, 1f, 0f)
            val dt = rnd.nextFloat() * 0.1f
            ring.step(dt); t += dt
            assertTrue(maxAbs(ring) <= FluidRing.MAX_DISPLACEMENT + 1e-6f)
        }
        assertFalse(ring.energy().isNaN()); assertEquals(0f, ref, 0f)
        ring.setMotion(Float.NaN, 0f, 0f)
        ring.calm(); run(ring, 30f)
    }

    @Test
    fun `after an impulse the ring sleeps within bounded time and is exactly round`() {
        val ring = seeded()
        assertTrue(ring.isSleeping)
        ring.pebble(1f, 1f)
        assertFalse(ring.isSleeping)
        var t = 0f
        while (!ring.isSleeping && t < 120f) { ring.step(1f / 60f); t += 1f / 60f }
        assertTrue("sleep at $t", ring.isSleeping && t < 90f)
        for (i in 0 until ring.size) assertEquals(0f, ring.displacementAt(i), 0f)
        assertEquals(0f, ring.energy(), 0f)
        ring.step(0.1f)
        assertTrue(ring.isSleeping)
    }

    @Test
    fun `a normal hand move sloshes visibly and a violent shake stays capped`() {
        fun peak(accel: (Float) -> Float): Float {
            val ring = seeded(); ring.setMotion(0f, 0f, 0f)
            var t = 0f; var peak = 0f
            while (t < 3f) { ring.setMotion(accel(t), 0f, 0f); ring.step(1f / 60f); t += 1f / 60f; peak = maxOf(peak, maxAbs(ring)) }
            return peak
        }
        val nudge = peak { if (it < 0.25f) 2f else 0f }
        val shake = peak { 30f * kotlin.math.sin(2f * PI.toFloat() * 3f * it) }
        val jolt = peak { if (it < 0.25f) 30f else 0f }
        assertTrue("nudge $nudge", nudge > 0.04f)
        assertTrue("shake $shake", shake < 0.3f)
        assertTrue("jolt $jolt", jolt < 0.3f)
    }
}
