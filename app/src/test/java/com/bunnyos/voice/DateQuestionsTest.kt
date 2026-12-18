package com.bunnyos.voice

import com.bunnyos.game.GamesSchedule
import com.bunnyos.occasions.Birthday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Every date here is invented; the birthday is nobody's. */
class DateQuestionsTest {
    private val holidays = listOf(LocalDate.of(2026, 12, 21)..LocalDate.of(2027, 1, 3))

    private fun ask(text: String, on: String, hour: Int = 10, birthday: Birthday? = null, school: GamesSchedule? = null) =
        ActionRouter(now = { LocalDate.parse(on).atTime(hour, 0) }, birthday = { birthday }, school = { school }).route(text)

    private fun said(text: String, on: String, hour: Int = 10, birthday: Birthday? = null, school: GamesSchedule? = null): String {
        val r = ask(text, on, hour, birthday, school)
        assertTrue("'$text' should be answered on the watch but was $r", r is RouteResult.Local)
        r as RouteResult.Local
        assertEquals(text, null, r.effect)
        assertTrue(text, r.whole)
        return r.reply
    }

    @Test fun theQuestionThatFailed() {
        assertEquals("Only 7 days until Christmas!", said("How many days till Christmas?", "2026-12-18"))
        assertEquals("Only 7 sleeps until Christmas!", said("how many sleeps until Christmas", "2026-12-18"))
    }

    @Test fun manyWaysToAsk() {
        for (q in listOf(
            "how many days until christmas", "how many days are left until christmas", "how many days left till christmas day",
            "how many more days to christmas", "how many days is it till christmas", "hey bunny, how many days are there until Christmas please",
            "can you tell me how many days until christmas", "do you know how many days until it's christmas", "how many days before christmas",
            "days until christmas", "how many days until Christmas now", "how many days away is christmas", "how many days til christmas are left",
        )) assertEquals(q, "Only 7 days until Christmas!", said(q, "2026-12-18"))
        for (q in listOf(
            "how long until christmas", "how long is it to christmas", "how far away is christmas", "how many sleeps until santa comes", "how soon is christmas",
            "how long have we got till christmas", "how many sleeps to go until Christmas", "countdown to christmas",
        )) assertEquals(q, "Only 7 sleeps until Christmas!", said(q, "2026-12-18"))
    }

    @Test fun theDayBeforeTheDayItselfAndTheDayAfter() {
        assertEquals("Just one more sleep until Christmas!", said("how many days until christmas", "2026-12-24"))
        assertEquals("It's Christmas today!", said("how many days until christmas", "2026-12-25"))
        assertEquals("364 days until Christmas!", said("how many days until christmas", "2026-12-26"))
    }

    @Test fun isItYet() {
        assertEquals("Not yet! Only 7 sleeps until Christmas!", said("is it Christmas yet?", "2026-12-18"))
        assertEquals("Yes! It's Christmas today!", said("is it christmas today", "2026-12-25"))
        assertEquals("Not yet! Only 7 sleeps until Christmas!", said("is it nearly christmas", "2026-12-18"))
        assertEquals("Not yet! Only 7 sleeps until Christmas!", said("is christmas soon", "2026-12-18"))
        assertEquals("Yes! Just one more sleep until Christmas!", said("is it christmas tomorrow", "2026-12-24"))
        assertEquals("Not tomorrow. Only 2 sleeps until Christmas!", said("is it christmas tomorrow", "2026-12-23"))
        assertEquals("Yes! It's Friday today!", said("is it friday", "2026-12-18"))
    }

    @Test fun acrossTheYearBoundary() {
        assertEquals("Just one more sleep until New Year's Day!", said("how many sleeps until new year", "2026-12-31"))
        assertEquals("It's New Year's Day today!", said("how many days until new year's", "2027-01-01"))
        assertEquals("364 sleeps until New Year's Day!", said("how many sleeps until the new year", "2027-01-02"))
        assertEquals("Only 13 sleeps until New Year's Eve!", said("how many sleeps until new year's eve", "2026-12-18"))
        assertEquals("58 sleeps until Valentine's Day!", said("how many sleeps until valentine's day", "2026-12-18"))
        assertEquals("364 sleeps until Halloween!", said("how long till halloween", "2026-11-01"))
    }

    @Test fun leapYears() {
        assertEquals("365 days until Christmas!", said("how many days until christmas", "2027-12-26"))
        assertEquals("300 days until Christmas!", said("how many days until christmas", "2028-02-29"))
        assertEquals("Only 2 days until Sunday!", said("how many days until sunday", "2028-02-25"))
        val leap = Birthday(29, 2)
        assertEquals("Only 2 sleeps until your birthday!", said("how many sleeps until my birthday", "2028-02-27", birthday = leap))
        assertEquals("Just one more sleep until your birthday!", said("how many sleeps until my birthday", "2027-02-27", birthday = leap))
        assertEquals("It's your birthday today! Hooray!", said("how many sleeps until my birthday", "2027-02-28", birthday = leap))
        // from the 1st of March 2027 to the 29th of February 2028
        assertEquals("365 days until your birthday!", said("how many days until my birthday", "2027-03-01", birthday = leap))
    }

