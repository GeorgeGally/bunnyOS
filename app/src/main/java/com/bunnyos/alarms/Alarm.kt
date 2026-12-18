package com.bunnyos.alarms

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

enum class AlarmSound(val title: String, val description: String) {
    BUNNY("Get up! Get up!", "A little bunny wake-up call"),
    ROOSTER("Rooster", "Cock-a-doodle-doo!"),
    TRUMPET("Trumpet", "A bright little fanfare"),
    ROBOT("Robot", "A friendly digital wake-up beep")
}

data class Alarm(
    val id: String,
    val hour: Int = 7,
    val minute: Int = 0,
    val sound: AlarmSound = AlarmSound.BUNNY,
    val days: Set<DayOfWeek> = emptySet(),
    val enabled: Boolean = true,
    val snoozedUntil: Long = 0
) {
    init {
        require(hour in 0..23 && minute in 0..59)
        require(id.isNotBlank())
    }

    val timeText: String get() = String.format(Locale.ROOT, "%02d:%02d", hour, minute)
    val repeatText: String get() = when {
        AlarmRepeat.of(days) != null -> AlarmRepeat.of(days)!!.label
        days.size > 3 -> "${days.size} days a week"
        else -> days.sortedBy { it.value }.joinToString(" ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
    }

    fun nextOccurrence(now: Instant, zone: ZoneId): Instant? {
        if (snoozedUntil > now.toEpochMilli()) return Instant.ofEpochMilli(snoozedUntil)
        if (!enabled) return null
        val today = now.atZone(zone).toLocalDate()
        return (0L..7L).asSequence().map { today.plusDays(it) }
            .filter { days.isEmpty() || it.dayOfWeek in days }
            .map { it.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant() }
            .first { it > now }
    }

    /** How long until this alarm rings, in words a child can check against the clock: "In 2 min", "In 5 h 20 min", "Tomorrow", "On Fri"; "Off" when it will not. */
    fun ringsText(now: Instant, zone: ZoneId): String {
        val next = nextOccurrence(now, zone) ?: return "Off"
        val minutes = ((next.toEpochMilli() - now.toEpochMilli() + 59_999) / 60_000).toInt().coerceAtLeast(1)
        val day = (next.atZone(zone).toLocalDate().toEpochDay() - now.atZone(zone).toLocalDate().toEpochDay()).toInt()
        return when {
            minutes < 60 -> "In $minutes min"
            minutes < 24 * 60 -> "In ${minutes / 60} h" + if (minutes % 60 > 0) " ${minutes % 60} min" else ""
            day == 1 -> "Tomorrow"
            else -> "On " + next.atZone(zone).dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase)
        }
    }
}

/** The name a sound goes by on the watch: "Rooster". */
val AlarmSound.label: String get() = name.lowercase().replaceFirstChar(Char::uppercase)

/** The alarm that rings first, or null when none is on. */
internal fun List<Alarm>.nextToRing(now: Instant, zone: ZoneId): Alarm? =
    filter { it.nextOccurrence(now, zone) != null }.minByOrNull { it.nextOccurrence(now, zone)!! }

/** What to save when [asked] is set by voice: the same alarm switched back on when it is already in the list, so saying it twice does not make two. */
internal fun List<Alarm>.toSwitchOn(asked: Alarm, nowMs: Long): Alarm =
    firstOrNull { it.hour == asked.hour && it.minute == asked.minute && it.days == asked.days && (it.enabled || it.snoozedUntil <= nowMs) }
        ?.copy(enabled = true, snoozedUntil = 0) ?: asked

/** The alarms still to ring at one of [times] (minutes of the day), or at any time when none is named. */
internal fun List<Alarm>.toSwitchOff(times: Set<Int>, nowMs: Long): List<Alarm> =
    filter { (it.enabled || it.snoozedUntil > nowMs) && (times.isEmpty() || it.hour * 60 + it.minute in times) }

/** The part of the day an hour falls in, said over the time being set so 07 and 19 are not mixed up. */
internal enum class DayPart(val label: String, val sunny: Boolean) {
    MORNING("Morning", true), AFTERNOON("Afternoon", true), EVENING("Evening", false), NIGHT("Night", false);

    companion object {
        fun of(hour: Int): DayPart = when (hour) {
            in 5..11 -> MORNING
            in 12..17 -> AFTERNOON
            in 18..21 -> EVENING
            else -> NIGHT
        }
    }
}

/** The pale plate every alarm page is drawn on. */
internal const val PLATE = 0xFFFFF6F0.toInt()

/**
 * A system colour for marks drawn straight on the plate (the lit digits, arrows, dots): the colour itself when it
 * stands out 3:1, else deepened step by step until it does, so a pale choice such as Vanilla still reads.
 */
internal fun markOnPlate(accent: Int): Int {
    var c = accent
    repeat(24) {
        if (contrast(c, PLATE) >= 3.0) return c
        c = (0xFF shl 24) or ((c shr 16 and 0xFF) * 9 / 10 shl 16) or ((c shr 8 and 0xFF) * 9 / 10 shl 8) or ((c and 0xFF) * 9 / 10)
    }
    return c
}

internal fun contrast(a: Int, b: Int): Double {
    fun lum(c: Int): Double {
        fun lin(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(c shr 16 and 0xFF) + 0.7152 * lin(c shr 8 and 0xFF) + 0.0722 * lin(c and 0xFF)
    }
    val (hi, lo) = lum(a).let { la -> lum(b).let { lb -> if (la > lb) la to lb else lb to la } }
    return (hi + 0.05) / (lo + 0.05)
}
