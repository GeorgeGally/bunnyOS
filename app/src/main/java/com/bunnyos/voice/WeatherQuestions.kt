package com.bunnyos.voice

import com.bunnyos.weather.WeatherConfig
import com.bunnyos.weather.WeatherTopic
import com.bunnyos.weather.WeatherUiState
import com.bunnyos.weather.WeatherWords
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** The day a child named, before it is looked up in the calendar. */
internal sealed class SpokenDay {
    /** 0 is today ("later", "tonight"), 1 tomorrow. */
    data class Ahead(val days: Int) : SpokenDay()
    /** [next]: not today, even when today is that day. */
    data class Weekday(val day: DayOfWeek, val next: Boolean = false) : SpokenDay()
    data class Weekend(val next: Boolean = false) : SpokenDay()

    /** The dates meant, seen from [today]: one, or the Saturday and Sunday of a weekend that has not ended. */
    fun dates(today: LocalDate): List<LocalDate> = when (this) {
        is Ahead -> listOf(today.plusDays(days.toLong()))
        is Weekday -> listOf(first(if (next) today.plusDays(1) else today, day))
        is Weekend -> when {
            !next && today.dayOfWeek == DayOfWeek.SUNDAY -> listOf(today)
            else -> first(if (next) today.plusDays(1) else today, DayOfWeek.SATURDAY).let { listOf(it, it.plusDays(1)) }
        }
    }

    private fun first(from: LocalDate, day: DayOfWeek) = generateSequence(from) { it.plusDays(1) }.first { it.dayOfWeek == day }
}

/**
 * "What's the weather tomorrow?", "will it rain on Friday?", "do I need an umbrella?": answered here from the forecast the watch
 * already has, and the weather page opens on that day. Takes words already through [SpeechText.clean] (so "today" and "now" are
 * gone) and returns null for anything that is not wholly such a question, like the weather in another town. How it is outside
 * right now is not a forecast: that stays with [PhraseTable].
 */
