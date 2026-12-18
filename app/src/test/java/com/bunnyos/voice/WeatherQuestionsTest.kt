package com.bunnyos.voice

import com.bunnyos.weather.DayForecast
import com.bunnyos.weather.Forecast
import com.bunnyos.weather.WeatherTopic
import com.bunnyos.weather.WeatherUiState
import com.bunnyos.weather.WeatherWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Every forecast here is invented. The 16th of December 2026 is a Wednesday. */
class WeatherQuestionsTest {
    private val wednesday = LocalDate.of(2026, 12, 16)
    private val zone = ZoneId.systemDefault()

    private fun millis(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    private val days = listOf(
        DayForecast(wednesday, 3, 28, 22, 10),
        DayForecast(wednesday.plusDays(1), 0, 27, 21, 40),
        DayForecast(wednesday.plusDays(2), 63, 25, 20, 90),
        DayForecast(wednesday.plusDays(3), 0, 33, 24, 5),
        DayForecast(wednesday.plusDays(4), 2, 29, 23, null),
        DayForecast(wednesday.plusDays(5), 95, 26, 22, 80),
        DayForecast(wednesday.plusDays(6), 73, 1, -3, 70),
    )
    private val state = WeatherUiState(Forecast(26, 3, true, days, wednesday), millis(wednesday.atTime(9, 0)))

    private fun route(text: String, at: LocalDateTime = wednesday.atTime(10, 0), weather: WeatherUiState = state) =
        ActionRouter(now = { at }, weather = { weather }).route(text)

    private fun check(text: String, line: String, day: LocalDate?, at: LocalDateTime = wednesday.atTime(10, 0), weather: WeatherUiState = state) =
        assertEquals(text, RouteResult.Local(line, LocalEffect.OpenWeather(day), whole = true), route(text, at, weather))

    private fun day(text: String) = WeatherQuestions.parse(SpeechText.clean(text))?.day
    private fun topic(text: String) = WeatherQuestions.parse(SpeechText.clean(text))?.topic

    @Test fun theQuestionThatFailed() =
        check("What's the weather tomorrow?", "Tomorrow looks sunny, 21 to 27 degrees, with maybe a bit of rain.", wednesday.plusDays(1))

    @Test fun whichDay() {
        for (q in listOf("what's the weather tomorrow", "tomorrow's weather", "what is tomorrow's weather going to be like", "weather for tomorrow",
            "will it rain tomorrow morning", "is tomorrow going to be hot", "will tomorrow be sunny", "hey bunny, can you tell me the weather for tomorrow please",
            "how's the weather looking tomorrow", "what will the weather be like tomorrow", "show me the weather tomorrow", "how hot will it be tomorrow"))
            assertEquals(q, SpokenDay.Ahead(1), day(q))
        for (q in listOf("what's the weather the day after tomorrow", "will it rain the day after tomorrow", "weather in two days")) assertEquals(q, SpokenDay.Ahead(2), day(q))
        for (q in listOf("what's the weather later", "will it rain later on", "is it going to rain tonight", "what's the weather this afternoon")) assertEquals(q, SpokenDay.Ahead(0), day(q))
        for (q in listOf("what's the weather on Friday", "will it rain this Friday", "Friday's weather", "what's the weather like on Friday afternoon"))
            assertEquals(q, SpokenDay.Weekday(DayOfWeek.FRIDAY), day(q))
        assertEquals(SpokenDay.Weekday(DayOfWeek.FRIDAY, next = true), day("what's the weather next Friday"))
        for (q in listOf("what's the weather this weekend", "will it rain at the weekend", "is it going to be sunny on the weekend", "weekend weather"))
            assertEquals(q, SpokenDay.Weekend(), day(q))
        assertEquals(SpokenDay.Weekend(next = true), day("what's the weather next weekend"))
    }

    @Test fun datesOfTheDay() {
        val friday = wednesday.plusDays(2); val saturday = wednesday.plusDays(3); val sunday = wednesday.plusDays(4)
        assertEquals(listOf(friday), SpokenDay.Weekday(DayOfWeek.FRIDAY).dates(wednesday))
        assertEquals(listOf(friday), SpokenDay.Weekday(DayOfWeek.FRIDAY).dates(friday))
        assertEquals(listOf(friday.plusDays(7)), SpokenDay.Weekday(DayOfWeek.FRIDAY, next = true).dates(friday))
        for (d in listOf(wednesday, saturday)) assertEquals(listOf(saturday, sunday), SpokenDay.Weekend().dates(d))
        assertEquals(listOf(sunday), SpokenDay.Weekend().dates(sunday))
        assertEquals(listOf(LocalDate.of(2027, 1, 1)), SpokenDay.Ahead(1).dates(LocalDate.of(2026, 12, 31)))
    }

    @Test fun whatIsAsked() {
        for (q in listOf("will it rain tomorrow", "do I need an umbrella", "will it be wet on friday", "should I take my umbrella tomorrow", "is it going to rain")) assertEquals(q, WeatherTopic.RAIN, topic(q))
        for (q in listOf("is it going to be hot", "will it be warm tomorrow")) assertEquals(q, WeatherTopic.HOT, topic(q))
        for (q in listOf("do I need a coat", "will it be cold tomorrow")) assertEquals(q, WeatherTopic.COLD, topic(q))
        assertEquals(WeatherTopic.SNOW, topic("is it going to snow tomorrow"))
        assertEquals(WeatherTopic.GENERAL, topic("will it be windy tomorrow"))
    }

    @Test fun answers() {
        check("what's the weather on friday", "Friday looks rainy, 20 to 25 degrees.", wednesday.plusDays(2))
        check("what's the weather this weekend", "Saturday looks sunny, 24 to 33 degrees. Sunday looks sunny with some clouds, 23 to 29 degrees.", wednesday.plusDays(3))
        check("what's the weather later", "Today looks cloudy, 22 to 28 degrees.", wednesday)
        check("will it rain tomorrow", "Maybe a little rain tomorrow. Take an umbrella, just in case!", wednesday.plusDays(1))
        check("will it rain on friday", "Yes, it looks like rain on Friday. Take an umbrella!", wednesday.plusDays(2))
        check("do I need an umbrella", "No rain, I think! Today looks cloudy, 22 to 28 degrees.", wednesday)
        check("is it going to be hot", "It looks nice and warm today, up to 28 degrees.", wednesday)
        check("will it be hot this weekend", "Yes, it looks hot on Saturday, up to 33 degrees!", wednesday.plusDays(3))
        check("will it be cold on tuesday", "Yes, it looks chilly on Tuesday, only up to 1 degree. Wrap up warm!", wednesday.plusDays(6))
        check("what's the weather on tuesday", "Tuesday looks snowy, minus 3 to 1 degree.", wednesday.plusDays(6))
        check("will it snow on tuesday", "Yes! Tuesday looks snowy, minus 3 to 1 degree.", wednesday.plusDays(6))
        check("will it be sunny on friday", "Not so sunny. Friday looks rainy, 20 to 25 degrees.", wednesday.plusDays(2))
    }

    @Test fun nothingToTellFrom() {
        check("what's the weather tomorrow", WeatherWords.NO_FORECAST, wednesday.plusDays(1), weather = WeatherUiState())
        // two days on, the old forecast still has the day but is not trusted
        check("what's the weather tomorrow", WeatherWords.NO_FORECAST, wednesday.plusDays(3), at = wednesday.plusDays(2).atTime(10, 0))
        check("what's the weather next wednesday", WeatherWords.TOO_FAR, null)
    }

    @Test fun yesterdaysForecastKnowsWhatTomorrowIs() =
        check("what's the weather tomorrow", "Tomorrow looks rainy, 20 to 25 degrees.", wednesday.plusDays(2), at = wednesday.plusDays(1).atTime(8, 0))

    @Test fun theDayIsTheOneWhereTheForecastIsFor() {
        val ahead = state.copy(forecast = state.forecast!!.copy(localDate = wednesday.plusDays(1)))
        check("what's the weather tomorrow", "Tomorrow looks rainy, 20 to 25 degrees.", wednesday.plusDays(2), weather = ahead)
    }

    @Test fun rightNowStaysAsItWas() {
        for (q in listOf("what's the weather", "what is the weather today", "is it raining", "is it hot outside", "what's the weather like now", "weather forecast", "what is the weather going to be"))
            assertEquals(q, LocalEffect.OpenPage("weather"), (route(q) as RouteResult.Local).effect)
    }

    @Test fun anythingElseIsLeftAlone() {
        for (q in listOf("what's the weather in paris tomorrow", "what are we doing tomorrow", "will it be fun tomorrow", "why does it rain", "is it going to be my turn",
            "do I need a ticket tomorrow", "what's for lunch on friday", "wear a crown to the party tomorrow")) {
            assertNull(q, WeatherQuestions.parse(SpeechText.clean(q)))
            assertEquals(q, RouteResult.Cloud, route(q))
        }
        assertEquals("Tomorrow is Thursday, December 17th.", (route("what day is it tomorrow") as RouteResult.Local).reply)
        assertTrue((route("set an alarm for 7 am tomorrow") as RouteResult.Local).effect is LocalEffect.SetAlarm)
    }

    @Test fun thePageOpensOnThatDay() =
        assertEquals(Destination("weather", weatherDay = wednesday), EffectMap.destination(LocalEffect.OpenWeather(wednesday)))
}
