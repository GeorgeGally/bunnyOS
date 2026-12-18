package com.bunnyos.alarms

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AlarmTest {
    private val utc = ZoneId.of("UTC")
    private fun next(alarm: Alarm, now: String, zone: ZoneId = utc) =
        alarm.nextOccurrence(Instant.parse(now), zone)?.toString()

    @Test fun oneTimeAlarmRollsToTomorrowAtTheSameMinute() {
        assertEquals("2026-12-12T07:00:00Z", next(Alarm("a", 7, 0), "2026-12-11T07:00:00Z"))
    }
    @Test fun futureAlarmStaysToday() {
        assertEquals("2026-12-11T07:00:00Z", next(Alarm("a", 7, 0), "2026-12-11T06:59:59Z"))
    }
    @Test fun weekdaysSkipTheWeekend() {
        val alarm = Alarm("a", 7, 0, days = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        assertEquals("2026-12-14T07:00:00Z", next(alarm, "2026-12-11T08:00:00Z"))
    }
    @Test fun disabledAlarmHasNoOccurrence() {
        assertNull(next(Alarm("a", 7, 0, enabled = false), "2026-12-11T06:00:00Z"))
    }
    @Test fun snoozeSurvivesOneTimeAlarmBeingDisabledAfterFiring() {
        val until = Instant.parse("2026-12-11T07:05:00Z").toEpochMilli()
        assertEquals("2026-12-11T07:05:00Z", next(Alarm("a", 7, 0, enabled = false, snoozedUntil = until), "2026-12-11T07:00:00Z"))
    }
    @Test fun pastSnoozeOnDisabledAlarmDoesNotRearmTomorrow() {
        assertNull(next(Alarm("a", 7, 0, enabled = false, snoozedUntil = 1000), "2026-12-11T07:00:00Z"))
    }
    @Test fun localTimeUsesTheCurrentTimezone() {
        assertEquals("2026-12-10T23:00:00Z", next(Alarm("a", 7, 0), "2026-12-10T22:00:00Z", ZoneId.of("Asia/Singapore")))
    }
    @Test fun springGapMovesToTheNextValidLocalTime() {
        assertEquals("2027-03-14T07:30:00Z", next(Alarm("a", 2, 30), "2027-03-14T05:00:00Z", ZoneId.of("America/New_York")))
    }
    @Test fun autumnOverlapDoesNotRingTwice() {
        assertEquals("2026-11-02T06:30:00Z", next(Alarm("a", 1, 30), "2026-11-01T05:45:00Z", ZoneId.of("America/New_York")))
    }

    @Test fun sayingAnAlarmTwiceKeepsOne() {
        val off = Alarm("a", 20, 0, AlarmSound.ROBOT, enabled = false)
        val again = listOf(off).toSwitchOn(Alarm("b", 20, 0), 1_000)
        assertEquals(off.copy(enabled = true), again)
        assertEquals("b", listOf(off).toSwitchOn(Alarm("b", 8, 0), 1_000).id)
        // the same hour as a spoken long timer that is still counting is another alarm
        assertEquals("b", listOf(off.copy(snoozedUntil = 2_000)).toSwitchOn(Alarm("b", 20, 0), 1_000).id)
    }

    @Test fun switchingOffFindsOnlyAlarmsStillToRing() {
        val eight = Alarm("a", 20, 0)
        val seven = Alarm("b", 7, 0)
        val done = Alarm("c", 8, 0, enabled = false)
        val snoozed = Alarm("d", 9, 0, enabled = false, snoozedUntil = 2_000)
        val all = listOf(eight, seven, done, snoozed)
        assertEquals(listOf(eight), all.toSwitchOff(setOf(8 * 60, 20 * 60), 1_000))
        assertEquals(listOf(eight, seven, snoozed), all.toSwitchOff(emptySet(), 1_000))
        assertEquals(emptyList<Alarm>(), all.toSwitchOff(setOf(8 * 60), 1_000))
    }
}
