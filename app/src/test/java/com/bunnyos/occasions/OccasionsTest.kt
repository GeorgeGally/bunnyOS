package com.bunnyos.occasions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Every date here is invented for the test. */
class OccasionsTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    private fun what(y: Int, m: Int, d: Int, birthday: Birthday? = null) = Occasions.on(day(y, m, d), birthday)?.occasion

    @Test fun easterSundayForSeveralYears() {
        val known = mapOf(
            2019 to day(2019, 4, 21), 2024 to day(2024, 3, 31), 2025 to day(2025, 4, 20), 2026 to day(2026, 4, 5),
            2027 to day(2027, 3, 28), 2028 to day(2028, 4, 16), 2030 to day(2030, 4, 21), 2038 to day(2038, 4, 25),
            // the earliest and latest Easter there can be
            2285 to day(2285, 3, 22), 1943 to day(1943, 4, 25),
        )
        for ((year, sunday) in known) assertEquals("Easter $year", sunday, Occasions.easter(year))
    }

    @Test fun easterRunsFromGoodFridayToEasterMonday() {
        // Easter 2027 is the 28th of March
        assertNull(what(2027, 3, 25))
        assertEquals(Occasion.EASTER, what(2027, 3, 26))
        assertEquals(Occasion.EASTER, what(2027, 3, 28))
        assertEquals(Occasion.EASTER, what(2027, 3, 29))
        assertNull(what(2027, 3, 30))
        assertTrue(Occasions.isEasterSunday(day(2027, 3, 28)))
        assertFalse(Occasions.isEasterSunday(day(2027, 3, 29)))
    }

    @Test fun eggHuntRunsThroughEasterWeek() {
        assertFalse(Occasions.eggHunt(day(2027, 3, 21)))
        assertTrue(Occasions.eggHunt(day(2027, 3, 22)))
        assertTrue(Occasions.eggHunt(day(2027, 3, 29)))
        assertFalse(Occasions.eggHunt(day(2027, 3, 30)))
    }

    @Test fun christmasAndItsRunUp() {
        assertNull(what(2026, 11, 30))
        assertEquals(Occasion.FESTIVE, what(2026, 12, 1))
        assertEquals(Occasion.FESTIVE, what(2026, 12, 23))
        assertEquals(Occasion.CHRISTMAS, what(2026, 12, 24))
        assertEquals(Occasion.CHRISTMAS, what(2026, 12, 25))
        assertEquals(Occasion.CHRISTMAS, what(2026, 12, 26))
        assertNull(what(2026, 12, 27))
    }

    @Test fun sleepsToChristmasCountDown() {
        assertEquals(24, Occasions.on(day(2026, 12, 1))!!.sleepsToChristmas)
        assertEquals(1, Occasions.on(day(2026, 12, 24))!!.sleepsToChristmas)
        assertNull(Occasions.on(day(2026, 12, 25))!!.sleepsToChristmas)
        assertNull(Occasions.on(day(2026, 12, 26))!!.sleepsToChristmas)
    }

    @Test fun newYearCrossesTheYearBoundary() {
        assertNull(what(2026, 12, 30))
        val eve = Occasions.on(day(2026, 12, 31))!!
        assertEquals(Occasion.NEW_YEAR, eve.occasion)
        assertTrue(eve.isNewYearsEve)
        assertEquals(2027, eve.newYear)
        val first = Occasions.on(day(2027, 1, 1))!!
        assertEquals(Occasion.NEW_YEAR, first.occasion)
        assertFalse(first.isNewYearsEve)
        assertEquals(2027, first.newYear)
        assertNull(what(2027, 1, 2))
    }

    @Test fun halloweenAndValentines() {
        assertEquals(Occasion.HALLOWEEN, what(2027, 10, 31))
        assertNull(what(2027, 10, 30))
        assertEquals(Occasion.VALENTINES, what(2027, 2, 14))
        assertNull(what(2027, 2, 15))
    }

    @Test fun birthdayToday() {
        val born = Birthday.of(17, 6, 2019)!!
        val today = Occasions.on(day(2027, 6, 17), born)!!
        assertEquals(Occasion.BIRTHDAY, today.occasion)
        assertEquals(8, today.age)
        assertNull(Occasions.on(day(2027, 6, 16), born))
        assertNull(Occasions.on(day(2027, 6, 18), born))
    }

    @Test fun birthdayWithoutAYearHasNoAge() {
        val today = Occasions.on(day(2027, 6, 17), Birthday.of(17, 6)!!)!!
        assertEquals(Occasion.BIRTHDAY, today.occasion)
        assertNull(today.age)
    }

    @Test fun birthdayComesBeforeTheCalendar() {
        assertEquals(Occasion.BIRTHDAY, what(2026, 12, 25, Birthday.of(25, 12)))
        assertEquals(Occasion.BIRTHDAY, what(2026, 12, 9, Birthday.of(9, 12)))
        assertEquals(Occasion.FESTIVE, what(2026, 12, 10, Birthday.of(9, 12)))
    }

    @Test fun leapDayBirthday() {
        val born = Birthday.of(29, 2, 2020)!!
        // a leap year keeps the day itself
        assertEquals(Occasion.BIRTHDAY, what(2028, 2, 29, born))
        assertNull(what(2028, 2, 28, born))
        assertEquals(8, Occasions.on(day(2028, 2, 29), born)!!.age)
        // other years keep it on the 28th, and not on the first of March
        assertEquals(Occasion.BIRTHDAY, what(2027, 2, 28, born))
        assertNull(what(2027, 3, 1, born))
        assertEquals(7, Occasions.on(day(2027, 2, 28), born)!!.age)
    }

    @Test fun ageNeedsABelievableYear() {
        // born this year, or "born" in the future: no age
        assertNull(Occasions.on(day(2027, 6, 17), Birthday.of(17, 6, 2027)!!)!!.age)
        assertNull(Occasions.on(day(2027, 6, 17), Birthday.of(17, 6, 2030)!!)!!.age)
    }

    @Test fun onlyRealDaysAreBirthdays() {
        assertNull(Birthday.of(31, 4))
        assertNull(Birthday.of(30, 2))
        assertNull(Birthday.of(0, 5))
        assertNull(Birthday.of(5, 13))
        assertNull(Birthday.of(5, 5, 1800))
        assertEquals(Birthday(29, 2, null), Birthday.of(29, 2))
    }

    @Test fun ordinaryDaysAreOrdinary() {
        assertNull(what(2027, 7, 8))
        assertNull(what(2027, 7, 8, Birthday.of(17, 6, 2019)))
    }
}
