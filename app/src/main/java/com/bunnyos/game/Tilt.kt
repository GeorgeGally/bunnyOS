package com.bunnyos.game

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.abs
import kotlin.math.sign

/** The pull across the screen since the watch was first held still for this round. */
internal class Tilt {
    var x = 0f
    var y = 0f
}

/**
 * How far a sideways lean moves a driver in [dt] seconds, as a fraction of the screen. A small
 * wobble of the wrist does nothing, and a steep lean is capped so it never jumps.
 */
internal fun tiltSteer(pull: Float, dt: Float): Float {
    val lean = (abs(pull) - 0.35f).coerceIn(0f, 3.5f)
    return sign(pull) * lean * 0.22f * dt
}

/**
 * Reads gravity while the page is showing. The first reading of a round is "level", so a game
 * starts at rest however the watch is being held. [round] changes when a new round starts.
 */
@Composable
internal fun rememberTilt(active: Boolean, round: () -> Long): Tilt {
    val context = LocalContext.current
    val tilt = remember { Tilt() }
    LifecycleResumeEffect(active) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var level: FloatArray? = null
        var seen = round()
        var since = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (seen != round()) { seen = round(); level = null; since = 0L; tilt.x = 0f; tilt.y = 0f }
                // the tap that starts a round knocks the watch, so wait for it to settle
                if (since == 0L) since = e.timestamp
                if (level == null && e.timestamp - since < 350_000_000L) return
                val base = level ?: floatArrayOf(e.values[0], e.values[1]).also { level = it }
                // the sensor reads the push back against gravity: downhill is -x, and +y on screen
                tilt.x = -(e.values[0] - base[0])
                tilt.y = e.values[1] - base[1]
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        if (active && sensor != null) sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onPauseOrDispose {
            sensors.unregisterListener(listener)
            tilt.x = 0f
            tilt.y = 0f
        }
    }
    return tilt
}
