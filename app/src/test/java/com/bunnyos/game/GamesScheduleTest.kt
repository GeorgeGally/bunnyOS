package com.bunnyos.game

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** 18 December 2026 is a Friday. */
class GamesScheduleTest {
    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val defaults = GamesSchedule()
    private fun at(local: String, zone: ZoneId = amsterdam): ZonedDateTime = LocalDateTime.parse(local).atZone(zone)
    private fun GamesSchedule.why(local: String) = block(at(local))?.why
    private fun GamesSchedule.says(local: String) = block(at(local))!!.lines().let { "${it.first} ${it.second}" }

    @After fun reset() {
        GamesCurfew.use(null)
        GamesCurfew.clock = { ZonedDateTime.now() }
        GamesCurfew.closeGames = { GamesWorld.close() }
        SkiWorld.game.goHome()
    }

    @Test fun bedtimeStartsAtSevenAndEndsAtEight() {
        assertNull(defaults.why("2026-12-18T18:59:59"))
        assertEquals(Asleep.BEDTIME, defaults.why("2026-12-18T19:00:00"))
        assertEquals(Asleep.BEDTIME, defaults.why("2026-12-19T07:59:59"))
        assertNull(defaults.why("2026-12-19T08:00:00"))
    }

    @Test fun bedtimeRunsAcrossMidnight() {
        for (t in listOf("2026-12-18T23:59:59", "2026-12-19T00:00:00", "2026-12-19T03:00:00")) {
            assertEquals(Asleep.BEDTIME, defaults.why(t))
            assertEquals(LocalDateTime.parse("2026-12-19T08:00"), defaults.block(at(t))!!.opens)
        }
    }

    @Test fun bedtimeWithinOneDay() {
        val nap = defaults.copy(bedStart = LocalTime.of(0, 0), bedEnd = LocalTime.of(9, 0), schoolDays = emptySet())
        assertEquals(Asleep.BEDTIME, nap.why("2026-12-18T00:00:00"))
        assertNull(nap.why("2026-12-18T09:00:00"))
        assertNull(nap.why("2026-12-18T23:59:59"))
    }

    @Test fun schoolHours() {
        assertNull(defaults.why("2026-12-18T08:29:59"))
        assertEquals(Asleep.SCHOOL, defaults.why("2026-12-18T08:30:00"))
        assertEquals(Asleep.SCHOOL, defaults.why("2026-12-18T14:29:59"))
        assertNull(defaults.why("2026-12-18T14:30:00"))
    }

    @Test fun weekendsHaveBedtimeButNoSchool() {
        for (d in listOf("2026-12-19", "2026-12-20")) {
            assertNull(defaults.why("${d}T11:00"))
            assertEquals(Asleep.BEDTIME, defaults.why("${d}T20:00"))
        }
        assertEquals(Asleep.SCHOOL, defaults.why("2026-12-21T11:00"))
        assertEquals(Asleep.SCHOOL, defaults.copy(schoolDays = setOf(DayOfWeek.SATURDAY)).why("2026-12-19T11:00"))
    }

    @Test fun holidaysSkipSchoolOnly() {
        val off = defaults.copy(holidays = listOf(LocalDate.parse("2026-12-21")..LocalDate.parse("2026-12-23")))
        assertEquals(Asleep.SCHOOL, off.why("2026-12-18T11:00"))
        for (d in 21..23) assertNull(off.why("2026-12-${d}T11:00"))
        assertEquals(Asleep.BEDTIME, off.why("2026-12-22T20:00"))
        assertEquals(Asleep.SCHOOL, off.why("2026-12-24T11:00"))
    }

    private fun off(from: String, to: String) = defaults.copy(holidays = listOf(LocalDate.parse(from)..LocalDate.parse(to)))

    @Test fun aHolidayOfOneDay() {
        val off = off("2026-12-22", "2026-12-22")
        for ((day, why) in listOf(21 to Asleep.SCHOOL, 22 to null, 23 to Asleep.SCHOOL)) assertEquals(why, off.why("2026-12-${day}T08:30"))
        assertNull(off.why("2026-12-22T14:29:59"))
    }

