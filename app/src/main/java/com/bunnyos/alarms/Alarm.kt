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

    /** When this alarm next rings, in words the captain can check against the clock: "Rings in 2 min", "Rings tomorrow 22:05". */
    fun ringsText(now: Instant, zone: ZoneId): String {
        val next = nextOccurrence(now, zone) ?: return "Off"
        val minutes = ((next.toEpochMilli() - now.toEpochMilli() + 59_999) / 60_000).toInt().coerceAtLeast(1)
        val day = (next.atZone(zone).toLocalDate().toEpochDay() - now.atZone(zone).toLocalDate().toEpochDay()).toInt()
        return when {
            minutes < 60 -> "Rings in $minutes min"
            day == 0 && minutes < 600 -> "Rings in ${minutes / 60} h ${minutes % 60} min"
            day == 0 -> "Rings today"
            day == 1 -> "Rings tomorrow"
            else -> "Rings " + next.atZone(zone).dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase)
        }
    }
}

/** What to save when [asked] is set by voice: the same alarm switched back on when it is already in the list, so saying it twice does not make two. */
internal fun List<Alarm>.toSwitchOn(asked: Alarm, nowMs: Long): Alarm =
    firstOrNull { it.hour == asked.hour && it.minute == asked.minute && it.days == asked.days && (it.enabled || it.snoozedUntil <= nowMs) }
        ?.copy(enabled = true, snoozedUntil = 0) ?: asked

/** The alarms still to ring at one of [times] (minutes of the day), or at any time when none is named. */
internal fun List<Alarm>.toSwitchOff(times: Set<Int>, nowMs: Long): List<Alarm> =
    filter { (it.enabled || it.snoozedUntil > nowMs) && (times.isEmpty() || it.hour * 60 + it.minute in times) }
