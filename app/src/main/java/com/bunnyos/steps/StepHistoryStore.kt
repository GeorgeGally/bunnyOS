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

    private val stepGoals = MutableStateFlow(StepGoals.parse(prefs.getString(GOALS, null)) ?: StepGoals.DEFAULT)
    /** The parent's goals as last heard from the family app; the defaults until then. */
    val goals = stepGoals.asStateFlow()

    private val earned = MutableStateFlow(BadgeKeep.load(prefs.all))
    /** Every badge ever earned, kept for good: it outlives the 35 days of step counts. */
    val badges = earned.asStateFlow()

    private val cheered = MutableStateFlow<Set<String>>(prefs.getStringSet(CELEBRATED, emptySet()).orEmpty().toSet())
    /** Rewards whose "You unlocked" moment has been shown. */
    val celebrated = cheered.asStateFlow()

    /** Debug builds only: real samples are ignored once a test has set the count by hand. */
    @Volatile private var frozen = false

    init {
        if (prefs.contains("measured_at")) {
            save(listOf(DailySteps(prefs.getLong("measured_at", 0), prefs.getLong("count", 0))))
        }
        award()
    }

    /** Gives each recorded day the badge its steps have earned and keeps the new ones. */
    @Synchronized
    private fun award() {
        val before = earned.value
        val after = before.withSteps(days.value, stepGoals.value)
        if (after == before) return
        val editor = prefs.edit()
        BadgeKeep.changes(before, after).forEach { (key, value) -> editor.putString(key, value) }
        editor.apply()
        earned.value = after
    }

    /** New goals from the parent. Badges already earned stay; days in the history can only gain. */
    @Synchronized
    fun setGoals(next: StepGoals) {
        if (next == stepGoals.value) return
        prefs.edit().putString(GOALS, next.encode()).apply()
        stepGoals.value = next
        award()
    }

    @Synchronized
    fun markCelebrated(reward: Reward) {
        val next = cheered.value + reward.name
        if (next == cheered.value) return
        prefs.edit().putStringSet(CELEBRATED, next).apply()
        cheered.value = next
    }

    /** The best badge today's slot has already popped for, so each badge celebrates once. */
    fun popped(today: LocalDate): Badge {
        val (day, name) = prefs.getString(POPPED, null)?.split(':')?.takeIf { it.size == 2 } ?: return Badge.NONE
        return if (day == today.toString()) Badge.entries.find { it.name == name } ?: Badge.NONE else Badge.NONE
    }

    fun setPopped(today: LocalDate, badge: Badge) = prefs.edit().putString(POPPED, "$today:${badge.name}").apply()

    /** Debug builds only: today's count, set by hand for a test on the emulator. */
    fun debugSet(count: Long) {
        frozen = false
        save(emptyList(), force = DailySteps(System.currentTimeMillis(), count))
        frozen = true
    }

    fun record(points: DataPointContainer) {
        if (frozen) return
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        save(points.getData(DataType.STEPS_DAILY).map { DailySteps(it.getEndInstant(boot).toEpochMilli(), it.value) })
    }

    @Synchronized
    fun recordSensor(raw: Float) {
        if (frozen) return
        val today = LocalDate.now()
        val saved = prefs.getString("sensor_day", null)?.let(LocalDate::parse)
        val next = if (saved == null) SensorSteps.first(raw, today)
            else SensorSteps(saved, prefs.getFloat("sensor_raw", raw), prefs.getLong("sensor_total", 0)).read(raw, today)
        prefs.edit().putString("sensor_day", next.day.toString()).putFloat("sensor_raw", next.lastRaw)
            .putLong("sensor_total", next.total).apply()
        save(listOf(DailySteps(System.currentTimeMillis(), next.total)))
    }

    @Synchronized
    private fun save(samples: List<DailySteps>, force: DailySteps? = null) {
        val before = days.value
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val after = before.withSamples(samples, today, zone).let { if (force != null) it + (today to force) else it }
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
        award()
    }

    companion object {
        private const val GOALS = "goals"
        private const val CELEBRATED = "celebrated"
        private const val POPPED = "popped"
        private var instance: StepHistoryStore? = null

        @Synchronized
        fun get(context: Context): StepHistoryStore =
            instance ?: StepHistoryStore(context.applicationContext).also { instance = it }
    }
}
