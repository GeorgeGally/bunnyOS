package com.bunnyos.steps

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

internal typealias StepHistory = Map<LocalDate, DailySteps>

/** Keep one cumulative sample per local day, including late deliveries for earlier days. */
internal fun StepHistory.withSamples(samples: List<DailySteps>, today: LocalDate, zone: ZoneId): StepHistory {
    val earliest = today.minusDays(34)
    val days = filterKeys { !it.isBefore(earliest) }.toMutableMap()
    for (sample in samples) {
        val date = Instant.ofEpochMilli(sample.measuredAt).atZone(zone).toLocalDate()
        if (date in earliest..today && sample.supersedes(days[date])) days[date] = sample
    }
    return days
}

internal data class StepPeriod(val start: LocalDate, val counts: List<Long?>) {
    val recorded = counts.count { it != null }
    val total = counts.filterNotNull().sum()
    val average = if (recorded > 0) Math.round(total.toDouble() / recorded) else null

    companion object {
        fun current(history: StepHistory, today: LocalDate, monthly: Boolean, locale: Locale): StepPeriod {
            val start = if (monthly) today.withDayOfMonth(1) else
                today.with(TemporalAdjusters.previousOrSame(WeekFields.of(locale).firstDayOfWeek))
            val length = if (monthly) today.lengthOfMonth() else 7
            val counts = List(length) {
                val day = start.plusDays(it.toLong())
                history[day]?.count?.takeUnless { day.isAfter(today) }
            }
            return StepPeriod(start, counts)
        }
    }
}
