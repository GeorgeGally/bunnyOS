package com.bunnyos.weather

/** Weather settings. */
object WeatherConfig {
    /**
     * Parent-set fallback location, used only when the watch has never been able to read where
     * it is. Null means unknown: the screen then asks a grown-up to turn on location.
     * Example: `Coordinates(51.51, -0.13)` for London.
     */
    val PARENT_LOCATION: Coordinates? = null

    /** Towns offered when the watch cannot find itself, or to pin the weather to one place. */
    val TOWNS = listOf(
        Town("bali", "Bali", Coordinates(-8.65, 115.22)),
        Town("singapore", "Singapore", Coordinates(1.29, 103.85)),
        Town("london", "London", Coordinates(51.51, -0.13)),
        Town("sydney", "Sydney", Coordinates(-33.87, 151.21)),
        Town("new-york", "New York", Coordinates(40.71, -74.01)),
        Town("tokyo", "Tokyo", Coordinates(35.68, 139.69)),
        Town("cape-town", "Cape Town", Coordinates(-33.92, 18.42)),
    )

    const val FORECAST_DAYS = 7

    /** How often a good forecast is refreshed; a failed or missing one is retried sooner (see retryAfter). */
    const val REFRESH_AFTER_MS = 30L * 60 * 1000

    /** Past this age the current conditions are no longer trusted. */
    const val STALE_AFTER_MS = 12L * 60 * 60 * 1000

    /** Past this age the Friend no longer tells the coming days from it. */
    const val FORECAST_TRUST_MS = 24L * 60 * 60 * 1000

    /** How long the Friend waits for a fresh forecast before answering from the last one. */
    const val ASK_WAIT_MS = 4_000L
}

/** A town picked on the weather page. Bali uses Denpasar. */
data class Town(val id: String, val name: String, val place: Coordinates)
