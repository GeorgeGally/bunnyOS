package com.bunnyos.steps

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class DailyStepsTest {
    private val zone = ZoneId.of("Asia/Singapore")
    private fun sample(instant: String, count: Long) = DailySteps(Instant.parse(instant).toEpochMilli(), count)

    @Test fun delayedBatchesCrossingLocalMidnightKeepOneTotalPerDay() {
        val today = LocalDate.parse("2026-12-15")
        val lastNight = sample("2026-12-14T15:59:59Z", 5300)
        val midnight = sample("2026-12-14T16:00:00Z", 0)
        val history = emptyMap<LocalDate, DailySteps>().withSamples(listOf(midnight, lastNight,
            lastNight.copy(measuredAt = lastNight.measuredAt - 1, count = 5290), lastNight,
            midnight.copy(count = -1)), today, zone)
        assertEquals(mapOf(today.minusDays(1) to lastNight, today to midnight), history)
    }

    @Test fun weekRespectsLocaleAcrossAYearBoundary() {
        val today = LocalDate.parse("2027-01-02")
        val history = mapOf(today.minusDays(6) to DailySteps(1, 100), today to DailySteps(2, 0))
        val week = StepPeriod.current(history, today, false, Locale.US)
        assertEquals(LocalDate.parse("2026-12-27"), week.start)
        assertEquals(listOf(100L, null, null, null, null, null, 0L), week.counts)
        assertEquals(50L, week.average)
        assertEquals(0L, StepPeriod.current(history, today, false, Locale.UK).total)
    }

    @Test fun leapMonthExcludesJanuaryAndUnobservedDaysFromAverage() {
        val today = LocalDate.parse("2028-02-29")
        val history = mapOf(today.minusDays(29) to DailySteps(1, 800), today to DailySteps(2, 200))
        val month = StepPeriod.current(history, today, true, Locale.US)
        assertEquals(29, month.counts.size)
        assertEquals(200L, month.total)
        assertEquals(1, month.recorded)
        assertEquals(200L, month.average)
        assertNull(StepPeriod.current(emptyMap(), today, true, Locale.US).average)
    }
}