    @Test fun aHolidayOverAWeekendThatEndsMidWeek() {
        val off = off("2026-12-18", "2026-12-23")
        assertEquals(Asleep.SCHOOL, off.why("2026-12-17T11:00"))
        for (d in 18..23) {
            assertNull(off.why("2026-12-${d}T11:00"))
            assertEquals(Asleep.BEDTIME, off.why("2026-12-${d}T19:00"))
        }
        assertEquals(Asleep.SCHOOL, off.why("2026-12-24T08:30"))
    }

    @Test fun aHolidayNeverSaysSchool() {
        // bedtime runs into what would be school hours, all the way round the clock
        val off = off("2026-12-18", "2026-12-20").copy(bedEnd = LocalTime.of(9, 0))
        var t = at("2026-12-18T00:00")
        while (t.dayOfMonth < 21) {
            off.block(t)?.let { b ->
                assertEquals(Asleep.BEDTIME, b.why)
                assertFalse("$t", b.lines().toList().any { "school" in it })
            }
            t = t.plusMinutes(30)
        }
        assertEquals("Games are asleep until 9 in the morning", off.says("2026-12-18T08:45"))
    }

    @Test fun theWatchsOwnDateEndsAHoliday() {
        // Monday 08:30 in Auckland is still Sunday in Amsterdam
        val off = off("2026-12-18", "2026-12-20")
        val moment = at("2026-12-21T08:30", ZoneId.of("Pacific/Auckland"))
        assertEquals(Asleep.SCHOOL, off.block(moment)?.why)
        val friday = off("2026-12-18", "2026-12-18")
        assertNull(friday.block(at("2026-12-18T08:30", ZoneId.of("Pacific/Auckland"))))
        assertEquals(Asleep.SCHOOL, friday.block(at("2026-12-17T14:00", ZoneId.of("America/Los_Angeles")))?.why)
    }

    /** What the server sends for "On school holidays now", and for school hours switched off. */
    @Test fun holidayNowAndNoSchoolHours() {
        fun answer(days: String, holidays: String) = GamesSchedule.parse(
            """{"enabled":true,"bedtime":{"start":"19:00","end":"08:00"},"school":{"days":$days,"start":"08:30","end":"14:30"},"holidays":$holidays,"allowUntil":0}""")!!
        val open = answer("[1,2,3,4,5]", """[{"from":"2000-01-01","to":"9999-12-31"}]""")
        val back = answer("[1,2,3,4,5]", """[{"from":"2000-01-01","to":"2027-01-03"}]""")
        val none = answer("[]", "[]")
        for (s in listOf(open, back, none)) {
            assertNull(s.why("2026-12-18T11:00"))
            assertEquals("Games are asleep until 8 in the morning", s.says("2026-12-18T19:00"))
        }
        assertEquals(Asleep.SCHOOL, back.why("2027-01-04T08:30"))
        for (s in listOf(open, none)) assertNull(s.why("2027-01-04T08:30"))
    }

    @Test fun switchedOff() = assertNull(defaults.copy(limited = false).why("2026-12-18T23:00"))

    @Test fun aParentsHour() {
        val from = at("2026-12-18T19:30")
        val ends = from.plusHours(1).toInstant().toEpochMilli()
        val open = defaults.copy(allowUntil = ends)
        assertNull(open.block(from))
        assertNull(open.block(from.plusMinutes(59)))
        assertEquals(Asleep.BEDTIME, open.block(from.plusHours(1))?.why)
        // the watch's clock turned back does not stretch the hour
        assertEquals(Asleep.BEDTIME, open.block(from.minusDays(1).plusMinutes(5))?.why)
    }

    @Test fun theWatchsOwnTimeZoneDecides() {
        // 17:30 UTC: evening in Athens, afternoon in London
        val moment = ZonedDateTime.parse("2026-12-18T17:30:00Z")
        assertNotNull(defaults.block(moment.withZoneSameInstant(ZoneId.of("Europe/Athens"))))
        assertNull(defaults.block(moment.withZoneSameInstant(ZoneId.of("Europe/London"))))
    }

