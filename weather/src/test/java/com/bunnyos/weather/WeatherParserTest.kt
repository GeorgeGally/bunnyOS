package com.bunnyos.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WeatherParserTest {
    @Test
    fun readsCurrentAndNextHoursFromOpenMeteoResponse() {
        val result = WeatherParser.parse(
            """{"current":{"time":"2026-12-10T14:00","temperature_2m":8.4,"weather_code":3,"is_day":1},"hourly":{"time":["2026-12-10T14:00","2026-12-10T15:00","2026-12-10T16:00"],"temperature_2m":[8.4,7.9,7.1],"weather_code":[3,61,0],"is_day":[1,1,0]}}"""
        )

        assertEquals(8, result.temperatureCelsius)
        assertEquals("Cloudy skies", result.description)
        assertEquals(2, result.hours.size)
        assertEquals("15", result.hours.first().time)
        assertEquals(61, result.hours.first().weatherCode)
    }

    @Test
    fun rejectsIncompleteResponse() {
        assertThrows(IllegalArgumentException::class.java) {
            WeatherParser.parse("""{"current":{},"hourly":{}}""")
        }
    }
}
