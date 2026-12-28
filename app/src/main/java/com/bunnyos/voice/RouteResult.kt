package com.bunnyos.voice

import com.bunnyos.alarms.Alarm
import com.bunnyos.location.Place
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the watch should do locally after a phrase was understood. Nothing here leaves the watch. */
sealed class LocalEffect {
    /** Go to a page of the app by its [com.bunnyos.pages.PageRegistry] id: "weather", "compass", "music", "games". */
    data class OpenPage(val pageId: String) : LocalEffect()

    /** Go to the weather page, on [day] when it has that day, else as it is. */
    data class OpenWeather(val day: LocalDate?) : LocalEffect()

    /** Go to the globe and turn it to [place]. */
    data class ShowPlace(val place: Place) : LocalEffect()

    /** Go to the games page and open one game; [game] is a [com.bunnyos.game.GamesWorld] index. */
    data class OpenGame(val game: Int) : LocalEffect()

    /** Count down [seconds] (1..86400), then ring. See [toAlarm]. */
    data class SetTimer(val seconds: Int) : LocalEffect()

    /** Ring at the next [hour]:[minute] (24-hour clock), once or on every one of [days]. See [toAlarm]. */
    data class SetAlarm(val hour: Int, val minute: Int, val days: Set<DayOfWeek> = emptySet()) : LocalEffect()

    /** Turn off the alarm at one of [times] (minutes of the day), the only alarm when none is named, or [all] of them. */
    data class CancelAlarm(val times: Set<Int> = emptySet(), val all: Boolean = false) : LocalEffect()

    /** Put [item] on the Friend, or take that slot's item off when [item] is "NONE". [item] is an enum name of Hat, Glasses or Accessory. */
    data class Dress(val slot: DressSlot, val item: String) : LocalEffect()

    /** Stop and clear the running timer. */
    object CancelTimer : LocalEffect() {
        override fun toString() = "CancelTimer"
    }

    /** Play the song on the watch with this [com.bunnyos.music.Track] id, or any song when null. */
    data class PlaySong(val id: String?) : LocalEffect()

    /** Steer the music that is on. */
    data class Music(val command: MusicCommand) : LocalEffect()

    /** Stop speaking at once. */
    object StopSpeaking : LocalEffect() {
        override fun toString() = "StopSpeaking"
    }
}

enum class MusicCommand { PAUSE, RESUME, NEXT, PREVIOUS, LOUDER, QUIETER }

enum class DressSlot { HAT, GLASSES, ACCESSORY }

sealed class RouteResult {
    /**
     * Handled on the watch. An empty [reply] means say nothing. [whole]: half of it is no answer, see [Speaker.speakWhole].
     */
    data class Local(val reply: String, val effect: LocalEffect?, val whole: Boolean = false) : RouteResult() {
        /**
         * The question and its answer go into the chat, so a next question to the cloud ("and tomorrow?") makes sense.
         * Only for the time and date, the weather, places and songs; nothing else the watch answers leaves it.
         * Not part of what the answer is, so not in [equals], and a [copy] forgets it.
         */
        var remember = false
            private set

        fun remembered(): Local = copy().also { it.remember = true }
    }

    /** No rule matched: the caller may send the text to the gateway. */
    object Cloud : RouteResult() {
        override fun toString() = "Cloud"
    }
}

/** An alarm for the app's existing [com.bunnyos.alarms.AlarmStore]; the caller gives it a unique [id]. */
fun LocalEffect.SetAlarm.toAlarm(id: String) = Alarm(id, hour, minute, days = days)

/**
 * A timer built from the app's existing alarm code: a one-shot alarm that is off for the day
 * schedule and rings once at the exact moment through [Alarm.snoozedUntil].
 */
fun LocalEffect.SetTimer.toAlarm(id: String, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Alarm {
    val at = nowMs + seconds * 1000L
    val time = Instant.ofEpochMilli(at).atZone(zone)
    return Alarm(id, time.hour, time.minute, enabled = false, snoozedUntil = at)
}
