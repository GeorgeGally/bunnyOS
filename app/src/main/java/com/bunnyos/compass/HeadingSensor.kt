package com.bunnyos.compass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

@Immutable
data class HeadingReading(
    /** Filtered magnetic heading in degrees, 0 = sensor north, clockwise. Null until the first sample. */
    val heading: Float?,
    /** True while the sensor reports low or unreliable accuracy. */
    val lowAccuracy: Boolean,
)

/**
 * Heading from the rotation-vector sensor, falling back to accelerometer plus magnetometer.
 * Listeners are registered only while the host lifecycle is resumed and [active], so the sensors
 * sleep whenever the compass is off screen.
 */
@Composable
fun rememberHeading(active: Boolean = true): State<HeadingReading> {
    val context = LocalContext.current
    val source = remember(context) { HeadingSource(context) }
    LifecycleResumeEffect(source, active) {
        if (active) source.start()
        onPauseOrDispose { source.stop() }
    }
    return source.reading
}

private class HeadingSource(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val rotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private val gravity = FloatArray(3)
    private val magnetic = FloatArray(3)
    private var hasGravity = false
    private var hasMagnetic = false

    private val filter = CircularLowPass(timeConstantSeconds = 0.12f)
    private var lastTimestampNanos = 0L
    private var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH

    val reading = mutableStateOf(HeadingReading(heading = null, lowAccuracy = false))

    fun start() {
        val manager = sensorManager ?: return
        filter.reset()
        lastTimestampNanos = 0L
        if (rotationVector != null) {
            manager.registerListener(this, rotationVector, SensorManager.SENSOR_DELAY_GAME)
        } else {
            accelerometer?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            magnetometer?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        hasGravity = false
        hasMagnetic = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                publish(event.timestamp)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                event.values.copyInto(gravity, endIndex = 3)
                hasGravity = true
                if (hasMagnetic && SensorManager.getRotationMatrix(rotationMatrix, null, gravity, magnetic)) {
                    publish(event.timestamp)
                }
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                event.values.copyInto(magnetic, endIndex = 3)
                hasMagnetic = true
                accuracy = event.accuracy
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, newAccuracy: Int) {
        if (sensor.type == Sensor.TYPE_ROTATION_VECTOR || sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
            accuracy = newAccuracy
            reading.value = reading.value.copy(lowAccuracy = isLow(newAccuracy))
        }
    }

    private fun publish(timestampNanos: Long) {
        SensorManager.getOrientation(rotationMatrix, orientation)
        val raw = CompassMath.normalize(Math.toDegrees(orientation[0].toDouble()).toFloat())
        val dt = if (lastTimestampNanos == 0L) 0f else (timestampNanos - lastTimestampNanos) / 1e9f
        lastTimestampNanos = timestampNanos
        reading.value = HeadingReading(heading = filter.update(raw, dt), lowAccuracy = isLow(accuracy))
    }

    private fun isLow(status: Int) =
        status == SensorManager.SENSOR_STATUS_UNRELIABLE || status == SensorManager.SENSOR_STATUS_ACCURACY_LOW
}
