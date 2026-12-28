package com.bunnyos.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class RetryTest {
    private val forecast = OpenMeteo.parse(
        """{"latitude":1.29,"longitude":103.85,"timezone":"Asia/Singapore",
            "current":{"time":"2026-12-10T14:00","interval":900,"temperature_2m":30.6,"weather_code":63,"is_day":1},
            "daily":{"time":["2026-12-10"],"weather_code":[63],"temperature_2m_max":[31.4],"temperature_2m_min":[25.2]}}"""
    )
    private val minute = 60_000L

    // the captain's report: with no forecast yet, the page sat on "Napping" for half an hour after Wi-Fi came back
    @Test fun withNoForecastItTriesAgainWithinMinutesNotHalfAnHour() {
        val none = WeatherUiState()
        assertEquals(listOf(1, 2, 5, 10, 30, 30).map { it * minute }, (0..5).map { retryAfter(none, it) })
    }

    @Test fun afterAFailedFetchItTriesAgainSoonerThanTheRefresh() {
        assertEquals(minute, retryAfter(WeatherUiState(forecast, 0L, offline = true), 0))
    }

    @Test fun aGoodForecastIsRefreshedEveryHalfHour() {
        assertEquals(30 * minute, retryAfter(WeatherUiState(forecast, 0L), 0))
    }

    @Test fun withNoFixItLooksAgainAfterOneFiveThenThirtyMinutes() {
        val lost = WeatherUiState(where = Where.NO_FIX)
        assertEquals(listOf(1, 5, 30, 30).map { it * minute }, (0..3).map { retryAfter(lost, it) })
    }
}
