package com.bunnyos.weather

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** The cast of weather characters. */
enum class Sky { SUN, MOON, PEEK_SUN, PEEK_MOON, CLOUD, FOG, DRIZZLE, RAIN, SNOW, STORM, ASLEEP }

data class DayForecast(
    val date: LocalDate,
    val code: Int,
    val high: Int,
    val low: Int,
    val rainChance: Int?,
) {
    val sky: Sky get() = skyFor(code, isDay = true)
}

data class Forecast(
    val temperature: Int,
    val code: Int,
    val isDay: Boolean,
    val days: List<DayForecast>,
    /** Today's date where the forecast is for, which can differ from the watch's own clock. */
    val localDate: LocalDate? = null,
) {
    val sky: Sky get() = skyFor(code, isDay)

    /** Today's entry, matched by date so an older cache still lines up. */
    fun day(date: LocalDate): DayForecast? = days.firstOrNull { it.date == date }

    fun upcoming(today: LocalDate): List<DayForecast> = days.filter { it.date.isAfter(today) }
}

/** Maps a WMO weather code (as used by Open-Meteo) to a character. */
fun skyFor(code: Int, isDay: Boolean): Sky = when (code) {
    0, 1 -> if (isDay) Sky.SUN else Sky.MOON
    2 -> if (isDay) Sky.PEEK_SUN else Sky.PEEK_MOON
    3 -> Sky.CLOUD
    45, 48 -> Sky.FOG
    51, 53, 55, 56, 57 -> Sky.DRIZZLE
    61, 63, 65, 66, 67, 80, 81, 82 -> Sky.RAIN
    71, 73, 75, 77, 85, 86 -> Sky.SNOW
    95, 96, 99 -> Sky.STORM
    else -> Sky.CLOUD
}

/** One short word for Charlotte. */
fun wordFor(sky: Sky, temperature: Int?): String = when (sky) {
    Sky.SUN -> if (temperature != null && temperature >= 33) "Hot!" else "Sunny"
    Sky.MOON -> "Starry"
    Sky.PEEK_SUN, Sky.PEEK_MOON -> "Peekaboo"
    Sky.CLOUD -> "Cloudy"
    Sky.FOG -> "Foggy"
    Sky.DRIZZLE -> "Drizzly"
    Sky.RAIN -> "Rainy"
    Sky.SNOW -> "Snowy"
    Sky.STORM -> "Stormy"
    Sky.ASLEEP -> "Napping"
}

fun dayName(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String =
    when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
    }
