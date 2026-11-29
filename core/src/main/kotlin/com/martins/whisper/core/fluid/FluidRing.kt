package com.martins.whisper.core.fluid

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * A ring of coupled springs that behaves like a water surface wrapped round a planet
 * (adapted from the "voice planet" reference, decision D10, with the owner's changes: less damping and
 * smooth wide waves at random places instead of a sharp point source).
 *
 * Model: point i has a radial displacement `y[i]` (a FRACTION of the base radius, 0.1 = 10 % bulge)
 * and a velocity `v[i]`. Every substep:
 *
 *     v += (waveC * (y[i-1] + y[i+1] - 2*y[i]) - RESTORE * y[i] - d * v[i]) * h
 *     y += v * h
 *
 * Constants:
 * - WAVE_C = 3600 (for N = 360, rescaled by (N/360)^2 so wave speed in rad/s is independent of N): neighbour
 *   coupling, about 60 points/s at N = 360, roughly 6 s once round the ring.
 * - damp = [DEFAULT_DAMP] 0.6 /s (constructor parameter; the reference used 1.4 and felt dead). A ripple loses
 *   about 40 % per half lap, so it rolls round and interferes a couple of times before fading.
 * - RESTORE = 3: weak pull back to round.
 * - SUB_H = 1/240 s: fixed physics step (waveC * h^2 = 0.06, far below the stability limit of 1).
 *   A frame dt goes through an accumulator; at most [MAX_SUBSTEPS] run per [step], the backlog is dropped
 *   (no spiral of death). dt is clamped to 100 ms. Displacement is hard-clamped to +-[MAX_DISPLACEMENT].
 *
 * Voice ([drive]): there is no point source. While the mic level is held, the ring spawns SOURCES at random
 * angles (seeded, injectable [random]). Each source is a raised-cosine bump 25..60 degrees wide pushing the
 * surface velocity with a sin^2 envelope over 0.15..0.3 s (smooth attack, no kick); up to [MAX_SOURCES]
 * overlap. Louder = more often (about 1.5..8 per second) and stronger; quiet = occasional gentle swells.
 * [pebble] and [disturb] are smooth raised-cosine bumps too, never single-point spikes.
 *
 * Angles: radians, 0 = +x axis, increasing clockwise on a y-down screen (so `fillPath` output can be fed
 * straight to a Compose Path). Pass `-PI/2` for the top.
 *
 * Other inputs: [setEnergyScale] (gain of all inputs), [calm] (strong extra damping for ~0.5 s, sources
 * dropped), [pressure] (global radius offset as fraction), [reducedMotion]
 * (ring stays perfectly round, all input ignored).
 *
 * Motion ([setMotion], [motionSensitivity]): the water sloshes like liquid in a glass.
 * - Linear acceleration (raw accelerometer minus its own low-pass, tau [MOTION_TAU_S] 0.5 s, i.e. high-passed
 *   inside) is a smooth body force `-a . (cos, sin)` on the surface: the water bulges on the side opposite
 *   the acceleration. A step in acceleration sloshes, then fades as the high-pass settles; a sharp jolt
 *   (clamped at [MAX_LINEAR] 3 m/s^2, so a shake never goes wild) is a bigger slosh. Gain
 *   [MOTION_ACCEL_GAIN] 0.5: a normal 2 m/s^2 hand move bulges about 5 % of the radius.
 * - The low-passed part (gravity) is a gentle steady lean toward the downhill side, clamped to
 *   [TILT_GAIN]; it is added to the output only, not to the physics state.
 * - Gyro Z swirls: the surface pattern is advected by 0.8 x the phone rotation (clamped per frame),
 *   opposite to the phone's turn, like water lagging behind a rotating glass.
 * Zero/no motion input = exactly the behaviour without motion. Ignored in reduced-motion.
 *
 * Android side: feed `setMotion(ax, ay, gyroZ)` once per sensor event or per frame with SCREEN axes
 * (x right, y up, m/s^2; gyroZ rad/s counter-clockwise seen from the front). Use TYPE_ACCELEROMETER raw
 * (this class removes gravity itself), or TYPE_LINEAR_ACCELERATION / accel minus TYPE_GRAVITY if you want
 * to pre-separate (then tilt lean stays 0), plus TYPE_GYROSCOPE, at SENSOR_DELAY_GAME. Map device axes to
 * screen axes with the display rotation (swap/negate per Surface.ROTATION_*, or SensorManager
 * .remapCoordinateSystem). Register the listeners ONLY while dictating (recording, optionally until the
 * result shows), NEVER while the bubble is idle, and unregister on stop/hide/screen off (battery). No
 * motion input = calm behaviour. While motion is fed the ring stays awake; stop calling [setMotion] and
 * the lean fades and it sleeps after [MOTION_HOLD_S] plus about 2 s.
 *
 * Auto-sleep: [isSleeping] is true when the surface is at rest, no drive is held, no source is running and
 * no motion is fed; displacements and velocities are then snapped to exactly 0 and [step] returns
 * immediately. Any input (drive, pebble, disturb, motion) wakes it. The Compose side must STOP its
 * withFrameNanos loop while isSleeping and restart it only on a new event. There is no idle animation.
 *
 * Compose usage (allocation free after construction):
 * ```
 * val ring = remember { FluidRing() }
 * val xs = remember { FloatArray(ring.size) }; val ys = remember { FloatArray(ring.size) }
 * val path = remember { Path() }                    // ONE reusable Path
 * var tick by remember { mutableLongStateOf(0L) }   // read in the draw scope to invalidate it
 * LaunchedEffect(recording) {
 *     var last = 0L
 *     while (true) {
 *         withFrameNanos { now ->
 *             val dt = if (last == 0L) 0f else (now - last) / 1e9f
 *             last = now
 *             ring.drive(0f, micLevel01, 0f)         // each frame while recording
 *             ring.step(dt)
 *             tick = now
 *         }
 *         if (ring.isSleeping) break                // stop the loop, restart on the next input
 *     }
 * }
 * Canvas(...) {
 *     tick
 *     ring.fillPath(xs, ys, cx, cy, baseRadius)
 *     path.rewind(); path.moveTo(xs[0], ys[0])
 *     for (i in 1 until ring.size) path.lineTo(xs[i], ys[i])
 *     path.close(); drawPath(path, color, style = ...)
 * }
 * ```
 * Scale/morph the whole bubble by feeding [pressure] or `baseRadius` from Material springs.
 */
