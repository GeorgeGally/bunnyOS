package com.bunnyos.voice

import com.bunnyos.alarms.AlarmRepeat
import com.bunnyos.game.GamesSchedule
import com.bunnyos.music.Track
import com.bunnyos.occasions.Birthday
import com.bunnyos.weather.WeatherUiState
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.util.Locale
import kotlin.random.Random

/**
 * Understands short child phrases on the watch, with no network and no model. [route] is
 * deterministic apart from which joke or cheerful line is picked, and returns
 * [RouteResult.Local] when a rule matched or [RouteResult.Cloud] when the text should go to
 * the gateway. A sentence only matches when the whole of it is a known phrase, so longer or
 * different requests are left to the cloud rather than guessed.
 *
 * [friend] is the current Friend's animal enum name (BUNNY, CAT, ...) for its own flavour.
 * [songs] are the ones on the watch, [musicOn] whether music is playing: then a plain "stop" means the music.
 * [birthday] and [school] are what a parent set, for "how many sleeps until ...", see [DateQuestions].
 * [weather] is the last forecast fetched, for "will it rain tomorrow", see [WeatherQuestions].
 * [now] and [random] are injectable for tests.
 */
class ActionRouter internal constructor(
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
    private val friend: () -> String = { "BUNNY" },
    private val random: Random = Random.Default,
    private val songs: () -> List<Track> = { emptyList() },
    private val musicOn: () -> Boolean = { false },
    birthday: () -> Birthday? = { null },
    school: () -> GamesSchedule? = { null },
    weather: () -> WeatherUiState = { WeatherUiState() },
) {
    private val dates = DateQuestions(now, birthday, school)
    private val forecasts = WeatherQuestions(now, weather)
    private val last = HashMap<Any, Int>()
    /** She has just asked "shall I play something else?". */
    private var offered = false

    fun route(text: String): RouteResult {
        val wasOffered = offered
        offered = false
        return (if (wasOffered) SongRequests.answer(text)?.kept() else null) ?: understand(text).also { noteOffer(it) }
    }

    /** The chat heard a request for music in what the child said: [query] is what to look for. An app's own name still opens the app. */
    fun song(query: String): RouteResult.Local {
        val app = PhraseTable.target(SpeechText.clean(query))?.takeIf { it.effect != LocalEffect.OpenPage("music") }
        return if (app != null) local(open(app.label), app.effect) else SongRequests.asked(query, songs()).also { noteOffer(it) }
    }

    /** The chat heard a question about a place: [name] is what it is called. Only the watch's own table knows where that is. */
    fun place(name: String): RouteResult.Local = shown(com.bunnyos.location.Places.find(SpeechText.words(name), com.bunnyos.location.Places.Trust.SURE))

    private fun shown(place: com.bunnyos.location.Place?): RouteResult.Local =
        if (place == null) local(PlaceQuestions.UNKNOWN)
        else RouteResult.Local("${place.line} ${pick(RouterContent.LOOK)}", LocalEffect.ShowPlace(place), whole = true)

    private fun noteOffer(r: RouteResult) { offered = r is RouteResult.Local && r.reply == SongRequests.NOT_FOUND }

    private fun understand(text: String): RouteResult {
        val tokens = SpeechText.clean(text)
        if (tokens.isEmpty()) return local(pick(RouterContent.DID_NOT_HEAR))
        if (SpeechText.tooLong(tokens)) return RouteResult.Cloud
        PhraseTable.intent(tokens)?.let { return answer(it) }
        forecasts.answer(tokens)?.let { return it.kept() }
        dates.answer(tokens)?.let { return RouteResult.Local(it, null, whole = true).remembered() }
        val songs = songs()
        SongRequests.understand(text, tokens, songs)?.let { return it.kept() }
        PhraseTable.target(tokens)?.let { return local(open(it.label), it.effect) }
        PlaceQuestions.parse(tokens)?.let { return shown(it.place).kept() }
        cancelTimer(tokens)?.let { return it }
        timer(tokens)?.let { return it }
        cancelAlarm(tokens)?.let { return it }
        alarm(tokens)?.let { return it }
        wardrobe(tokens)?.let { return it }
        SongRequests.named(text, tokens, songs)?.let { return it.kept() }
        return RouteResult.Cloud
    }

    private fun RouteResult.kept(): RouteResult = if (this is RouteResult.Local) kept() else this
    private fun RouteResult.Local.kept() = remembered()

    /** [text] will be answered from the forecast, so a fresh one is worth a short wait. */
    fun asksForecast(text: String) = WeatherQuestions.parse(SpeechText.clean(text)) != null

    /**
     * [partial] asks for an alarm or a timer but its time is missing or could still change: "set alarm", "set alarm for 8"
     * before the "pm", "set a timer for five". Acting on it would open the page instead of setting anything, or ring at the wrong time.
     */
    fun halfSaid(partial: String): Boolean {
        val tokens = SpeechText.clean(partial)
        if (tokens.none { it == "alarm" || it == "alarms" || it == "timer" || it == "wake" }) return false
        if (PhraseTable.intent(tokens) != null || PhraseTable.target(tokens) != null) return false
        if (cancelTimer(tokens) != null || cancelAlarm(tokens) != null) return false
        return when (((timer(tokens) ?: alarm(tokens)) as? RouteResult.Local)?.effect) {
            is LocalEffect.SetTimer -> false
            is LocalEffect.SetAlarm -> ClockWords.parse(tokens.filterNot { it in ALARM_FILLER })?.size != 1
            else -> true
        }
    }

    /** A friendly line for when nothing matched and the cloud cannot be reached. */
    fun fallback(): String = pick(RouterContent.FALLBACKS)

    // ---- simple phrases -------------------------------------------------------------------

    private fun flavour() = RouterContent.FLAVOUR[friend().uppercase(Locale.ROOT)] ?: RouterContent.GENERIC

    private fun answer(intent: Intent): RouteResult = when (intent) {
        Intent.TIME -> RouteResult.Local(timeReply(), null, whole = true).remembered()
        Intent.DATE -> RouteResult.Local(dateReply(), null, whole = true).remembered()
        Intent.JOKE -> local(joke())
        Intent.HELLO -> local(flavour().hello)
        Intent.GOODBYE -> local(flavour().bye)
        Intent.GOOD_NIGHT -> local(pick(RouterContent.GOOD_NIGHT))
        Intent.STOP -> if (musicOn()) local("Okay, music off!", LocalEffect.Music(MusicCommand.PAUSE)) else local("", LocalEffect.StopSpeaking)
        Intent.NAME -> local(nameReply())
        Intent.HOW_ARE_YOU -> local(pick(RouterContent.HOW_ARE_YOU))
        Intent.THANKS -> local(pick(RouterContent.THANKS))
        Intent.LOVE -> local(pick(RouterContent.LOVE))
        Intent.CAPABILITIES -> local(RouterContent.CAPABILITIES)
        Intent.CHEER -> local(pick(RouterContent.CHEER))
        Intent.ACK -> local(pick(RouterContent.ACK))
        Intent.PRESENT -> local("I am here! What would you like?")
        Intent.BORED -> local(joke()) // never a game: the Friend does not offer them
    }

    private fun nameReply(): String {
        val f = flavour()
        return if (f === RouterContent.GENERIC) "I am your friend!" else "I am ${f.name}, your friend!"
    }

    private fun joke(): String {
        val pool = RouterContent.JOKES + RouterContent.JOKES_BY_FRIEND[friend().uppercase(Locale.ROOT)].orEmpty()
        return pick(pool, key = "joke:" + friend())
    }

    private fun timeReply(): String {
        val t = now()
        return "It is ${com.bunnyos.face.TimeWords.time(t.hour, t.minute)} ${partOfDay(t.hour)}."
    }

    private fun dateReply() = "It is ${DateQuestions.spoken(now().toLocalDate())}."

    private fun partOfDay(hour: Int) = when (hour) {
        in 5..11 -> "in the morning"
        in 12..16 -> "in the afternoon"
        in 17..20 -> "in the evening"
        else -> "at night"
    }

    private fun open(label: String): String = pick(
        listOf("Okay, $label!", "Here is $label!", "Let us go to $label!"), key = "open",
    )

    // ---- timers ---------------------------------------------------------------------------

    private sealed class Duration {
        class Seconds(val value: Long) : Duration()
        object Missing : Duration()
        object Unknown : Duration()
    }

    private fun parseDuration(tokens: List<String>, fillers: Set<String>): Duration {
        val l = ArrayList<String>()
        var i = 0
        while (i < tokens.size) {
            val w = tokens[i]
            val next = tokens.getOrNull(i + 1)
            val after = tokens.getOrNull(i + 2)
            when {
                w == "half" && (next == "hour" || (next == "an" || next == "a") && after == "hour") -> {
                    l += listOf("30", "minutes"); i += if (next == "hour") 2 else 3
                }
                w == "half" && (next == "minute" || (next == "a" || next == "an") && after == "minute") -> {
                    l += listOf("30", "seconds"); i += if (next == "minute") 2 else 3
                }
                (w == "a" || w == "an") && next != null && next in UNIT_SECONDS -> {
                    l += "1"; i++
                }
                else -> { l += w; i++ }
            }
        }
        var total = 0L
        var counted = false
        i = 0
        while (i < l.size) {
            val n = l[i].toIntOrNull()
            val unit = if (n != null) l.getOrNull(i + 1)?.let { UNIT_SECONDS[it] } else null
            val halfUnit = if (n != null && l.getOrNull(i + 1) == "and" && l.getOrNull(i + 2) == "a" && l.getOrNull(i + 3) == "half") {
                l.getOrNull(i + 4)?.let { UNIT_SECONDS[it] }
            } else null
            when {
                n != null && halfUnit != null -> {
                    total += n.toLong() * halfUnit + halfUnit / 2
                    counted = true
                    i += 5
                }
                n != null && unit != null -> {
                    total += n.toLong() * unit
                    counted = true
                    i += 2
                    if (l.getOrNull(i) == "and" && l.getOrNull(i + 1) == "a" && l.getOrNull(i + 2) == "half") {
                        total += unit / 2
                        i += 3
                    }
                }
                n != null -> i++
                l[i] in fillers -> i++
                else -> return Duration.Unknown
            }
        }
        return if (counted) Duration.Seconds(total) else Duration.Missing
    }

    /** "stop the timer", "cancel the five minute timer"; a sentence that also sets one is not a cancel. */
    private fun cancelTimer(tokens: List<String>): RouteResult? {
        if ("timer" !in tokens && "timers" !in tokens) return null
        if (tokens.none { it in CANCEL_WORDS } || tokens.any { it.toIntOrNull() != null } && tokens.any { it in SET_WORDS || it == "start" }) return null
        return local("Okay, the timer is off!", LocalEffect.CancelTimer)
    }

    private fun timer(tokens: List<String>): RouteResult? {
        if ("timer" !in tokens && "timers" !in tokens) return null
        return when (val d = parseDuration(tokens, TIMER_FILLER)) {
            Duration.Unknown -> null
            Duration.Missing -> local("For how long? Say, set a timer for five minutes.", LocalEffect.OpenPage("timer"))
            is Duration.Seconds -> when {
                d.value <= 0 -> local("Zero is no time at all! Try five minutes.")
                d.value > MAX_TIMER_SECONDS -> local("That is too long for me to count! Try less than a day.")
                else -> local("Okay! Timer for ${durationWords(d.value.toInt())}.", LocalEffect.SetTimer(d.value.toInt()))
            }
        }
    }

    private fun durationWords(total: Int): String {
        val parts = ArrayList<String>()
        fun add(n: Int, unit: String) {
            if (n > 0) parts += "${if (n < 60) com.bunnyos.face.TimeWords.number(n) else n.toString()} $unit${if (n == 1) "" else "s"}"
        }
        add(total / 3600, "hour")
        add(total % 3600 / 60, "minute")
        add(total % 60, "second")
        return parts.joinToString(" and ")
    }

    // ---- alarms ---------------------------------------------------------------------------

    private fun alarm(tokens: List<String>): RouteResult? {
        val named = "alarm" in tokens || "alarms" in tokens
        val wakeMe = "wake" in tokens && ("up" in tokens || "me" in tokens)
        if (!named && !wakeMe) return null
        // "alarm for ten minutes past seven" is a time, "alarm in ten minutes" is a timer
        val length = tokens.indices.any { tokens[it] in UNIT_SECONDS && tokens.getOrNull(it + 1) !in BESIDE_THE_HOUR }
        if (length) {
            val d = parseDuration(tokens, TIMER_FILLER + ALARM_FILLER)
            if (d is Duration.Seconds) return if (d.value in 1..MAX_TIMER_SECONDS) {
                local("Okay! Timer for ${durationWords(d.value.toInt())}.", LocalEffect.SetTimer(d.value.toInt()))
            } else local("That is too long for me to count! Try less than a day.")
        }
        val rest = tokens.filterNot { it in ALARM_FILLER }
        if (rest.isEmpty()) return askTime()
        // one day of the week is more than the watch understands by itself
        if (rest.any { it in DAY_NAMES }) return null
        val times = ClockWords.parse(rest) ?: return if (named && tokens.first() in SET_WORDS) askTime() else null
        val days = repeatDays(tokens)
        val at = ClockWords.next(times, minuteOfDay(), tomorrow = "tomorrow" in tokens && days.isEmpty())
            ?: return local("That is more than a day away! Ask me again later.")
        val repeat = AlarmRepeat.of(days)?.takeIf { days.isNotEmpty() }?.let { ", ${it.label.lowercase(Locale.ROOT)}" }.orEmpty()
        return local("Alarm set for ${clock(at)}$repeat.", LocalEffect.SetAlarm(at / 60, at % 60, days))
    }

    private fun askTime() = local("What time? Say, set an alarm for seven thirty.", LocalEffect.OpenPage("alarms"))

    private fun repeatDays(tokens: List<String>): Set<DayOfWeek> = when {
        tokens.any { it == "weekday" || it == "weekdays" } || "school" in tokens && ("day" in tokens || "days" in tokens) -> AlarmRepeat.SCHOOL_DAYS.days
        tokens.any { it == "weekend" || it == "weekends" } -> AlarmRepeat.WEEKENDS.days
        tokens.any { it in EVERY_DAY } -> AlarmRepeat.EVERY_DAY.days
        else -> emptySet()
    }

    /** "cancel my alarm", "turn off the eight pm alarm", "delete all my alarms". Which alarms that means is for the watch's own list to say. */
    private fun cancelAlarm(tokens: List<String>): RouteResult? {
        if ("alarm" !in tokens && "alarms" !in tokens || "set" in tokens) return null
        val stops = tokens.indices.any { tokens[it] in CANCEL_WORDS && tokens[it] != "reset" && !(tokens[it] == "off" && tokens.getOrNull(it - 1) == "go") }
        if (!stops) return null
        val rest = tokens.filterNot { it in ALARM_FILLER || it in CANCEL_WORDS || it == "turn" || it == "switch" || it == "all" }
        if (rest.isEmpty()) {
            val all = "alarms" in tokens || "all" in tokens
            return local(if (all) "Okay, your alarms are off!" else "Okay, your alarm is off!", LocalEffect.CancelAlarm(all = all))
        }
        val times = ClockWords.parse(rest) ?: return null
        val which = times.singleOrNull()?.let { "the ${clock(it)} alarm" } ?: "that alarm"
        return local("Okay, $which is off!", LocalEffect.CancelAlarm(times.toSet()))
    }

    private fun clock(minuteOfDay: Int) = com.bunnyos.face.TimeWords.short(minuteOfDay / 60, minuteOfDay % 60)

    private fun minuteOfDay() = now().let { it.hour * 60 + it.minute }

    // ---- wardrobe -------------------------------------------------------------------------

    private fun wardrobe(tokens: List<String>): RouteResult? {
        val t = PhraseTable.dropDeterminerWords(tokens)
        val remove = PhraseTable.REMOVE_VERBS.firstOrNull { t.size > it.size && t.subList(0, it.size) == it }
        val wear = if (remove == null) PhraseTable.WEAR_VERBS.firstOrNull { t.size > it.size && t.subList(0, it.size) == it } else null
        val verb = remove ?: wear ?: return null
        var rest = t.subList(verb.size, t.size)
        if (rest.size > 1 && (rest.last() == "on" || rest.last() == "off")) rest = rest.dropLast(1)
        val key = rest.joinToString(" ")
        val item = PhraseTable.WEARABLE_INDEX[key]
        if (remove != null) {
            val slot = item?.slot ?: PhraseTable.SLOT_WORDS[key] ?: return null
            return local("Okay, off it comes!", LocalEffect.Dress(slot, "NONE"))
        }
        if (item != null) {
            return local("Ta-da! Now I am wearing ${item.spoken}!", LocalEffect.Dress(item.slot, item.item))
        }
        return when (key) {
            "hat", "hats" -> local("Which hat? I have a crown, a party hat, a beanie and more!")
            else -> null
        }
    }

    // ---- helpers --------------------------------------------------------------------------

    private fun local(reply: String, effect: LocalEffect? = null): RouteResult.Local = RouteResult.Local(reply, effect)

    /** A random item that is never the one just said for the same pool. */
    private fun pick(pool: List<String>, key: Any = pool): String {
        val previous = last[key] ?: -1
        var index = random.nextInt(pool.size)
        if (pool.size > 1 && index == previous) index = (index + 1 + random.nextInt(pool.size - 1)) % pool.size
        last[key] = index
        return pool[index]
    }

    private companion object {
        const val MAX_TIMER_SECONDS = 86_400L
        val CANCEL_WORDS = setOf("stop", "cancel", "end", "clear", "delete", "remove", "off", "quit", "abort", "reset")
        val UNIT_SECONDS: Map<String, Int> = mapOf(
            "second" to 1, "seconds" to 1, "sec" to 1, "secs" to 1,
            "minute" to 60, "minutes" to 60, "min" to 60, "mins" to 60,
            "hour" to 3600, "hours" to 3600, "hr" to 3600, "hrs" to 3600,
        )
        val TIMER_FILLER = setOf(
            "set", "start", "make", "create", "put", "run", "a", "an", "the", "timer", "timers", "for", "of",
            "me", "my", "countdown", "count", "down", "in", "on", "and", "go", "begin",
        )
        val ALARM_FILLER = setOf(
            "set", "make", "create", "put", "add", "new", "another", "wake", "up", "me", "alarm", "alarms", "clock", "a", "an", "the",
            "for", "at", "on", "my", "in", "this", "of", "tomorrow", "today", "and", "i", "need", "want", "have", "go", "off", "ring",
            "turn", "every", "each", "everyday", "daily", "day", "days", "weekday", "weekdays", "weekend", "weekends", "school", "bed", "bedtime",
        )
        val SET_WORDS = setOf("set", "make", "create", "put", "add")
        val BESIDE_THE_HOUR = setOf("past", "after", "to", "till", "til", "until", "before")
        val EVERY_DAY = setOf("every", "each", "everyday", "daily")
        val DAY_NAMES = DayOfWeek.entries.flatMap { d -> d.name.lowercase(Locale.ROOT).let { listOf(it, it + "s") } }.toSet()
    }
}
