package com.bunnyos.weather

import java.time.LocalDate
import java.util.Locale

/** What a child wants to know about a day's weather. */
internal enum class WeatherTopic { GENERAL, RAIN, SNOW, STORM, SUN, HOT, COLD }

/** The Friend's one or two short sentences about the weather of a day, made only from the daily forecast the watch has. */
internal object WeatherWords {
    const val NO_FORECAST = "I can't see the weather right now. Let's look together!"
    const val TOO_FAR = "That is too many sleeps away for me to see! Here is the weather."

    /** A chance of rain, in percent, worth a word on a day that is not rainy as a whole, and one that means rain. */
    private const val SOME_RAIN = 30
    private const val LIKELY_RAIN = 60
    private const val HOT = 30
    private const val WARM = 22
    private const val COOL = 18
    private const val CHILLY = 12

    /** [day] is the one the line is most about, for the page to show. */
    data class Line(val text: String, val day: LocalDate)

    /** Answers [topic] for [days], which is one day, or the two of a weekend; never empty. */
    fun line(topic: WeatherTopic, days: List<DayForecast>, today: LocalDate): Line {
        val first = days.first()
        val all = days.joinToString(" ") { look(it, today) }
        fun whole(start: String = "") = Line(start + all, first.date)
        /** "Yes" about the first day with that sky, "no" about all of them. */
        fun seen(yes: String, no: String, vararg skies: Sky): Line =
            days.firstOrNull { it.sky in skies }?.let { Line("$yes ${look(it, today)}", it.date) } ?: whole("$no ")
        return when (topic) {
            WeatherTopic.GENERAL -> whole()
            WeatherTopic.SUN -> seen("Yes!", "Not so sunny.", Sky.SUN, Sky.PEEK_SUN)
            WeatherTopic.SNOW -> seen("Yes!", "No snow, I think.", Sky.SNOW)
            WeatherTopic.STORM -> seen("Maybe!", "No storms, I think.", Sky.STORM)
            WeatherTopic.RAIN -> {
                val wettest = days.maxBy(::rain)
                val on = on(wettest, today)
                when (rain(wettest)) {
                    2 -> Line("Yes, it looks like rain $on. Take an umbrella!", wettest.date)
                    1 -> Line("Maybe a little rain $on. Take an umbrella, just in case!", wettest.date)
                    else -> whole("No rain, I think! ")
                }
            }
            WeatherTopic.HOT -> {
                val d = days.maxBy { it.high }
                val on = on(d, today)
                Line(when {
                    d.high >= HOT -> "Yes, it looks hot $on, up to ${degrees(d.high)}!"
                    d.high >= WARM -> "It looks nice and warm $on, up to ${degrees(d.high)}."
                    else -> "Not very hot $on, only up to ${degrees(d.high)}."
                }, d.date)
            }
            WeatherTopic.COLD -> {
                val d = days.minBy { it.high }
                val on = on(d, today)
                Line(when {
                    d.high <= CHILLY -> "Yes, it looks chilly $on, only up to ${degrees(d.high)}. Wrap up warm!"
                    d.high <= COOL -> "It looks a little cool $on, up to ${degrees(d.high)}. Take a coat!"
                    else -> "Not cold $on! It looks like up to ${degrees(d.high)}."
                }, d.date)
            }
        }
    }

    /** "Tomorrow looks sunny, 21 to 27 degrees, with maybe a bit of rain." */
    private fun look(day: DayForecast, today: LocalDate): String {
        val range = if (day.low == day.high) degrees(day.high) else "${number(day.low)} to ${degrees(day.high)}"
        val rain = if (!wet(day.sky) && day.sky != Sky.SNOW && rain(day) > 0) ", with maybe a bit of rain" else ""
        return "${dayName(day.date, today, Locale.ENGLISH)} looks ${adjective(day.sky)}, $range$rain."
    }

    private fun on(day: DayForecast, today: LocalDate): String {
        val name = dayName(day.date, today, Locale.ENGLISH)
        return if (day.date <= today.plusDays(1)) name.lowercase(Locale.ROOT) else "on $name"
    }

    private fun wet(sky: Sky) = sky == Sky.DRIZZLE || sky == Sky.RAIN || sky == Sky.STORM

    /** 0 no rain to speak of, 1 perhaps some, 2 rain. */
    private fun rain(day: DayForecast): Int {
        val chance = day.rainChance ?: if (wet(day.sky)) 100 else 0
        return when {
            day.sky == Sky.SNOW -> 0
            chance >= LIKELY_RAIN || wet(day.sky) && chance >= SOME_RAIN -> 2
            chance >= SOME_RAIN || wet(day.sky) -> 1
            else -> 0
        }
    }

    private fun adjective(sky: Sky) = when (sky) {
        Sky.SUN, Sky.MOON -> "sunny"
        Sky.PEEK_SUN, Sky.PEEK_MOON -> "sunny with some clouds"
        Sky.CLOUD, Sky.ASLEEP -> "cloudy"
        Sky.FOG -> "foggy"
        Sky.DRIZZLE -> "drizzly"
        Sky.RAIN -> "rainy"
        Sky.SNOW -> "snowy"
        Sky.STORM -> "stormy"
    }

    private fun number(n: Int) = if (n < 0) "minus ${-n}" else "$n"
    private fun degrees(n: Int) = "${number(n)} ${if (n == 1 || n == -1) "degree" else "degrees"}"
}