class FluidRing(
    val size: Int = DEFAULT_POINTS,
    val damp: Float = DEFAULT_DAMP,
    private val random: Random = Random(System.nanoTime()),
) {

    init {
        require(size in 8..MAX_POINTS) { "size must be 8..$MAX_POINTS" }
        require(damp >= 0f) { "damp must be >= 0" }
    }

    private val y = FloatArray(size)
    private val v = FloatArray(size)
    private val waveC = WAVE_C * (size / 360f) * (size / 360f)
    private val pointsPerRad = size / TAU

    // Preallocated excitation sources (smooth bumps with a sin^2 time envelope).
    private val sActive = BooleanArray(MAX_SOURCES)
    private val sCenter = IntArray(MAX_SOURCES)
    private val sHalf = IntArray(MAX_SOURCES)
    private val sAge = FloatArray(MAX_SOURCES)
    private val sDur = FloatArray(MAX_SOURCES)
    private val sDv = FloatArray(MAX_SOURCES)
    private val sProfile = Array(MAX_SOURCES) { FloatArray(size) }
    private var activeSources = 0

    private val spawnedAngles = FloatArray(SPAWN_LOG)

    /** Number of drive sources spawned so far (for tests). */
    var spawnCount: Int = 0
        private set

    private var accumulator = 0f
    private var fixedAngle = Float.NaN
    private var driveAmp = 0f
    private var driveSpread = 0f
    private var driveTtl = 0f
    private var spawnClock = 0f
    private var calmTtl = 0f
    private var lastEnergy = 0f

    private val cosT = FloatArray(size) { cos(it * TAU / size) }
    private val sinT = FloatArray(size) { sin(it * TAU / size) }
    private val shiftTmp = FloatArray(size)
    private var rawAx = 0f
    private var rawAy = 0f
    private var rawGyro = 0f
    private var lpAx = 0f
    private var lpAy = 0f
    private var motionPrimed = false
    private var motionTtl = 0f
    private var forceX = 0f
    private var forceY = 0f
    private var leanX = 0f
    private var leanY = 0f

    /** Overall gain of every motion effect (0 = off). */
    var motionSensitivity: Float = 1f

    /** Gain of every input (idle calm = small, recording lively = 1 or more). */
    var energyScale: Float = 1f
        private set

    /** Global radius offset as a fraction of the base radius (0.1 = 10 % bigger). */
    var pressure: Float = 0f

    /** When true: drive/pebble/disturb are ignored, the ring is round and still. */
    var reducedMotion: Boolean = false
        set(value) {
            field = value
            if (value) { resetSurface(); forceX = 0f; forceY = 0f; leanX = 0f; leanY = 0f; motionTtl = 0f; motionPrimed = false }
        }

    fun setEnergyScale(scale: Float) { energyScale = scale.coerceIn(0f, 4f) }

    /**
     * True when nothing runs: energy below epsilon, no drive, no source, no motion input. The surface is then
     * exactly zero (perfectly round) and [step] returns immediately. Any input wakes it.
     */
    val isSleeping: Boolean get() = !isAwake

    /** True while [step] has work to do. */
    val isAwake: Boolean
        get() = !reducedMotion && (driveTtl > 0f || activeSources > 0 || motionTtl > 0f || leanX != 0f || leanY != 0f || lastEnergy > SLEEP_ENERGY)

    /** Mean mechanical energy per point (kinetic + coupling + restore), for tests and auto-sleep. */
    fun energy(): Float {
        var e = 0f
        for (i in 0 until size) {
            val d = y[next(i)] - y[i]
            e += 0.5f * v[i] * v[i] + 0.5f * waveC * d * d + 0.5f * RESTORE * y[i] * y[i]
        }
        return e / size
    }

    /**
     * Voice excitation, call every frame while the mic is live; holds for [DRIVE_HOLD_S] after the last call.
     * [amplitude01] 0..1 sets rate and strength of the random smooth sources. [angleRad] is ignored unless
     * it is finite AND [spreadRad] > 0 (then sources appear at that angle, half-width [spreadRad]);
     * pass `spreadRad = 0` for the default random places of 25..60 degrees.
     */
    fun drive(angleRad: Float, amplitude01: Float, spreadRad: Float) {
        if (reducedMotion) return
        driveAmp = amplitude01.coerceIn(0f, 1f) * energyScale
        driveSpread = spreadRad
        fixedAngle = if (spreadRad > 0f && angleRad.isFinite()) angleRad else Float.NaN
        driveTtl = DRIVE_HOLD_S
    }

    /**
     * Phone motion in screen axes: [accelX] right, [accelY] up (m/s^2, raw accelerometer incl. gravity or
     * already linear), [gyroZ] rad/s counter-clockwise. Call each sensor event / frame; see class KDoc.
     */
    fun setMotion(accelX: Float, accelY: Float, gyroZ: Float) {
        if (reducedMotion) return
        if (!accelX.isFinite() || !accelY.isFinite() || !gyroZ.isFinite()) return
        rawAx = accelX.coerceIn(-MAX_RAW, MAX_RAW)
        rawAy = accelY.coerceIn(-MAX_RAW, MAX_RAW)
        rawGyro = gyroZ.coerceIn(-MAX_GYRO, MAX_GYRO)
        if (!motionPrimed) { lpAx = rawAx; lpAy = rawAy; motionPrimed = true }
        motionTtl = MOTION_HOLD_S
        wake()
    }

    private fun updateMotion(dt: Float) {
        val a = 1f - exp(-dt / MOTION_TAU_S)
        // The low-pass trails raw by at most MAX_LINEAR, so a long jolt cannot store a big rebound.
        lpAx = (lpAx + (rawAx - lpAx) * a).coerceIn(rawAx - MAX_LINEAR, rawAx + MAX_LINEAR)
        lpAy = (lpAy + (rawAy - lpAy) * a).coerceIn(rawAy - MAX_LINEAR, rawAy + MAX_LINEAR)
        val k = motionSensitivity.coerceIn(0f, 3f)
        val linX = (rawAx - lpAx).coerceIn(-MAX_LINEAR, MAX_LINEAR)
        val linY = (rawAy - lpAy).coerceIn(-MAX_LINEAR, MAX_LINEAR)
        forceX = -linX * MOTION_ACCEL_GAIN * k
        forceY = linY * MOTION_ACCEL_GAIN * k
        leanX = (-lpAx / 9.81f).coerceIn(-1f, 1f) * TILT_GAIN * k
        leanY = (lpAy / 9.81f).coerceIn(-1f, 1f) * TILT_GAIN * k
        if (rawGyro != 0f && k > 0f) {
            val shiftRad = (rawGyro * SWIRL_GAIN * k * dt).coerceIn(-MAX_SHIFT_RAD, MAX_SHIFT_RAD)
            shift(y, shiftRad * pointsPerRad)
            shift(v, shiftRad * pointsPerRad)
        }
    }

    /** Advect [a] by [s] points (positive = toward higher index), linear interpolation, wraps. */
    private fun shift(a: FloatArray, s: Float) {
        val k = Math.floor(s.toDouble()).toInt()
        val f = s - k
        for (i in 0 until size) shiftTmp[i] = (1f - f) * a[wrap(i - k)] + f * a[wrap(i - k - 1)]
        System.arraycopy(shiftTmp, 0, a, 0, size)
    }

    private fun lean(i: Int): Float = leanX * cosT[i] + leanY * sinT[i]

    /** Smooth impulse at [angleRad]; [strength] around 0..1. */
    fun pebble(angleRad: Float, strength: Float) {
        if (reducedMotion) return
        bump(indexOf(angleRad), PEBBLE_HALF_RAD, strength * PEBBLE_DV * energyScale)
        wake()
    }

    /**
     * Light multi-scale touch: broad swell, ripple and finer swell, all smooth raised-cosine bumps.
     * [scale] is the widest half-width in radians (0 = default 0.5); finer octaves halve it, never below 4 points.
     */
    fun disturb(angleRad: Float, strength: Float, scale: Float) {
        if (reducedMotion) return
        val c = indexOf(angleRad)
        val widest = if (scale > 0f) scale else 0.5f
        val dv = strength * TOUCH_DV * energyScale
        for (o in OCTAVE_WEIGHT.indices) {
            val half = max(4f, widest * pointsPerRad * (1f / (1 shl o)))
            bump(c, half / pointsPerRad, dv * OCTAVE_WEIGHT[o])
        }
        wake()
    }

    /** Settle quickly: strong extra damping for about half a second, drive and running sources dropped. */
    fun calm() {
        driveTtl = 0f
        driveAmp = 0f
        java.util.Arrays.fill(sActive, false)
        activeSources = 0
        calmTtl = CALM_S
        wake()
    }

    /** Angle (rad, 0..2pi) of the k-th most recent spawned drive source; k = 0 is the latest. */
    fun spawnedAngle(k: Int): Float = spawnedAngles[((spawnCount - 1 - k) % SPAWN_LOG + SPAWN_LOG) % SPAWN_LOG]

    /** Advance by a frame time in seconds. No allocation. No-op when asleep. */
    fun step(dtSeconds: Float) {
        if (reducedMotion || !isAwake) return
        val dt = if (dtSeconds.isNaN()) 0f else dtSeconds.coerceIn(0f, MAX_DT)
        if (driveTtl > 0f && driveAmp > 0.02f) {
            spawnClock -= dt
            var spawned = 0
            while (spawnClock <= 0f && spawned < 3) {
                spawnSource()
                spawnClock += (0.5f + random.nextFloat()) / (SPAWN_RATE_MIN + SPAWN_RATE_GAIN * driveAmp)
                spawned++
            }
            if (spawnClock < -1f) spawnClock = 0f
        } else spawnClock = 0f
        if (motionTtl > 0f) { updateMotion(dt); motionTtl = max(0f, motionTtl - dt) }
        else {
            forceX = 0f; forceY = 0f; motionPrimed = false
            val decay = exp(-dt / 0.3f)
            leanX *= decay; leanY *= decay
            if (abs(leanX) < 1e-5f && abs(leanY) < 1e-5f) { leanX = 0f; leanY = 0f }
        }
        accumulator += dt
        var n = 0
        while (accumulator >= SUB_H && n < MAX_SUBSTEPS) {
            substep(SUB_H)
            accumulator -= SUB_H
            n++
        }
        if (accumulator >= SUB_H) accumulator = 0f // cap hit: drop the backlog
        if (driveTtl > 0f) driveTtl = max(0f, driveTtl - dt)
        if (calmTtl > 0f) calmTtl = max(0f, calmTtl - dt)
        lastEnergy = energy()
        if (driveTtl <= 0f && activeSources == 0 && lastEnergy < SLEEP_ENERGY) resetSurface()
    }

    /** Radii for every point: `baseRadius * (1 + pressure + breath + y[i])`. [out] needs [size] entries. */
    fun fillRadii(out: FloatArray, baseRadius: Float) {
        for (i in 0 until size) out[i] = baseRadius * (1f + pressure + y[i] + lean(i))
    }

    /** Closed outline in screen coordinates (y down); point i sits at angle `i / size * 2pi`. */
    fun fillPath(xs: FloatArray, ys: FloatArray, cx: Float, cy: Float, baseRadius: Float) {
        for (i in 0 until size) {
            val r = baseRadius * (1f + pressure + y[i] + lean(i))
            val a = i * TAU / size
            xs[i] = cx + r * cos(a)
            ys[i] = cy + r * sin(a)
        }
    }

    /** Raw displacement of point [i] (fraction of base radius), for tests. */
    fun displacementAt(i: Int): Float = y[i]

    /** Index of the point nearest to [angleRad]. */
    fun indexOf(angleRad: Float): Int = wrap(Math.round(angleRad * pointsPerRad))

    private fun wake() { lastEnergy = max(lastEnergy, SLEEP_ENERGY * 2f) }

    private fun resetSurface() {
        java.util.Arrays.fill(y, 0f)
        java.util.Arrays.fill(v, 0f)
        accumulator = 0f
        lastEnergy = 0f

    }

    private fun wrap(i: Int): Int { val m = i % size; return if (m < 0) m + size else m }
    private fun next(i: Int): Int = if (i + 1 == size) 0 else i + 1
    private fun prev(i: Int): Int = if (i == 0) size - 1 else i - 1

    /** Raised-cosine bump of half-width [halfRad] added to the velocity around point [c]. */
    private fun bump(c: Int, halfRad: Float, dv: Float) {
        val half = min(max(2, Math.round(halfRad * pointsPerRad)), size / 2 - 1)
        for (j in -half..half) {
            v[wrap(c + j)] += dv * 0.5f * (1f + cos(PI.toFloat() * j / half))
        }
        for (i in 0 until size) if (v[i] > MAX_VELOCITY) v[i] = MAX_VELOCITY else if (v[i] < -MAX_VELOCITY) v[i] = -MAX_VELOCITY
    }

    private fun spawnSource() {
        var s = -1
        for (k in 0 until MAX_SOURCES) if (!sActive[k]) { s = k; break }
        if (s < 0) return
        val angle: Float
        val halfRad: Float
        if (!fixedAngle.isNaN()) {
            angle = fixedAngle
            halfRad = driveSpread
        } else {
            angle = random.nextFloat() * TAU
            halfRad = (25f + random.nextFloat() * 35f) * (PI.toFloat() / 180f)
        }
        val half = min(max(2, Math.round(halfRad * pointsPerRad)), size / 2 - 1)
        val prof = sProfile[s]
        for (j in -half..half) prof[j + half] = 0.5f * (1f + cos(PI.toFloat() * j / half))
        sCenter[s] = indexOf(angle)
        sHalf[s] = half
        sAge[s] = 0f
        sDur[s] = 0.15f + random.nextFloat() * 0.15f
        val sign = if (random.nextFloat() < 0.35f) -1f else 1f
        sDv[s] = sign * SOURCE_DV * driveAmp * (0.5f + 0.5f * random.nextFloat())
        sActive[s] = true
        activeSources++
        spawnedAngles[spawnCount % SPAWN_LOG] = ((angle % TAU) + TAU) % TAU
        spawnCount++
    }

    private fun substep(h: Float) {
        for (s in 0 until MAX_SOURCES) {
            if (!sActive[s]) continue
            val t = sAge[s]
            val dur = sDur[s]
            if (t >= dur) { sActive[s] = false; activeSources--; continue }
            val sn = sin(PI.toFloat() * t / dur)
            val accel = sDv[s] * 2f / dur * sn * sn
            val half = sHalf[s]
            val prof = sProfile[s]
            val c = sCenter[s]
            for (j in -half..half) {
                val i = wrap(c + j)
                v[i] += accel * prof[j + half] * h
            }
            sAge[s] = t + h
        }
        val d = if (calmTtl > 0f) damp * CALM_DAMP_FACTOR else damp
        for (i in 0 until size) {
            val lap = y[prev(i)] + y[next(i)] - 2f * y[i]
            v[i] += (waveC * lap - RESTORE * y[i] - d * v[i] + forceX * cosT[i] + forceY * sinT[i]) * h
        }
        for (i in 0 until size) {
            val ny = y[i] + v[i] * h
            y[i] = if (ny > MAX_DISPLACEMENT) MAX_DISPLACEMENT else if (ny < -MAX_DISPLACEMENT) -MAX_DISPLACEMENT else ny
        }
    }

    companion object {
        const val DEFAULT_POINTS = 240
        const val MAX_POINTS = 720
        const val WAVE_C = 3600f
        const val DEFAULT_DAMP = 0.6f
        const val RESTORE = 3f
        const val SUB_H = 1f / 240f
        const val MAX_SUBSTEPS = 12
        const val MAX_DT = 0.1f
        const val MAX_DISPLACEMENT = 0.45f
        const val MAX_VELOCITY = 4f
        const val SLEEP_ENERGY = 1e-7f
        const val DRIVE_HOLD_S = 0.12f
        const val MAX_SOURCES = 8
        const val SPAWN_RATE_MIN = 1.5f
        const val SPAWN_RATE_GAIN = 6.5f
        const val SOURCE_DV = 0.5f
        const val PEBBLE_DV = 0.6f
        const val PEBBLE_HALF_RAD = 0.45f
        const val TOUCH_DV = 0.3f
        const val CALM_S = 0.5f
        const val CALM_DAMP_FACTOR = 8f
        const val MOTION_TAU_S = 0.5f
        const val MOTION_HOLD_S = 0.3f
        const val MOTION_ACCEL_GAIN = 0.5f
        const val MAX_RAW = 60f
        const val MAX_LINEAR = 3f
        const val MAX_GYRO = 12f
        const val TILT_GAIN = 0.08f
        const val SWIRL_GAIN = 0.8f
        const val MAX_SHIFT_RAD = 0.05f
        private const val SPAWN_LOG = 64
        private const val TAU = (2.0 * PI).toFloat()
        private val OCTAVE_WEIGHT = floatArrayOf(0.5f, 0.35f, 0.15f)
    }
}
