package com.bunnyos.weather

/**
 * Parent-set weather location. The watch GPS is never read; change these
 * constants to move the forecast. Defaults to Singapore.
 */
object WeatherConfig {
    const val PLACE_NAME = "Singapore"
    const val LATITUDE = 1.2897
    const val LONGITUDE = 103.8501
    const val FORECAST_DAYS = 7

    /** Refresh when the cached forecast is older than this. */
    const val REFRESH_AFTER_MS = 30L * 60 * 1000

    /** Past this age the current conditions are no longer trusted. */
    const val STALE_AFTER_MS = 12L * 60 * 60 * 1000
}
