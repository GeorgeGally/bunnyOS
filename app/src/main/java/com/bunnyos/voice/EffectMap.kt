package com.bunnyos.voice

import com.bunnyos.face.ClockScene
import com.bunnyos.location.CompassWorld
import com.bunnyos.location.Place
import java.time.LocalDate

/**
 * Where a [LocalEffect] takes the child: the app (a [com.bunnyos.pages.PageRegistry] id) plus the
 * face, level or game to show inside it. Pure data, so the mapping can be tested without a screen.
 */
internal data class Destination(
    val app: String,
    val clockFace: Int? = null,
    val compassLevel: Int? = null,
    val game: Int? = null,
    /** Open the Friend editor on its colour ring. */
    val colours: Boolean = false,
    val weatherDay: LocalDate? = null,
    val place: Place? = null,
)

internal object EffectMap {
    /** Where [effect] ends up on screen, or null when it changes nothing visible (dressing up, stopping). */
    fun destination(effect: LocalEffect): Destination? = when (effect) {
        is LocalEffect.OpenPage -> page(effect.pageId)
        is LocalEffect.OpenWeather -> Destination("weather", weatherDay = effect.day)
        is LocalEffect.ShowPlace -> page("location").copy(place = effect.place)
        is LocalEffect.OpenGame -> Destination("games", game = effect.game)
        is LocalEffect.SetTimer -> Destination("clock", clockFace = ClockScene.TIMER)
        is LocalEffect.SetAlarm, is LocalEffect.CancelAlarm -> Destination("clock", clockFace = ClockScene.ALARMS)
        LocalEffect.CancelTimer -> Destination("clock", clockFace = ClockScene.TIMER)
        is LocalEffect.PlaySong -> Destination("music")
        is LocalEffect.Music -> when (effect.command) {
            MusicCommand.RESUME, MusicCommand.NEXT, MusicCommand.PREVIOUS -> Destination("music")
            MusicCommand.PAUSE, MusicCommand.LOUDER, MusicCommand.QUIETER -> null
        }
        is LocalEffect.Dress, LocalEffect.StopSpeaking -> null
    }

    /** Page ids that are really a face of the clock or a level of the compass. */
    private fun page(id: String): Destination = when (id) {
        "friend" -> Destination("friend")
        "colour" -> Destination("friend", colours = true)
        "clock" -> Destination("clock", clockFace = ClockScene.ANALOG)
        "alarms" -> Destination("clock", clockFace = ClockScene.ALARMS)
        "timer" -> Destination("clock", clockFace = ClockScene.TIMER)
        "stopwatch" -> Destination("clock", clockFace = ClockScene.STOPWATCH)
        "compass" -> Destination("compass", compassLevel = CompassWorld.COMPASS)
        "location" -> Destination("compass", compassLevel = CompassWorld.COORDINATES)
        else -> Destination(id)
    }
}
