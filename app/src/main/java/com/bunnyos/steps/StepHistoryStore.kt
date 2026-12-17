package com.bunnyos.steps

import android.content.Context
import android.os.SystemClock
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Both passive delivery channels share one writer and one observable snapshot. */
internal class StepHistoryStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("bunny_steps", Context.MODE_PRIVATE)
    private val days = MutableStateFlow<StepHistory>(prefs.all.mapNotNull { (key, value) ->
        if (!key.startsWith("time/") || value !is Long) return@mapNotNull null
        val date = LocalDate.parse(key.removePrefix("time/"))
        date to DailySteps(value, prefs.getLong("count/$date", 0))
    }.toMap())
    val history = days.asStateFlow()

    init {
        if (prefs.contains("measured_at")) {
            save(listOf(DailySteps(prefs.getLong("measured_at", 0), prefs.getLong("count", 0))))
        }
    }

    fun record(points: DataPointContainer) {
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        save(points.getData(DataType.STEPS_DAILY).map { DailySteps(it.getEndInstant(boot).toEpochMilli(), it.value) })
    }

    @Synchronized
    fun recordSensor(raw: Float) {
        val today = LocalDate.now()
        val saved = prefs.getString("sensor_day", null)?.let(LocalDate::parse)
        val next = if (saved == null) SensorSteps.first(raw, today)
            else SensorSteps(saved, prefs.getFloat("sensor_raw", raw), prefs.getLong("sensor_total", 0)).read(raw, today)
        prefs.edit().putString("sensor_day", next.day.toString()).putFloat("sensor_raw", next.lastRaw)
            .putLong("sensor_total", next.total).apply()
        save(listOf(DailySteps(System.currentTimeMillis(), next.total)))
    }

    @Synchronized
    private fun save(samples: List<DailySteps>) {
        val before = days.value
        val zone = ZoneId.systemDefault()
        val after = before.withSamples(samples, LocalDate.now(zone), zone)
        if (after == before && !prefs.contains("measured_at")) return
        val editor = prefs.edit().remove("measured_at").remove("count")
        for ((date, sample) in after) {
            if (before[date] != sample) {
                editor.putLong("time/$date", sample.measuredAt).putLong("count/$date", sample.count)
            }
        }
        for (expired in before.keys - after.keys) editor.remove("time/$expired").remove("count/$expired")
        editor.apply()
        days.value = after
    }

    companion object {
        private var instance: StepHistoryStore? = null

        @Synchronized
        fun get(context: Context): StepHistoryStore =
            instance ?: StepHistoryStore(context.applicationContext).also { instance = it }
    }
}
