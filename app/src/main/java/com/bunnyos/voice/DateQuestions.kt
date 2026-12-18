package com.bunnyos.voice

import com.bunnyos.game.GamesSchedule
import com.bunnyos.occasions.Birthday
import com.bunnyos.occasions.Occasions
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * "How many sleeps until Christmas?", "is it my birthday yet?", "when is Easter?": counted here from the watch's own date,
 * never left to the model. Takes words already through [SpeechText.clean] (so "today" and "now" are gone) and returns null for
 * anything that is not wholly such a question, or whose day the watch does not know.
 *
 * [birthday] is what a parent set, [school] the school days and holidays of the games curfew; both are asked only when needed.
 * The birthday's date is never said, only how far off it is.
 */
internal class DateQuestions(
    private val now: () -> LocalDateTime,
    private val birthday: () -> Birthday? = { null },
    private val school: () -> GamesSchedule? = { null },
) {
    /** A day to count to. [next] is the first one from today on, today included. */
    private class Event(val name: String, val onTheDay: String, val next: LocalDate, val sayDate: Boolean = true, val isOn: String = "is on")

    fun answer(tokens: List<String>): String? {
        val text = tokens.joinToString(" ")
        val at = now()
        val today = at.toLocalDate()
        NEIGHBOUR.matchEntire(text)?.let {
            return if (it.groupValues[1] == "tomorrow") "Tomorrow is ${spoken(today.plusDays(1))}." else "Yesterday was ${spoken(today.minusDays(1))}."
        }
        (COUNT.matchEntire(text) ?: COUNT_SHORT.matchEntire(text))?.let { m ->
            return event(m.groupValues[2], at)?.let { count(it, today, unit = m.groupValues[1]) }
        }
        HOW_FAR.matchEntire(text)?.let { m ->
            // how far school is, is a question about the road
            if (m.groupValues[1] in SCHOOL) return null
            return event(m.groupValues[1], at)?.let { count(it, today) }
        }
        WHEN.matchEntire(text)?.let { m ->
            // when school starts is a time of day, which the model may talk about
            if (m.groupValues[1].startsWith("when do") && m.groupValues[2] in SCHOOL) return null
            val event = event(m.groupValues[2], at) ?: return null
            if (event.next == today || !event.sayDate) return count(event, today)
            return "${event.name.replaceFirstChar(Char::uppercase)} ${event.isOn} ${spoken(event.next)}. ${toGo(days(today, event))}"
        }
        (IS_IT.matchEntire(text) ?: IS_EVENT.matchEntire(text))?.let { m ->
            val event = event(m.groupValues[1], at) ?: return null
            if (m.groupValues[2].isNotEmpty()) {
                // asked of tomorrow itself: today may be a school day too
                val then = event(m.groupValues[1], today.plusDays(1).atStartOfDay()) ?: return null
                return (if (days(today, then) == 1) "Yes! " else "Not tomorrow. ") + count(then, today)
            }
            return (if (event.next == today) "Yes! " else "Not yet! ") + count(event, today)
        }
        return null
    }

    private fun days(today: LocalDate, event: Event) = ChronoUnit.DAYS.between(today, event.next).toInt()

    private fun count(event: Event, today: LocalDate, unit: String = ""): String {
        val left = days(today, event)
        if (left == 0) return event.onTheDay
        if (left == 1) return "Just one more sleep until ${event.name}!"
        val long = when {
            unit.startsWith("week") && left >= 7 -> {
                val over = left % 7
                plural(left / 7, "week") + if (over > 0) " and ${plural(over, "day")}" else ""
            }
            unit.startsWith("day") -> plural(left, "day")
            else -> plural(left, "sleep")
        }
        return "${if (left <= SOON) "Only " else ""}$long until ${event.name}!"
    }

    private fun toGo(left: Int) = if (left == 1) "Just one more sleep!" else "${if (left <= SOON) "Only " else ""}$left sleeps to go!"

    private fun plural(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"

    private fun event(words: String, at: LocalDateTime): Event? {
        val today = at.toLocalDate()
        return when (words) {
            "christmas", "christmas day", "xmas", "santa", "santa comes", "father christmas", "father christmas comes" ->
                yearly("Christmas", "It's Christmas today!", today) { LocalDate.of(it, 12, 25) }
            "christmas eve" -> yearly("Christmas Eve", "It's Christmas Eve today!", today) { LocalDate.of(it, 12, 24) }
            "my birthday", "my next birthday" -> birthday()?.let { b -> yearly("your birthday", "It's your birthday today! Hooray!", today, sayDate = false, b::dateIn) }
            "new year", "new years", "new years day", "the new year" ->
                yearly("New Year's Day", "It's New Year's Day today!", today) { LocalDate.of(it, 1, 1) }
            "new years eve", "new year eve" -> yearly("New Year's Eve", "It's New Year's Eve today!", today) { LocalDate.of(it, 12, 31) }
            "easter", "easter day", "easter sunday" -> yearly("Easter", "It's Easter today!", today, on = Occasions::easter)
            "halloween" -> yearly("Halloween", "It's Halloween today!", today) { LocalDate.of(it, 10, 31) }
            "valentines", "valentines day", "valentine", "valentine day" ->
                yearly("Valentine's Day", "It's Valentine's Day today!", today) { LocalDate.of(it, 2, 14) }
            "tomorrow" -> Event("tomorrow", "", today.plusDays(1), sayDate = false)
            "weekend", "the weekend", "this weekend" ->
                Event("the weekend", "It's the weekend now!", from(today) { it.dayOfWeek >= DayOfWeek.SATURDAY }, isOn = "starts on")
            "next weekend" -> Event("next weekend", "", from(today.plusDays(1)) { it.dayOfWeek == DayOfWeek.SATURDAY }, isOn = "starts on")
            in SCHOOL -> schoolDay(at)
            in HOLIDAYS -> holidays(today)
            else -> weekday(words, today)
        }
    }

    private fun yearly(name: String, onTheDay: String, today: LocalDate, sayDate: Boolean = true, on: (Int) -> LocalDate): Event {
        val next = on(today.year).takeIf { !it.isBefore(today) } ?: on(today.year + 1)
        return Event(name, onTheDay, next, sayDate)
    }

    private fun weekday(words: String, today: LocalDate): Event? {
        val day = DAYS[words.removePrefix("next ").removePrefix("this ")] ?: return null
        val name = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        return Event(name, "It's $name today!", from(if (words.startsWith("next ")) today.plusDays(1) else today) { it.dayOfWeek == day }, sayDate = false)
    }

    private fun schoolDay(at: LocalDateTime): Event? {
        val s = school()?.takeIf { it.schoolDays.isNotEmpty() } ?: return null
        val today = at.toLocalDate()
        val start = if (at.toLocalTime() >= s.schoolEnd) today.plusDays(1) else today
        val next = (0L..LOOK_AHEAD).map(start::plusDays).firstOrNull { d -> d.dayOfWeek in s.schoolDays && s.holidays.none { d in it } } ?: return null
        return Event("school", "It's a school day today!", next)
    }

    private fun holidays(today: LocalDate): Event? {
        val next = school()?.holidays?.filter { it.endInclusive >= today }?.minByOrNull { it.start } ?: return null
        return Event("the school holidays", "It's the school holidays now!", maxOf(next.start, today), isOn = "start on")
    }

    private fun from(start: LocalDate, fits: (LocalDate) -> Boolean) = generateSequence(start) { it.plusDays(1) }.first(fits)

    companion object {
        /** Up to two weeks off is "only". */
        private const val SOON = 14
        private const val LOOK_AHEAD = 366L

        private val SCHOOL = setOf("school", "school day", "a school day", "next school day", "the next school day", "i go to school", "i go back to school", "back to school")
        private val HOLIDAYS = setOf(
            "holidays", "the holidays", "my holidays", "school holidays", "the school holidays", "my school holidays", "next school holidays",
            "the next school holidays", "school holiday", "the school holiday", "school break", "the school break",
        )
        private val DAYS = DayOfWeek.entries.associateBy { it.name.lowercase(Locale.ROOT) }

        private const val LEAD = "(?:(?:do you know|tell me|guess|say|i want to know|i wonder) )?"
        private const val UNIT = "(days?|sleeps?|nights?|weeks?)"
        private const val LITTLE = "(?:more|other|are|is|it|there|left|do|we|i|you|have|got|be|will|going to be|to go|to wait|away)"
        private const val EVENT = "(?:(?:it is|its|we get to) )?(.+?)"
        private const val END = "(?: (?:yet|left|to go|are there|is it|are left|is here|starts?|begins?))*"
        private val COUNT = Regex("${LEAD}how (?:many|much|long)(?: $LITTLE)*(?: $UNIT)?(?: $LITTLE)* (?:until|till|til|to|before|for|away is) $EVENT$END")
        private val COUNT_SHORT = Regex("(?:$UNIT(?: left)?|countdown|count down) (?:until|till|til|to) $EVENT$END")
        private val HOW_FAR = Regex("${LEAD}how (?:far|soon|close)(?: away)? (?:is|are)(?: it (?:until|till|til|to))? (.+?)(?: away)?")
        private val WHEN = Regex("$LEAD(when is|when are|whens|when do|when does|what day is|what date is|which day is)(?: it)? (.+?)(?: (?:this year|next|on|start|starts|begin|come))?")
        private val IS_IT = Regex("is it (?:(?:nearly|almost|already|still) )?(.+?)(?: (?:yet|soon|already))*( tomorrow)?(?: yet)?")
        private val IS_EVENT = Regex("(?:is|are) (.+?) (?:soon|here|yet|coming|coming soon|nearly here|almost here|(tomorrow))")
        private val NEIGHBOUR = Regex("$LEAD(?:what|which)(?: day| date)? (?:is|was|will)(?: it)?(?: be)? (tomorrow|yesterday)")

        /** "Friday, December 18th". */
        fun spoken(d: LocalDate): String =
            "${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}, ${d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${ordinal(d.dayOfMonth)}"

        private fun ordinal(n: Int): String = when {
            n in 11..13 -> "${n}th"
            n % 10 == 1 -> "${n}st"
            n % 10 == 2 -> "${n}nd"
            n % 10 == 3 -> "${n}rd"
            else -> "${n}th"
        }
    }
}
