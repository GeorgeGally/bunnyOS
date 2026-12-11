package com.bunnyos.orbit

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import kotlin.math.PI

internal class OrbitSensors(context: Context, private val rotation: () -> Int) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val acceleration = FloatArray(3)
    private val magnetic = FloatArray(3)
    private val matrix = FloatArray(9)
    private val screenMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var hasAcceleration = false
    private var hasMagnetic = false
    private var magneticAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE
    var tiltAvailable = false
        private set
    var compassAvailable = false
        private set
    var gravity = ScreenGravity(0f, 0f)
        private set
    var heading: Float? = null
        private set
    val needsCalibration: Boolean get() = hasMagnetic && magneticAccuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM

    fun start() {
        tiltAvailable = accelerometer?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } ?: false
        compassAvailable = magnetometer?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) } ?: false
    }

    fun stop() { manager.unregisterListener(this) }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD) magneticAccuracy = accuracy
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                for (i in 0..2) acceleration[i] = if (hasAcceleration) acceleration[i] * 0.8f + event.values[i] * 0.2f else event.values[i]
                hasAcceleration = true
                val screen = screenGravity(acceleration[0], acceleration[1], rotation())
                gravity = ScreenGravity(screen.x / SensorManager.GRAVITY_EARTH, screen.y / SensorManager.GRAVITY_EARTH)
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                for (i in 0..2) magnetic[i] = if (hasMagnetic) magnetic[i] * 0.85f + event.values[i] * 0.15f else event.values[i]
                hasMagnetic = true
                magneticAccuracy = event.accuracy
            }
        }
        if (!hasAcceleration || !hasMagnetic || !SensorManager.getRotationMatrix(matrix, null, acceleration, magnetic)) {
            heading = null
            return
        }
        val axes = when (rotation()) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(matrix, axes.first, axes.second, screenMatrix)
        if (magneticAccuracy == SensorManager.SENSOR_STATUS_UNRELIABLE ||
            kotlin.math.hypot(screenMatrix[1], screenMatrix[4]) < 0.1f) {
            heading = null
            return
        }
        SensorManager.getOrientation(screenMatrix, orientation)
        val degrees = ((orientation[0] * 180 / PI).toFloat() + 360f) % 360f
        val previous = heading
        heading = if (previous == null) degrees else {
            val delta = (degrees - previous + 540f) % 360f - 180f
            (previous + delta * 0.15f + 360f) % 360f
        }
    }
}
