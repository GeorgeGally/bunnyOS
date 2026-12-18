package com.bunnyos.occasions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Every date and name here is invented for the test. */
class OccasionTouchesTest {
    private fun on(y: Int, m: Int, d: Int, birthday: Birthday? = null) = Occasions.on(LocalDate.of(y, m, d), birthday)!!

    @Test fun theBirthdayGreetingSaysTheAgeOnlyWhenAYearWasEntered() {
        val known = on(2027, 6, 17, Birthday(17, 6, 2019))
        assertEquals("Happy birthday, Zubi! You are 8 today!", OccasionLines.greeting(known, "Zubi"))
        assertEquals("8 today!", OccasionLines.secret(known, LocalTime.NOON))
        val unknown = on(2027, 6, 17, Birthday(17, 6))
        assertEquals("Happy birthday! Hip hip hooray!", OccasionLines.greeting(unknown, null))
        assertNull(OccasionLines.secret(unknown, LocalTime.NOON))
        assertFalse(OccasionLines.greeting(unknown, " ")!!.contains(","))
    }

    @Test fun onlyTheDaysThemselvesAreGreeted() {
        assertNull(OccasionLines.headline(on(2026, 12, 18)))
        assertNull(OccasionLines.greeting(on(2026, 12, 18), "Zubi"))
        assertEquals("Christmas Eve!", OccasionLines.headline(on(2026, 12, 24)))
        assertEquals("Merry Christmas!", OccasionLines.headline(on(2026, 12, 25)))
        assertNull(OccasionLines.headline(on(2026, 12, 26)))
        // Easter 2027 is the 28th of March: Good Friday is dressed up but has no hello of its own
        assertNull(OccasionLines.headline(on(2027, 3, 26)))
        assertEquals("Happy Easter!", OccasionLines.headline(on(2027, 3, 28)))
        assertEquals("Happy New Year, Zubi! Hello, 2027!", OccasionLines.greeting(on(2027, 1, 1), "Zubi"))
        assertEquals("It's New Year's Eve! Goodbye, 2026!", OccasionLines.greeting(on(2026, 12, 31), null))
    }

    @Test fun theHatCountsSleepsAndTheLastHoursOfTheYear() {
        assertEquals("7 sleeps to go!", OccasionLines.secret(on(2026, 12, 18), LocalTime.NOON))
        assertEquals("1 sleep to go!", OccasionLines.secret(on(2026, 12, 24), LocalTime.NOON))
        assertNull(OccasionLines.secret(on(2026, 12, 25), LocalTime.NOON))
        val eve = on(2026, 12, 31)
        assertEquals("12 hours to 2027!", OccasionLines.secret(eve, LocalTime.NOON))
        assertEquals("1 hour to 2027!", OccasionLines.secret(eve, LocalTime.of(22, 45)))
        assertEquals("10 minutes to 2027!", OccasionLines.secret(eve, LocalTime.of(23, 50)))
        assertEquals("1 minute to 2027!", OccasionLines.secret(eve, LocalTime.of(23, 58, 50)))
        assertEquals("9", OccasionLines.secret(eve, LocalTime.of(23, 59, 51)))
    }

    @Test fun threeQuickTapsOnTheHatSetOffTheSurprise() {
        val taps = HatTaps()
        assertFalse(taps.tap(0, true))
        assertFalse(taps.tap(400, true))
        assertTrue(taps.tap(800, true))
        // it starts counting again afterwards
        assertFalse(taps.tap(1000, true))
        // a tap anywhere else, or taps too far apart, do not count
        assertFalse(taps.tap(1200, false))
        assertFalse(taps.tap(1400, true))
        assertFalse(taps.tap(1600, true))
        assertFalse(taps.tap(9000, true))
        assertFalse(taps.tap(9300, true))
        assertTrue(taps.tap(9600, true))
        assertTrue(HatTaps.onHat(0f, -.7f))
        assertFalse(HatTaps.onHat(0f, 0f))
        assertFalse(HatTaps.onHat(.8f, -.7f))
    }

    @Test fun eggsFoundTodayAreKeptAndYesterdaysHideAgain() {
        val day = LocalDate.of(2027, 3, 24)
        val kept = EggHunt.encode(setOf("clock", "friend", "elsewhere"), day)
        assertEquals(setOf("clock", "friend"), EggHunt.parse(kept, day))
        assertEquals(emptySet<String>(), EggHunt.parse(kept, day.plusDays(1)))
        for (odd in listOf(null, "", "nonsense", "2027-03-24", "a|b|c")) assertEquals(emptySet<String>(), EggHunt.parse(odd, day))
        val some = EggHunt.State(true, setOf("clock"))
        assertTrue(some.hides("friend"))
        assertFalse(some.hides("clock"))
        assertFalse(some.hides("music"))
        assertFalse(some.all)
        assertTrue(EggHunt.State(true, EggHunt.PAGES.toSet()).all)
        assertFalse(EggHunt.NONE.hides("friend"))
        assertFalse(EggHunt.NONE.all)
    }

    @Test fun theParentsSettingsAreReadAndKeptTheSameWay() {
        val full = OccasionConfig.parse("""{"enabled":false,"birthday":{"day":17,"month":6,"year":2019}}""")
        assertEquals(OccasionConfig(false, Birthday(17, 6, 2019)), full)
        assertEquals(full, OccasionConfig.parse(OccasionConfig.encode(full)))
        val noYear = OccasionConfig.parse("""{"enabled":true,"birthday":{"day":29,"month":2,"year":null}}""")
        assertEquals(OccasionConfig(true, Birthday(29, 2)), noYear)
        assertEquals(noYear, OccasionConfig.parse(OccasionConfig.encode(noYear)))
        // nothing saved, nonsense, or a day that is not in the calendar: the calendar's days stay on and no birthday is known
        for (odd in listOf(null, "", "nonsense", "{}", """{"birthday":null}""", """{"birthday":{"day":31,"month":6}}""", """{"birthday":"17 June"}"""))
            assertEquals(odd, OccasionConfig.DEFAULT, OccasionConfig.parse(odd))
    }
}
