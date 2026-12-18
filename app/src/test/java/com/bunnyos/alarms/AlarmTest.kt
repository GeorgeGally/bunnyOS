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

    @Test fun saysHowLongUntilItRings() {
        fun rings(alarm: Alarm, now: String) = alarm.ringsText(Instant.parse(now), utc)
        val seven = Alarm("a", 7, 0)
        assertEquals("In 1 min", rings(seven, "2026-07-01T06:59:30Z"))
        assertEquals("In 59 min", rings(seven, "2026-07-01T06:01:00Z"))
        assertEquals("In 1 h", rings(seven, "2026-07-01T06:00:00Z"))
        assertEquals("In 5 h 20 min", rings(seven, "2026-07-01T01:40:00Z"))
        assertEquals("tomorrow morning is still counted in hours", "In 9 h 30 min", rings(seven, "2026-07-01T21:30:00Z"))
        assertEquals("In 23 h 59 min", rings(seven, "2026-07-01T07:01:00Z"))
        // 2026-07-01 is a Wednesday
        assertEquals("Tomorrow", rings(seven.copy(days = setOf(DayOfWeek.THURSDAY)), "2026-07-01T06:00:00Z"))
        assertEquals("On Sat", rings(seven.copy(days = setOf(DayOfWeek.SATURDAY)), "2026-07-01T06:00:00Z"))
        assertEquals("Off", rings(seven.copy(enabled = false), "2026-07-01T06:00:00Z"))
    }

    @Test fun theAlarmThatRingsFirstLeadsTheList() {
        val now = Instant.parse("2026-07-01T12:00:00Z")
        val morning = Alarm("m", 7, 0)
        val evening = Alarm("e", 19, 30)
        val off = Alarm("o", 12, 5, enabled = false)
        assertEquals("19:30 today comes before 07:00 tomorrow", evening, listOf(morning, evening, off).nextToRing(now, utc))
        assertEquals("a snoozed alarm still rings", "o",
            listOf(morning, off.copy(snoozedUntil = now.toEpochMilli() + 60_000)).nextToRing(now, utc)!!.id)
        assertNull(listOf(off).nextToRing(now, utc))
        assertNull(emptyList<Alarm>().nextToRing(now, utc))
    }

    @Test fun everyHourHasItsPartOfTheDay() {
        assertEquals(DayPart.MORNING, DayPart.of(7))
        assertEquals(DayPart.EVENING, DayPart.of(19))
        assertEquals(DayPart.NIGHT, DayPart.of(0))
        assertEquals(DayPart.AFTERNOON, DayPart.of(12))
        assertEquals("the sun is up from five to six", (5..17).toList(), (0..23).filter { DayPart.of(it).sunny })
    }

    @Test fun everySystemColourReadsOnThePlate() {
        for (colour in com.bunnyos.Accent.choices) {
            val mark = markOnPlate(colour)
            assertTrue("%08X is drawn as %08X".format(colour, mark), contrast(mark, PLATE) >= 3.0)
            if (contrast(colour, PLATE) >= 3.0) assertEquals("a colour that already reads is left alone", colour, mark)
        }
        assertNotEquals("Vanilla is too pale as it is", 0xFFFFDBAD.toInt(), markOnPlate(0xFFFFDBAD.toInt()))
    }

    @Test fun aSoundGoesByItsShortName() {
        assertEquals(listOf("Bunny", "Rooster", "Trumpet", "Robot"), AlarmSound.entries.map { it.label })
    }
}