    @Test fun theNightTheClocksChange() {
        for (t in listOf("2026-03-29T01:59:59", "2026-03-29T03:00:00", "2026-10-25T02:30:00")) assertEquals(Asleep.BEDTIME, defaults.why(t))
        assertNull(defaults.why("2026-03-29T08:00:00"))
        assertNull(defaults.why("2026-10-25T08:00:00"))
    }

    @Test fun openingSkipsWindowsThatTouch() {
        val straight = defaults.copy(bedEnd = LocalTime.of(8, 30))
        assertEquals(LocalDateTime.parse("2026-12-18T14:30"), straight.block(at("2026-12-18T07:00"))!!.opens)
        assertEquals("Games are asleep until 2:30 in the afternoon", straight.says("2026-12-18T07:00"))
        val long = defaults.copy(schoolEnd = LocalTime.of(19, 0))
        assertEquals("Games open at 8 in the morning", long.says("2026-12-18T10:00"))
        val never = defaults.copy(bedStart = LocalTime.of(14, 30), bedEnd = LocalTime.of(8, 30), schoolDays = DayOfWeek.entries.toSet())
        assertNull(never.block(at("2026-12-18T10:00"))!!.opens)
        assertEquals("Games are asleep", never.says("2026-12-18T10:00"))
    }

    @Test fun words() {
        assertEquals("Games are asleep until 8 in the morning", defaults.says("2026-12-18T19:00"))
        assertEquals("Games open after school at 2:30", defaults.says("2026-12-18T09:00"))
        assertEquals("Games open after school at 2:05", defaults.copy(schoolEnd = LocalTime.of(14, 5)).says("2026-12-18T09:00"))
    }

    private val answer = """{"enabled":true,"bedtime":{"start":"18:30","end":"07:15"},"school":{"days":[1,5],"start":"09:00","end":"14:30"},
        "holidays":[{"from":"2026-12-21","to":"2027-01-01"}],"allowUntil":1797601462000}"""

    @Test fun readsTheServersAnswer() = assertEquals(
        GamesSchedule(true, LocalTime.of(18, 30), LocalTime.of(7, 15), setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), LocalTime.of(9, 0), LocalTime.of(14, 30),
            listOf(LocalDate.parse("2026-12-21")..LocalDate.parse("2027-01-01")), 1797601462000L),
        GamesSchedule.parse(answer))

    @Test fun anOddAnswerIsNoAnswer() {
        for (raw in listOf("", "{}", "<html>", answer.replace("18:30", "25:00"), answer.replace("[1,5]", "[9]"), answer.replace("\"enabled\":true,", "")))
            assertNull(raw, GamesSchedule.parse(raw))
    }

    @Test fun theDefaultsAreTheServersDefaults() = assertEquals(defaults, GamesSchedule.parse(
        """{"enabled":true,"bedtime":{"start":"19:00","end":"08:00"},"school":{"days":[1,2,3,4,5],"start":"08:30","end":"14:30"},"holidays":[],"allowUntil":0}"""))

    @Test fun aGameUnderWayIsClosedWhenTheCurfewBegins() {
        var now = at("2026-12-18T18:59:59")
        var closed = 0
        GamesCurfew.clock = { now }
        // the other games need a real watch's graphics
        GamesCurfew.closeGames = { closed++; SkiWorld.game.goHome() }
        GamesCurfew.use(defaults)
        assertNull(GamesCurfew.refusal())
        GamesWorld.show(GamesWorld.SKI)
        SkiWorld.game.start()
        assertTrue(GamesWorld.playing())
        now = at("2026-12-18T19:00"); GamesCurfew.refresh(); GamesCurfew.refresh()
        assertEquals(1, closed)
        assertFalse(GamesWorld.playing())
        assertFalse(GamesWorld.locked())
        assertNull(GamesWorld.vertical())
        GamesWorld.scroll(1, fromSwipe = true)
        assertEquals(GamesWorld.SKI, GamesWorld.page)
        assertEquals("Games are asleep until 8 in the morning.", GamesCurfew.refusal())
        now = at("2026-12-19T08:00"); GamesCurfew.refresh()
        assertNull(GamesCurfew.block)
        assertFalse("nothing is still running in the morning", GamesWorld.playing())
        assertNotNull(GamesWorld.vertical())
    }
}