internal class WeatherQuestions(
    private val now: () -> LocalDateTime,
    private val weather: () -> WeatherUiState,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    data class Question(val topic: WeatherTopic, val day: SpokenDay)

    fun answer(tokens: List<String>): RouteResult.Local? {
        val asked = parse(tokens) ?: return null
        val at = now()
        val state = weather()
        val today = state.today(at.toLocalDate(), zone)
        val dates = asked.day.dates(today)
        fun say(line: String, day: LocalDate?) = RouteResult.Local(line, LocalEffect.OpenWeather(day), whole = true)
        if (dates.first() >= today.plusDays(WeatherConfig.FORECAST_DAYS.toLong())) return say(WeatherWords.TOO_FAR, null)
        val age = state.updatedAt?.let { at.atZone(zone).toInstant().toEpochMilli() - it }
        val known = if (age == null || age > WeatherConfig.FORECAST_TRUST_MS) emptyList() else dates.mapNotNull { state.forecast?.day(it) }
        // the page fetches as it opens, and then goes to the day asked for
        if (known.isEmpty()) return say(WeatherWords.NO_FORECAST, dates.first())
        return WeatherWords.line(asked.topic, known, today).let { say(it.text, it.day) }
    }

    companion object {
        private val DAYS = DayOfWeek.entries.associateBy { it.name.lowercase(Locale.ROOT) }
        private const val PART = "(?: (?:morning|afternoon|evening|night))?"
        private val DAY = Regex(
            "(?:^| )(?:(?:on|for|over|at|by) )?(?:" +
                "(?<after>(?:the )?day after tomorrow)|(?<tomorrow>tomorrows?)$PART|in (?<ahead>\\d) days?(?: time)?|" +
                "(?<later>later on|later|tonights?|this (?:morning|afternoon|evening))|" +
                "(?<weekend>(?:(?:the|this|next|coming) )*weekends?)|(?<weekday>(?:(?:the|this|next|coming) )*(?:${DAYS.keys.joinToString("|")})s?)$PART" +
                ")(?= |$)",
        )

        private const val LEAD = "(?:(?:tell me|show me|open|check|give me|see|do you know|do you think|i want to know|i want to see|let me see) )*(?:if )?"
        private const val WEATHER = "(?:weather forecast|weather report|weather|forecast|temperature)"
        private const val BE = "(?:going to be|be)"
        private const val OUT = "(?: (?:outside|out))?"
        private val GENERAL = Regex(
            "$LEAD(?:(?:the )?$WEATHER(?: page)?|" +
                "(?:what|how) (?:is|will) (?:the )?$WEATHER(?: $BE)?(?: (?:like|looking))?$OUT|" +
                "what (?:the )?$WEATHER (?:is|will be|is going to be)(?: like)?|(?:what|how) (?:does|will) (?:the )?$WEATHER look(?: like)?|" +
                "(?:what|how) (?:is|will) it(?: $BE)?(?: like)? (?:outside|out))",
        )
        private val HOW_WARM = Regex("${LEAD}how (?:hot|warm|cold) (?:is|will)(?: it)?(?: $BE)?$OUT")
        private val WILL_IT = Regex(
            "$LEAD(?:(?:is|will)(?: it| the weather| there| we)?|it (?:is|will))(?: going to)?(?: (?:be|get|have))?(?: (?:any|some|lots of|a lot of|very|too|a))? (?<what>[a-z]+)$OUT",
        )
        private val NEED = Regex(
            "$LEAD(?:do|will|should|shall) (?:i|we) (?:need|want|take|bring|wear|have)(?: to (?:take|bring|wear|have))?(?: (?:a|an|my|the|our))? (?<what>[a-z ]+)",
        )
        private val AHEAD = Regex("\\b(?:will|going to|need|should|shall)\\b")

        private val WHAT = mapOf(
            WeatherTopic.RAIN to listOf("rain", "raining", "rainy", "wet", "drizzle", "drizzly", "puddles"),
            WeatherTopic.SNOW to listOf("snow", "snowing", "snowy"),
            WeatherTopic.STORM to listOf("storm", "storms", "stormy", "thunder", "lightning", "thunderstorm", "thunderstorms"),
            WeatherTopic.SUN to listOf("sun", "sunny", "sunshine"),
            WeatherTopic.HOT to listOf("hot", "warm", "boiling"),
            WeatherTopic.COLD to listOf("cold", "chilly", "cool", "freezing"),
            // the forecast says nothing of wind, so these are told what it does know
            WeatherTopic.GENERAL to listOf("windy", "cloudy", "foggy", "dry", "nice"),
        ).flatMap { (topic, words) -> words.map { it to topic } }.toMap()
        private val THINGS = mapOf(
            WeatherTopic.RAIN to listOf("umbrella", "raincoat", "rain coat", "rain boots", "wellies", "gumboots"),
            WeatherTopic.COLD to listOf("coat", "jacket", "warm coat", "jumper", "sweater", "gloves"),
            WeatherTopic.SUN to listOf("sun hat", "sunhat", "sunscreen", "sun cream", "suncream"),
        ).flatMap { (topic, words) -> words.map { it to topic } }.toMap()

        /** The day and what is asked of it, or null. With no day named it means today, and only a question about what is to come. */
        fun parse(tokens: List<String>): Question? {
            val text = tokens.joinToString(" ")
            val named = DAY.find(text)
            val rest = if (named == null) text else text.removeRange(named.range).trim()
            val topic = topic(rest) ?: return null
            if (named != null) return day(named)?.let { Question(topic, it) }
            val toCome = AHEAD.containsMatchIn(rest) && (topic != WeatherTopic.GENERAL || HOW_WARM.matches(rest))
            return if (toCome) Question(topic, SpokenDay.Ahead(0)) else null
        }

        private fun topic(rest: String): WeatherTopic? {
            if (GENERAL.matches(rest) || HOW_WARM.matches(rest)) return WeatherTopic.GENERAL
            WILL_IT.matchEntire(rest)?.let { m -> WHAT[m.groups["what"]!!.value]?.let { return it } }
            return NEED.matchEntire(rest)?.let { THINGS[it.groups["what"]!!.value] }
        }

        private fun day(m: MatchResult): SpokenDay? {
            fun has(group: String) = m.groups[group]?.value
            return when {
                has("after") != null -> SpokenDay.Ahead(2)
                has("tomorrow") != null -> SpokenDay.Ahead(1)
                has("ahead") != null -> SpokenDay.Ahead(has("ahead")!!.toInt())
                has("later") != null -> SpokenDay.Ahead(0)
                has("weekend") != null -> SpokenDay.Weekend(next = "next" in has("weekend")!!)
                else -> has("weekday")?.let { words ->
                    DAYS[words.substringAfterLast(' ').removeSuffix("s")]?.let { SpokenDay.Weekday(it, next = "next" in words) }
                }
            }
        }
    }
}
