package com.bunnyos.steps

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.CompletableDeferred

internal fun hasStepCounter(context: Context): Boolean =
    context.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

/** Fallback for watches that do not list daily steps in Health Services: count from the step counter sensor. */
internal class StepCounterReader(context: Context) {
    private val app = context.applicationContext

    suspend fun monitor() {
        val manager = app.getSystemService(SensorManager::class.java)
        val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: throw UnsupportedOperationException("No step counter")
        val done = CompletableDeferred<Nothing>()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) { StepHistoryStore.get(app).recordSensor(event.values[0]) }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (!manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)) {
            throw UnsupportedOperationException("Step counter refused")
        }
        try {
            done.await()
        } finally {
            manager.unregisterListener(listener)
        }
    }
}
