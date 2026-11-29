# HANDOFF redesign-fluid (branch redesign/fluid, D10)

Added only new files in :core (pure Kotlin, no Android imports):
- core/src/main/kotlin/com/martins/whisper/core/fluid/FluidRing.kt (KDoc explains constants, Compose loop, Android sensor feeding)
- core/src/test/kotlin/com/martins/whisper/core/fluid/FluidRingTest.kt (17 tests)

## Gate
`JAVA_HOME=~/.jdks/jdk-17.0.21+9 ./gradlew :core:test --offline` -> BUILD SUCCESSFUL, 248 tests in :core, 0 failures (17 in FluidRingTest).
(System Java 25 breaks Gradle 8.9; use JDK 17.)

## Owner changes applied
- damp is a constructor parameter, default 0.6 (reference 1.4).
- Voice = smooth wide raised-cosine sources (25-60 deg) at seeded random angles, sin^2 envelope 0.15-0.3 s, up to 8 overlap; rate 1.5-8/s and strength follow mic level. Pebble/disturb are smooth bumps too.
- Motion: setMotion(accelX, accelY, gyroZ) (screen axes, raw accel ok; internal high/low-pass tau 0.5 s): slosh force, clamped steady tilt lean (output only), gyro swirl (advects pattern), motionSensitivity.
- No breathing/idle animation. isSleeping: energy < eps, no drive/source/motion -> arrays snapped to exact 0, step() returns at once; Compose must stop its frame loop while isSleeping.
- Android side: register sensors only while dictating, never while idle (see KDoc).

## Public API
FluidRing(size=240 (8..720), damp=0.6f, random: kotlin.random.Random)
- drive(angleRad, amplitude01, spreadRad) (spreadRad=0 -> random places; call each frame, holds 0.12 s)
- pebble(angleRad, strength); disturb(angleRad, strength, scaleRad); calm(); setEnergyScale(f)
- setMotion(accelX, accelY, gyroZ); var motionSensitivity; var pressure; var reducedMotion
- step(dtSeconds) (no allocation, substep 1/240, max 12/frame, dt clamp 100 ms)
- fillRadii(out, baseRadius); fillPath(xs, ys, cx, cy, baseRadius)
- energy(); isSleeping; isAwake; displacementAt(i); indexOf(angle); spawnCount; spawnedAngle(k)
