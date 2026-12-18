package com.bunnyos.occasions

import java.time.LocalTime

/** What the Friend says and shows on a special day. Pure words; the name is passed in and kept nowhere. */
internal object OccasionLines {
    /** The big words of the day's splash, or null on days that have none. */
    fun headline(m: Moment): String? = when (m.occasion) {
        Occasion.BIRTHDAY -> "Happy birthday!"
        Occasion.CHRISTMAS -> when (m.date.dayOfMonth) { 24 -> "Christmas Eve!"; 25 -> "Merry Christmas!"; else -> null }
        Occasion.NEW_YEAR -> if (m.isNewYearsEve) "New Year's Eve!" else "Happy New Year!"
        Occasion.EASTER -> if (Occasions.isEasterSunday(m.date)) "Happy Easter!" else null
        Occasion.HALLOWEEN -> "Happy Halloween!"
        Occasion.VALENTINES -> "Happy Valentine's Day!"
        Occasion.FESTIVE -> null
    }

    /** What she says once on the day, to [name] when a parent gave one. Null on days with no greeting. */
    fun greeting(m: Moment, name: String?): String? {
        val to = if (name.isNullOrBlank()) "" else ", $name"
        return when (m.occasion) {
            Occasion.BIRTHDAY -> "Happy birthday$to!" + (m.age?.let { " You are $it today!" } ?: " Hip hip hooray!")
            Occasion.CHRISTMAS -> when (m.date.dayOfMonth) {
                24 -> "It's Christmas Eve$to! One more sleep!"
                25 -> "Merry Christmas$to!"
                else -> null
            }
            Occasion.NEW_YEAR -> if (m.isNewYearsEve) "It's New Year's Eve$to! Goodbye, ${m.newYear - 1}!" else "Happy New Year$to! Hello, ${m.newYear}!"
            Occasion.EASTER -> if (Occasions.isEasterSunday(m.date)) "Happy Easter$to! I hid some eggs. Can you find them?" else null
            Occasion.HALLOWEEN -> "Happy Halloween$to! Boo!"
            Occasion.VALENTINES -> "Happy Valentine's Day$to! You are my favourite friend."
            Occasion.FESTIVE -> null
        }
    }

    /** The short line in her bubble when the hat is tapped: a countdown where there is one to make. */
    fun secret(m: Moment, now: LocalTime): String? = when {
        m.isNewYearsEve -> countdown(m.newYear, now)
        m.sleepsToChristmas != null -> m.sleepsToChristmas.let { if (it == 1) "1 sleep to go!" else "$it sleeps to go!" }
        m.occasion == Occasion.BIRTHDAY && m.age != null -> "${m.age} today!"
        else -> null
    }

    /** How long New Year's Eve still has to run, in the biggest unit that fits. */
    fun countdown(year: Int, now: LocalTime): String {
        val left = 24 * 3600 - now.toSecondOfDay()
        return when {
            left > 5400 -> "${(left + 1800) / 3600} hours to $year!"
            left > 3600 -> "1 hour to $year!"
            left > 90 -> "${(left + 30) / 60} minutes to $year!"
            left > 60 -> "1 minute to $year!"
            else -> "$left"
        }
    }

    /** Said once when the last egg of the day is found. */
    const val ALL_EGGS = "You found all my eggs! Clever you!"
}
