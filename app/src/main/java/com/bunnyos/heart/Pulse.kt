package com.bunnyos.heart

import android.hardware.SensorManager
import kotlin.math.roundToInt

/**
 * What the heart screen knows from the heart-rate and off-body sensors.
 * Off the wrist the heart-rate sensor sends one no-contact event and then nothing, so without
 * this the screen would wait for a pulse forever.
 */
internal data class Pulse(
    val beats: Int? = null,
    /** From the off-body sensor; null until it has spoken, or on a watch without one. */
    val worn: Boolean? = null,
    val contact: Boolean = true,
) {
    /** The off-body sensor decides when there is one; the heart-rate sensor's no-contact otherwise. */
    val offWrist get() = worn?.not() ?: !contact

    fun heart(value: Float, accuracy: Int) = when {
        accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT -> copy(beats = null, contact = false)
        accuracy > SensorManager.SENSOR_STATUS_UNRELIABLE && value > 0f -> copy(beats = value.roundToInt(), contact = true)
        else -> copy(beats = null, contact = true)
    }

    fun accuracy(accuracy: Int) = when {
        accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT -> copy(beats = null, contact = false)
        accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE -> copy(beats = null, contact = true)
        else -> copy(contact = true)
    }

    /** Put back on, the heart-rate sensor gets its chance again. */
    fun wrist(value: Float) = if (value > 0f) copy(worn = true, contact = true) else copy(worn = false, beats = null)
}
