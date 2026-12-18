package com.bunnyos.voice

import com.bunnyos.music.Track
import java.time.LocalDateTime
import java.time.format.TextStyle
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
 * [now] and [random] are injectable for tests.
 */
class ActionRouter(
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
    private val friend: () -> String = { "BUNNY" },
    private val random: Random = Random.Default,
    private val songs: () -> List<Track> = { emptyList() },
    private val musicOn: () -> Boolean = { false },
) {
    private val last = HashMap<Any, Int>()
    /** She has just asked "shall I play something else?". */
    private var offered = false

    fun route(text: String): RouteResult {
        val wasOffered = offered
        offered = false
        return (if (wasOffered) SongRequests.answer(text) else null) ?: understand(text).also { noteOffer(it) }
    }

    /** The chat heard a request for music in what the child said: [query] is what to look for. An app's own name still opens the app. */
    fun song(query: String): RouteResult.Local {
        val app = PhraseTable.target(SpeechText.clean(query))?.takeIf { it.effect != LocalEffect.OpenPage("music") }
        return if (app != null) local(open(app.label), app.effect) else SongRequests.asked(query, songs()).also { noteOffer(it) }
    }

    private fun noteOffer(r: RouteResult) { offered = r is RouteResult.Local && r.reply == SongRequests.NOT_FOUND }

    private fun understand(text: String): RouteResult {
        val tokens = SpeechText.clean(text)
        if (tokens.isEmpty()) return local(pick(RouterContent.DID_NOT_HEAR))
        if (SpeechText.tooLong(tokens)) return RouteResult.Cloud
        PhraseTable.intent(tokens)?.let { return answer(it) }
        val songs = songs()
        SongRequests.understand(text, tokens, songs)?.let { return it }
        PhraseTable.target(tokens)?.let { return local(open(it.label), it.effect) }
        cancelTimer(tokens)?.let { return it }
        timer(tokens)?.let { return it }
        alarm(tokens)?.let { return it }
        wardrobe(tokens)?.let { return it }
        SongRequests.named(text, tokens, songs)?.let { return it }
        return RouteResult.Cloud
    }

    /** A friendly line for when nothing matched and the cloud cannot be reached. */
    fun fallback(): String = pick(RouterContent.FALLBACKS)

    // ---- simple phrases -------------------------------------------------------------------

    private fun flavour() = RouterContent.FLAVOUR[friend().uppercase(Locale.ROOT)] ?: RouterContent.GENERIC

    private fun answer(intent: Intent): RouteResult = when (intent) {
        Intent.TIME -> RouteResult.Local(timeReply(), null, whole = true)
        Intent.DATE -> RouteResult.Local(dateReply(), null, whole = true)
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
        Intent.BORED -> local("Let us play a game!", LocalEffect.OpenPage("games"))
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

    private fun dateReply(): String {
        val d = now().toLocalDate()
        val day = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val month = d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        return "It is $day, $month ${ordinal(d.dayOfMonth)}."
    }

    private fun ordinal(n: Int): String = when {
        n in 11..13 -> "${n}th"
        n % 10 == 1 -> "${n}st"
        n % 10 == 2 -> "${n}nd"
        n % 10 == 3 -> "${n}rd"
        else -> "${n}th"
    }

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

    /** "stop the timer", "cancel my timer": only when no length is named, so "timer for five minutes" still sets one. */
    private fun cancelTimer(tokens: List<String>): RouteResult? {
        if ("timer" !in tokens && "timers" !in tokens) return null
        if (tokens.none { it in CANCEL_WORDS } || tokens.any { it.toIntOrNull() != null }) return null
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
        val wakeMeUp = "wake" in tokens && "up" in tokens
        if ("alarm" !in tokens && !wakeMeUp) return null
        if (tokens.any { it in UNIT_SECONDS }) {
            // "set an alarm in ten minutes" is a timer.
            return when (val d = parseDuration(tokens, TIMER_FILLER + ALARM_FILLER)) {
                is Duration.Seconds -> if (d.value in 1..MAX_TIMER_SECONDS) {
                    local("Okay! Timer for ${durationWords(d.value.toInt())}.", LocalEffect.SetTimer(d.value.toInt()))
                } else local("That is too long for me to count! Try less than a day.")
                else -> null
            }
        }
        val rest = tokens.filterNot { it in ALARM_FILLER }
        if (rest.isEmpty()) return local("What time? Say, set an alarm for seven thirty.", LocalEffect.OpenPage("alarms"))
        val time = parseClock(rest) ?: return null
        val (h, m) = time
        return local(
            "Okay! Alarm for ${com.bunnyos.face.TimeWords.time(h, m)} ${partOfDay(h)}.",
            LocalEffect.SetAlarm(h, m),
        )
    }

    /** Hour and minute in 24-hour time, or null when [words] are not a clear time of day. */
    private fun parseClock(words: List<String>): Pair<Int, Int>? {
        var meridiem = 0
        var special: Int? = null
        val core = ArrayList<String>()
        for (w in words) when (w) {
            "am", "morning" -> meridiem = 1
            "pm", "afternoon", "evening", "night", "tonight" -> meridiem = 2
            "oclock" -> {}
            "noon", "midday" -> special = 12
            "midnight" -> special = 0
            else -> core += w
        }
        if (special != null) return if (core.isEmpty()) special to 0 else null
        val hour: Int
        val minute: Int
        when {
            core.size == 1 -> { hour = core[0].toIntOrNull() ?: return null; minute = 0 }
            core.size == 2 && core[0].toIntOrNull() != null && core[1].toIntOrNull() != null -> {
                hour = core[0].toInt(); minute = core[1].toInt()
            }
            core.size == 3 && (core[1] == "past" || core[1] == "to") -> {
                val n = when (core[0]) { "half" -> 30; "quarter" -> 15; else -> core[0].toIntOrNull() ?: return null }
                val h = core[2].toIntOrNull() ?: return null
                if (core[1] == "past") { hour = h; minute = n } else {
                    if (h < 1) return null
                    hour = h - 1; minute = 60 - n
                }
            }
            else -> return null
        }
        if (hour !in 0..23 || minute !in 0..59) return null
        return when (meridiem) {
            1 -> if (hour in 1..12) hour % 12 to minute else if (hour == 0) 0 to minute else null
            2 -> if (hour in 1..12) hour % 12 + 12 to minute else null
            else -> if (hour == 0 || hour > 12) hour to minute else nextOccurrence(hour, minute)
        }
    }

    /** "Seven thirty" without am or pm: whichever comes next. */
    private fun nextOccurrence(hour12: Int, minute: Int): Pair<Int, Int> {
        val t = now()
        val nowMinutes = t.hour * 60 + t.minute
        val first = hour12 % 12 * 60 + minute
        val chosen = listOf(first, first + 720).firstOrNull { it > nowMinutes } ?: first
        return chosen / 60 to chosen % 60
    }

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
            "set", "make", "create", "put", "wake", "up", "me", "alarm", "alarms", "clock", "a", "an", "the",
            "for", "at", "on", "my", "in", "this", "of", "tomorrow", "today", "and",
        )
    }
}
