package com.bunnyos.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class OpenMeteoTest {
    private val sample = """
        {"latitude":1.2897,"longitude":103.8501,"timezone":"Asia/Singapore",
         "current":{"time":"2026-12-10T14:00","interval":900,"temperature_2m":30.6,"weather_code":63,"is_day":1},
         "daily":{"time":["2026-12-10","2026-12-11","2026-12-12"],
                  "weather_code":[63,0,95],
                  "temperature_2m_max":[31.4,32.5,29.6],
                  "temperature_2m_min":[25.2,25.8,24.4],
                  "precipitation_probability_max":[85,null,70]}}
    """.trimIndent()

    @Test
    fun parsesCurrentConditions() {
        val forecast = OpenMeteo.parse(sample)
        assertEquals(31, forecast.temperature)
        assertEquals(63, forecast.code)
        assertTrue(forecast.isDay)
        assertEquals(Sky.RAIN, forecast.sky)
    }

    @Test
    fun todayIsTheForecastPlacesDate() {
        assertEquals(LocalDate.of(2026, 12, 10), OpenMeteo.parse(sample).localDate)
    }

    @Test
    fun parsesDailyHighsLowsAndRainChance() {
        val days = OpenMeteo.parse(sample).days
        assertEquals(3, days.size)
        assertEquals(LocalDate.of(2026, 12, 11), days[1].date)
        assertEquals(33, days[1].high)
        assertEquals(26, days[1].low)
        assertEquals(85, days[0].rainChance)
        assertNull(days[1].rainChance)
        assertEquals(Sky.STORM, days[2].sky)
    }

    @Test
    fun upcomingSkipsTodayAndOlderDays() {
        val forecast = OpenMeteo.parse(sample)
        val upcoming = forecast.upcoming(LocalDate.of(2026, 12, 11))
        assertEquals(listOf(LocalDate.of(2026, 12, 12)), upcoming.map { it.date })
        assertEquals(33, forecast.day(LocalDate.of(2026, 12, 11))!!.high)
    }

    @Test
    fun rainChanceIsOptional() {
        val forecast = OpenMeteo.parse(sample.replace(Regex(""",\s*"precipitation_probability_max":\[[^]]*]"""), ""))
        assertNull(forecast.days[0].rainChance)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingCurrent() {
        OpenMeteo.parse("""{"daily":{"time":["2026-12-10"],"weather_code":[0],"temperature_2m_max":[1],"temperature_2m_min":[0]}}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedDailyArrays() {
        OpenMeteo.parse(sample.replace("\"weather_code\":[63,0,95]", "\"weather_code\":[63,0]"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNullCodes() {
        OpenMeteo.parse(sample.replace("\"weather_code\":[63,0,95]", "\"weather_code\":[63,null,95]"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsGarbage() {
        OpenMeteo.parse("<html>offline</html>")
    }

    @Test
    fun urlUsesConfiguredLocationAndNoKey() {
        val url = OpenMeteo.url(1.2897, 103.8501)
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?latitude=1.2897&longitude=103.8501"))
        assertTrue(url.contains("forecast_days=7"))
        assertTrue(!url.contains("key"))
    }
}

class WeatherModelTest {
    @Test
    fun mapsWmoCodesToCharacters() {
        assertEquals(Sky.SUN, skyFor(0, true))
        assertEquals(Sky.SUN, skyFor(1, true))
        assertEquals(Sky.MOON, skyFor(0, false))
        assertEquals(Sky.PEEK_SUN, skyFor(2, true))
        assertEquals(Sky.PEEK_MOON, skyFor(2, false))
        assertEquals(Sky.CLOUD, skyFor(3, true))
        assertEquals(Sky.FOG, skyFor(48, true))
        assertEquals(Sky.DRIZZLE, skyFor(55, true))
        assertEquals(Sky.RAIN, skyFor(81, true))
        assertEquals(Sky.SNOW, skyFor(86, true))
        assertEquals(Sky.STORM, skyFor(99, false))
        assertEquals(Sky.CLOUD, skyFor(1234, true))
    }

    @Test
    fun wordsAreSingleShortWords() {
        assertEquals("Rainy", wordFor(Sky.RAIN, 27))
        assertEquals("Hot!", wordFor(Sky.SUN, 34))
        assertEquals("Sunny", wordFor(Sky.SUN, 29))
        Sky.values().forEach {
            val word = wordFor(it, 20)
            assertTrue(word, word.length <= 9 && !word.contains(' '))
        }
    }

    @Test
    fun namesDays() {
        val today = LocalDate.of(2026, 12, 10)
        assertEquals("Today", dayName(today, today))
        assertEquals("Tomorrow", dayName(today.plusDays(1), today))
        assertEquals("Saturday", dayName(today.plusDays(2), today, Locale.UK))
    }
}

class TemperatureColourTest {
    @Test
    fun twentyFiveIsWarmNotBlue() {
        val c = tempColor(25f)
        assertTrue("25 °C should be warm: $c", c.red > 0.9f && c.blue < 0.4f)
    }

    @Test
    fun freezingIsBlueAndHeatIsRed() {
        val cold = tempColor(-5f)
        assertTrue(cold.blue > cold.red)
        val hot = tempColor(38f)
        assertTrue(hot.red > 0.9f && hot.green < 0.4f)
    }

    @Test
    fun followsANormalTemperatureGradient() {
        val green = tempColor(15f)
        assertTrue("15 °C greenish: $green", green.green > green.red && green.green > green.blue)
        val orange = tempColor(29f)
        assertTrue("29 °C orange: $orange", orange.red > 0.95f && orange.green in 0.4f..0.65f && orange.blue < 0.2f)
        val cool = tempColor(5f)
        assertTrue("5 °C blue-cyan: $cool", cool.blue > 0.8f && cool.red < 0.25f)
    }

    @Test
    fun colourDependsOnlyOnTemperature() {
        assertEquals(tempColor(27f), tempColor(27f))
        assertTrue(tempColor(10f).blue > tempColor(30f).blue)
    }
}

class PlaceChoiceTest {
    private val bali = WeatherConfig.TOWNS.first { it.id == "bali" }
    private val here = Coordinates(-8.6817, 115.1928)
    private val saved = Coordinates(51.51, -0.13)

    @Test
    fun pickedTownWinsOverTheWatch() {
        assertEquals(bali.place, choosePlace(bali, Fix.Found(here), saved, null))
    }

    @Test
    fun watchFixIsRoundedToAboutAKilometre() {
        assertEquals(Coordinates(-8.68, 115.19), choosePlace(null, Fix.Found(here), saved, null))
    }

    @Test
    fun fallsBackToLastPlaceThenParent() {
        assertEquals(saved, choosePlace(null, Fix.NoFix, saved, null))
        assertEquals(Coordinates(1.29, 103.85), choosePlace(null, Fix.LocationOff, null, Coordinates(1.2897, 103.8501)))
    }

    @Test
    fun nothingKnownMeansNoPlaceAndAnHonestReason() {
        assertEquals(null, choosePlace(null, Fix.NoPermission, null, null))
        assertEquals(Where.NO_PERMISSION, Fix.NoPermission.toWhere())
        assertEquals(Where.LOCATION_OFF, Fix.LocationOff.toWhere())
        assertEquals(Where.NO_FIX, Fix.NoFix.toWhere())
    }

    @Test
    fun baliIsOffered() {
        assertTrue(WeatherConfig.TOWNS.any { it.name == "Bali" && it.place.latitude < 0 })
    }
}