    @Test fun easterInSeveralYears() {
        for ((eve, year) in listOf("2024-03-30" to 2024, "2025-04-19" to 2025, "2026-04-04" to 2026, "2027-03-27" to 2027, "2038-04-24" to 2038)) {
            assertEquals("$year", "Just one more sleep until Easter!", said("how many sleeps until easter", eve))
            assertEquals("$year", "It's Easter today!", said("how many sleeps until easter", LocalDate.parse(eve).plusDays(1).toString()))
        }
        assertEquals("Easter is on Sunday, March 28th. 100 sleeps to go!", said("when is easter", "2026-12-18"))
    }

    @Test fun theBirthdayOnlyWhenAParentSetIt() {
        val b = Birthday(17, 6, 2019)
        assertEquals(RouteResult.Cloud, ask("how many days until my birthday", "2026-06-07"))
        assertEquals("Only 10 days until your birthday!", said("how many days until my birthday", "2026-06-07", birthday = b))
        assertEquals("364 sleeps until your birthday!", said("how many sleeps until my birthday", "2026-06-18", birthday = b))
        assertEquals("Yes! It's your birthday today! Hooray!", said("is it my birthday", "2026-06-17", birthday = b))
        // how far off, never the date itself
        assertEquals("Only 10 sleeps until your birthday!", said("when is my birthday", "2026-06-07", birthday = b))
        assertEquals(RouteResult.Cloud, ask("how many days until your birthday", "2026-06-07", birthday = b))
    }

    @Test fun theWeekendAndDaysOfTheWeek() {
        assertEquals("Just one more sleep until the weekend!", said("how many days until the weekend", "2026-12-18"))
        assertEquals("It's the weekend now!", said("how many sleeps until the weekend", "2026-12-20"))
        assertEquals("Only 6 sleeps until next weekend!", said("how many sleeps until next weekend", "2026-12-20"))
        assertEquals("It's Friday today!", said("how many days until friday", "2026-12-18"))
        assertEquals("Only 7 days until Friday!", said("how many days until next friday", "2026-12-18"))
        assertEquals("Only 3 days until Monday!", said("how many days until monday", "2026-12-18"))
    }

    @Test fun school() {
        val s = GamesSchedule(holidays = holidays)
        assertEquals("It's a school day today!", said("how many sleeps until school", "2026-12-18", school = s))
        assertEquals("17 sleeps until school!", said("how many sleeps until school", "2026-12-18", hour = 16, school = s))
        assertEquals("Only 3 sleeps until the school holidays!", said("how many sleeps until the school holidays", "2026-12-18", school = s))
        assertEquals("It's the school holidays now!", said("how many days until the holidays", "2026-12-25", school = s))
        assertEquals("The school holidays start on Monday, December 21st. Only 3 sleeps to go!", said("when do the school holidays start", "2026-12-18", school = s))
        assertEquals("Yes! Just one more sleep until school!", said("is it a school day tomorrow", "2026-12-17", school = s))
        assertEquals("Not tomorrow. 17 sleeps until school!", said("is it school tomorrow", "2026-12-18", school = s))
        for (q in listOf("how many sleeps until school", "how many days until the school holidays")) assertEquals(q, RouteResult.Cloud, ask(q, "2026-12-18"))
        assertEquals(RouteResult.Cloud, ask("how many days until the holidays", "2027-01-04", school = s))
        for (q in listOf("how far is school", "when does school start")) assertEquals(q, RouteResult.Cloud, ask(q, "2026-12-18", school = s))
    }

    @Test fun tomorrowAndToday() {
        assertEquals("Just one more sleep until tomorrow!", said("how many sleeps until tomorrow", "2026-12-18"))
        assertEquals("Tomorrow is Friday, January 1st.", said("what day is it tomorrow", "2026-12-31"))
        assertEquals("Tomorrow is Tuesday, February 29th.", said("what day is tomorrow", "2028-02-28"))
        assertEquals("Yesterday was Thursday, December 31st.", said("what day was it yesterday", "2027-01-01"))
        for (q in listOf("what day is it", "what's the date", "what's the date today", "what date is it", "tell me what day it is"))
            assertEquals(q, "It is Friday, December 18th.", said(q, "2026-12-18"))
    }

    @Test fun weeksAreCountedWhenAskedFor() {
        assertEquals("2 weeks and 3 days until Christmas!", said("how many weeks until christmas", "2026-12-08"))
        assertEquals("Only 1 week until Christmas!", said("how many weeks until christmas", "2026-12-18"))
        assertEquals("Only 3 sleeps until Christmas!", said("how many weeks until christmas", "2026-12-22"))
    }

    @Test fun anythingElseIsLeftAlone() {
        for (q in listOf(
            "how many days until we go to the moon", "how many presents for christmas", "how long is christmas", "how many days in december",
            "what happens at christmas", "is it nice to have a birthday", "how many hours until christmas", "tell me about easter",
        )) assertEquals(q, RouteResult.Cloud, ask(q, "2026-12-18", birthday = Birthday(17, 6)))
        // still the weather, the timer and the steps
        assertEquals(LocalEffect.OpenPage("weather"), (ask("is it raining", "2026-12-18") as RouteResult.Local).effect)
        assertEquals(LocalEffect.OpenPage("timer"), (ask("countdown", "2026-12-18") as RouteResult.Local).effect)
        assertEquals(LocalEffect.OpenPage("steps"), (ask("how many steps today", "2026-12-18") as RouteResult.Local).effect)
        assertFalse((ask("tell me a joke", "2026-12-18") as RouteResult.Local).whole)
    }
}
