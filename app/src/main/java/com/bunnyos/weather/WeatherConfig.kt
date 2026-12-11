package com.bunnyos.weather

/** Weather settings. */
object WeatherConfig {
    /**
     * Parent-set fallback location, used only when the watch has never been able to read where
     * it is. Null means unknown: the screen then asks a grown-up to turn on location.
     * Example: `Coordinates(51.51, -0.13)` for London.
     */
    val PARENT_LOCATION: Coordinates? = null

    const val FORECAST_DAYS = 7

    /** Never refresh more often than this, including retries after a failed request. */
    const val REFRESH_AFTER_MS = 30L * 60 * 1000

    /** Past this age the current conditions are no longer trusted. */
    const val STALE_AFTER_MS = 12L * 60 * 60 * 1000
}
