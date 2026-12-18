package com.bunnyos.occasions

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.Year
import java.time.temporal.ChronoUnit

/** A special day the watch dresses up for. [slug] is what the voice gateway is told; it never carries a name or a date. */
enum class Occasion(val slug: String) {
    BIRTHDAY("birthday"),
    CHRISTMAS("christmas"),
    NEW_YEAR("newyear"),
    EASTER("easter"),
    HALLOWEEN("halloween"),
    VALENTINES("valentines"),
    /** The run-up to Christmas, from the first of December: the hat and a little snow, nothing louder. */
    FESTIVE("festive"),
}

/** The child's birthday as a parent typed it. The year is optional; without it no age is ever shown or said. */
data class Birthday(val day: Int, val month: Int, val year: Int? = null) {
    /** The day it is kept in [inYear]: a leap-day birthday is kept on the 28th of February in other years. */
    fun dateIn(inYear: Int): LocalDate =
        if (month == 2 && day == 29 && !Year.isLeap(inYear.toLong())) LocalDate.of(inYear, 2, 28) else LocalDate.of(inYear, month, day)

    fun isOn(date: LocalDate) = dateIn(date.year) == date

    /** The age reached on the birthday kept in [date]'s year, or null without a year or with one that makes no sense. */
    fun ageIn(date: LocalDate): Int? = year?.let { date.year - it }?.takeIf { it in 1..MAX_AGE }

    companion object {
        const val MAX_AGE = 120
        const val MIN_YEAR = 1900

        /** Null unless [day] and [month] name a real day of the year (the 29th of February counts) and [year], if given, is believable. */
        fun of(day: Int, month: Int, year: Int? = null): Birthday? {
            if (month !in 1..12 || day !in 1..Month.of(month).maxLength()) return null
            if (year != null && year !in MIN_YEAR..2200) return null
            return Birthday(day, month, year)
        }
    }
}

/** What is special about one day. */
data class Moment(
    val occasion: Occasion,
    val date: LocalDate,
    /** The age reached today; only on a birthday whose year a parent entered. */
    val age: Int? = null,
) {
    /** Nights left until Christmas Day, during the run-up and on Christmas Eve. */
    val sleepsToChristmas: Int?
        get() = LocalDate.of(date.year, 12, 25).takeIf { !date.isAfter(it) && date.monthValue == 12 }
            ?.let { ChronoUnit.DAYS.between(date, it).toInt() }?.takeIf { it > 0 }

    /** The year that is about to begin, or has just begun. */
    val newYear: Int get() = if (date.monthValue == 12) date.year + 1 else date.year

    /** New Year's Eve, when there is still a countdown to make. */
    val isNewYearsEve: Boolean get() = occasion == Occasion.NEW_YEAR && date.monthValue == 12
}

/** The occasion calendar. All of it is worked out from the date on the watch; nothing is fetched. */
object Occasions {
    /** Easter Sunday in the Gregorian calendar (the anonymous "Meeus/Jones/Butcher" computus). */
    fun easter(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(year, month, day)
    }

    /** Good Friday to Easter Monday. */
    fun isEaster(date: LocalDate): Boolean {
        val sunday = easter(date.year)
        return !date.isBefore(sunday.minusDays(2)) && !date.isAfter(sunday.plusDays(1))
    }

    /** The egg hunt runs the whole of Easter week: from the Monday before Easter to Easter Monday. */
    fun eggHunt(date: LocalDate): Boolean {
        val sunday = easter(date.year)
        return !date.isBefore(sunday.minusDays(6)) && !date.isAfter(sunday.plusDays(1))
    }

    /** The calendar's own occasion on [date], without the birthday. */
    fun calendar(date: LocalDate): Occasion? {
        val m = date.monthValue
        val d = date.dayOfMonth
        return when {
            m == 12 && d in 24..26 -> Occasion.CHRISTMAS
            m == 12 && d == 31 || m == 1 && d == 1 -> Occasion.NEW_YEAR
            isEaster(date) -> Occasion.EASTER
            m == 10 && d == 31 -> Occasion.HALLOWEEN
            m == 2 && d == 14 -> Occasion.VALENTINES
            m == 12 && d in 1..23 -> Occasion.FESTIVE
            else -> null
        }
    }

    /** What [date] is: the child's birthday comes before everything else, then the calendar. */
    fun on(date: LocalDate, birthday: Birthday? = null): Moment? {
        if (birthday != null && birthday.isOn(date)) return Moment(Occasion.BIRTHDAY, date, birthday.ageIn(date))
        return calendar(date)?.let { Moment(it, date) }
    }

    /** Easter Sunday itself, for the greeting. */
    fun isEasterSunday(date: LocalDate) = date.dayOfWeek == DayOfWeek.SUNDAY && easter(date.year) == date
}
