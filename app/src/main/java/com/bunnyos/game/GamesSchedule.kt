package com.bunnyos.game

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime

internal enum class Asleep { BEDTIME, SCHOOL }

/** Games are closed because of [why], and open again at [opens] (local time), or null when no opening is in sight. */
internal data class GamesBlock(val why: Asleep, val opens: LocalDateTime?, /** [opens] is the end of the school day. */ val afterSchool: Boolean = false)

/**
 * When games may be played, as a parent set it in BunnyTalk. Times are the watch's own local time. A window includes its start
 * and not its end, and one that ends before it starts runs into the next morning. The defaults are a family's before any sync.
 */
internal data class GamesSchedule(
    val limited: Boolean = true,
    val bedStart: LocalTime = LocalTime.of(19, 0),
    val bedEnd: LocalTime = LocalTime.of(8, 0),
    val schoolDays: Set<DayOfWeek> = DayOfWeek.entries.take(5).toSet(),
    val schoolStart: LocalTime = LocalTime.of(8, 30),
    val schoolEnd: LocalTime = LocalTime.of(14, 30),
    /** Days without school; bedtime still counts. */
    val holidays: List<ClosedRange<LocalDate>> = emptyList(),
    /** A parent's hour of games ends at this moment (epoch ms). */
    val allowUntil: Long = 0L,
) {
    /** Why games are closed at [now], or null while they are open. */
    fun block(now: ZonedDateTime): GamesBlock? {
        if (!limited) return null
        // no further ahead than an hour can be, so a watch whose clock was turned back is not left open
        if (allowUntil - now.toInstant().toEpochMilli() in 1..ALLOW_MS) return null
        val here = now.toLocalDateTime()
        val why = reason(here) ?: return null
        var at = here
        var last = why
        // one window can run straight into the next
        repeat(MAX_WINDOWS) {
            last = reason(at) ?: return GamesBlock(why, at, last == Asleep.SCHOOL)
            at = end(at, last)
        }
        return GamesBlock(why, null)
    }

    private fun reason(t: LocalDateTime): Asleep? = when {
        atBed(t.toLocalTime()) -> Asleep.BEDTIME
        atSchool(t) -> Asleep.SCHOOL
        else -> null
    }

    private fun atBed(t: LocalTime) = if (bedStart <= bedEnd) t >= bedStart && t < bedEnd else t >= bedStart || t < bedEnd

    private fun atSchool(t: LocalDateTime) = t.dayOfWeek in schoolDays && t.toLocalTime() >= schoolStart && t.toLocalTime() < schoolEnd &&
        holidays.none { t.toLocalDate() in it }

    private fun end(t: LocalDateTime, why: Asleep): LocalDateTime {
        val at = if (why == Asleep.BEDTIME) bedEnd else schoolEnd
        return t.toLocalDate().atTime(at).let { if (it > t) it else it.plusDays(1) }
    }

    companion object {
        /** A parent's hour, with a little room for two clocks that differ. */
        const val ALLOW_MS = 65 * 60_000L
        private const val MAX_WINDOWS = 20

        /** The BunnyTalk `GET games` answer, or null when any of it is missing or odd, so the copy we have stays. */
        fun parse(raw: String): GamesSchedule? = runCatching {
            val j = JSONObject(raw)
            val bed = j.getJSONObject("bedtime")
            val school = j.getJSONObject("school")
            val days = school.getJSONArray("days")
            val off = j.getJSONArray("holidays")
            GamesSchedule(
                limited = j.getBoolean("enabled"),
                bedStart = LocalTime.parse(bed.getString("start")), bedEnd = LocalTime.parse(bed.getString("end")),
                schoolDays = (0 until days.length()).map { DayOfWeek.of(days.getInt(it)) }.toSet(),
                schoolStart = LocalTime.parse(school.getString("start")), schoolEnd = LocalTime.parse(school.getString("end")),
                holidays = (0 until off.length()).map { off.getJSONObject(it).let { h -> LocalDate.parse(h.getString("from"))..LocalDate.parse(h.getString("to")) } },
                allowUntil = j.getLong("allowUntil"),
            )
        }.getOrNull()
    }
}

/** What the sleeping Games page says, in its two lines; the Friend says them as one sentence. */
internal fun GamesBlock.lines(): Pair<String, String> {
    val at = opens ?: return "Games are" to "asleep"
    val hour = (at.hour + 11) % 12 + 1
    val clock = if (at.minute == 0) "$hour" else "$hour:${at.minute.toString().padStart(2, '0')}"
    if (why == Asleep.SCHOOL && afterSchool) return "Games open" to "after school at $clock"
    val time = when {
        at.hour == 0 && at.minute == 0 -> "midnight"
        at.hour < 12 -> "$clock in the morning"
        at.hour < 17 -> "$clock in the afternoon"
        else -> "$clock in the evening"
    }
    return if (why == Asleep.SCHOOL) "Games open" to "at $time" else "Games are asleep" to "until $time"
}
