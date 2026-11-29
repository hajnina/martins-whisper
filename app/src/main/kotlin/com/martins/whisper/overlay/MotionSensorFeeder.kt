package com.martins.whisper.overlay

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import com.martins.whisper.core.fluid.FluidRing

/** Device axes -> screen axes (x right, y up) for the display rotation. gyro Z is rotation independent. */
object ScreenAxes {
    fun x(rotation: Int, dx: Float, dy: Float): Float = when (rotation) {
        Surface.ROTATION_90 -> -dy
        Surface.ROTATION_180 -> -dx
        Surface.ROTATION_270 -> dy
        else -> dx
    }

    fun y(rotation: Int, dx: Float, dy: Float): Float = when (rotation) {
        Surface.ROTATION_90 -> dx
        Surface.ROTATION_180 -> -dy
        Surface.ROTATION_270 -> -dx
        else -> dy
    }
}

/**
 * Accelerometer + gyroscope into [FluidRing.setMotion], registered ONLY while [setDictating] is true
 * (D10 amendment 3). Idle = zero listeners. SENSOR_DELAY_GAME. Off under reduced motion.
 */
class MotionSensorFeeder(
    context: Context,
    private val ring: FluidRing,
    private val rotation: () -> Int,
    private val onMotion: () -> Unit,
) : SensorEventListener {

    private val sensors = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var gyroZ = 0f
    private var accelX = 0f
    private var accelY = 0f

    var registered = false
        private set

    fun setDictating(dictating: Boolean) {
        if (dictating == registered) return
        if (dictating) register() else unregister()
    }

    private fun register() {
        val manager = sensors ?: return
        val accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (accel != null) manager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
        if (gyro != null) manager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME)
        registered = true
    }

    private fun unregister() {
        sensors?.unregisterListener(this)
        registered = false
        accelX = 0f; accelY = 0f; gyroZ = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val r = rotation()
                accelX = ScreenAxes.x(r, event.values[0], event.values[1])
                accelY = ScreenAxes.y(r, event.values[0], event.values[1])
            }
            Sensor.TYPE_GYROSCOPE -> gyroZ = event.values[2]
            else -> return
        }
        ring.setMotion(accelX, accelY, gyroZ)
        onMotion()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
