package com.bunnyos.steps

import java.time.LocalDate

/**
 * Today's steps from the cumulative TYPE_STEP_COUNTER sensor, for watches whose Health Services
 * does not offer daily steps. [total] is the sensor reading at [lastRaw]; it counts from [day]'s
 * first reading, and a reading below the last one means the watch rebooted and the sensor restarted at zero.
 */
internal data class SensorSteps(val day: LocalDate, val lastRaw: Float, val total: Long) {
    fun read(raw: Float, today: LocalDate): SensorSteps = when {
        today != day -> SensorSteps(today, raw, 0)
        raw < lastRaw -> SensorSteps(day, raw, total + raw.toLong())
        else -> SensorSteps(day, raw, total + (raw - lastRaw).toLong())
    }

    companion object {
        fun first(raw: Float, today: LocalDate) = SensorSteps(today, raw, 0)
    }
}
