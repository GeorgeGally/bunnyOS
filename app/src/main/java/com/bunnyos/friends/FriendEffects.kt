package com.bunnyos.friends

import android.content.Context
import android.util.Log
import com.bunnyos.alarms.AlarmNav
import com.bunnyos.alarms.AlarmStep
import com.bunnyos.alarms.AlarmStore
import com.bunnyos.alarms.AlarmWizard
import com.bunnyos.alarms.toSwitchOff
import com.bunnyos.alarms.toSwitchOn
import com.bunnyos.face.Chrono
import com.bunnyos.face.ClockWorld
import com.bunnyos.face.TimeWords
import com.bunnyos.game.GamesCurfew
import com.bunnyos.game.GamesWorld
import com.bunnyos.location.CompassWorld
import com.bunnyos.location.PlaceNav
import com.bunnyos.music.MusicWorld
import com.bunnyos.pages.PageNav
import com.bunnyos.voice.Destination
import com.bunnyos.voice.DressSlot
import com.bunnyos.voice.EffectMap
import com.bunnyos.voice.LocalEffect
import com.bunnyos.voice.MusicCommand
import com.bunnyos.voice.toAlarm
import com.bunnyos.volume.Volume
import com.bunnyos.weather.WeatherNav
import java.util.UUID

/**
 * What the Friend does after the router understood a phrase. [apply] changes state at once (timer,
 * alarm, outfit; music once it is really playing) and may return a line to say instead when it could not; [arrive] then takes the
 * screen to the page, once the Friend has finished its sentence.
 */
internal class FriendEffects(private val app: Context) {
    suspend fun apply(effect: LocalEffect): String? = when (effect) {
        is LocalEffect.SetTimer -> startTimer(effect)
        is LocalEffect.SetAlarm -> addAlarm(effect)
        is LocalEffect.CancelAlarm -> cancelAlarm(effect)
        is LocalEffect.Dress -> dress(effect)
        LocalEffect.CancelTimer -> { Chrono.resetTimer(app); Chrono.dismiss(); null }
        is LocalEffect.PlaySong -> MusicWorld.play(effect.id)
        is LocalEffect.Music -> music(effect.command)
        is LocalEffect.OpenGame -> GamesCurfew.refusal()
        is LocalEffect.OpenPage -> if (effect.pageId == "games") GamesCurfew.refusal() else null
        is LocalEffect.OpenWeather, is LocalEffect.ShowPlace, LocalEffect.StopSpeaking -> null
    }

    private suspend fun music(command: MusicCommand): String? = when (command) {
        MusicCommand.PAUSE -> MusicWorld.pause()
        MusicCommand.RESUME -> MusicWorld.resume()
        MusicCommand.NEXT -> MusicWorld.skip(1)
        MusicCommand.PREVIOUS -> MusicWorld.skip(-1)
        MusicCommand.LOUDER -> volume(1, "That is as loud as I go!")
        MusicCommand.QUIETER -> volume(-1, "That is as quiet as I go!")
    }

    private fun volume(dir: Int, atEnd: String): String? {
        val before = Volume.level
        Volume.step(dir)
        return if (Volume.level == before) atEnd else null
    }

    fun arrive(effect: LocalEffect) {
        val to = EffectMap.destination(effect) ?: return
        when (effect) {
            is LocalEffect.SetAlarm -> AlarmNav.arrival = AlarmWizard(AlarmStep.SAVED, effect.toAlarm(UUID.randomUUID().toString()))
            is LocalEffect.CancelAlarm -> AlarmNav.arrival = AlarmWizard.fresh().list()
            else -> {}
        }
        show(to)
    }

    private fun show(to: Destination) {
        Log.d(TAG, "arrive $to")
        to.clockFace?.let { ClockWorld.scene.snapMode(it) }
        to.compassLevel?.let { CompassWorld.level = it }
        to.game?.let { GamesWorld.show(it) }
        to.weatherDay?.let { WeatherNav.wanted = it }
        to.place?.let { PlaceNav.wanted = it }
        if (to.colours) FriendHome.openColours()
        PageNav.open(to.app)
    }

    private fun startTimer(effect: LocalEffect.SetTimer): String? {
        if (effect.seconds <= MAX_CLOCK_TIMER_SECONDS) {
            Chrono.startSeconds(app, effect.seconds)
            return null
        }
        // longer than the timer face can show: ring through the alarm code instead
        return runCatching { AlarmStore(app).save(effect.toAlarm(UUID.randomUUID().toString(), System.currentTimeMillis())) }
            .fold({ null }, { couldNotRing(it) })
    }

    private fun addAlarm(effect: LocalEffect.SetAlarm): String? =
        runCatching {
            val store = AlarmStore(app)
            store.save(store.all().toSwitchOn(effect.toAlarm(UUID.randomUUID().toString()), System.currentTimeMillis()))
        }.fold({ AlarmNav.external++; null }, { couldNotRing(it) })

    private fun cancelAlarm(effect: LocalEffect.CancelAlarm): String? {
        val store = AlarmStore(app)
        val off = store.all().toSwitchOff(effect.times, System.currentTimeMillis())
        val first = off.firstOrNull() ?: return if (effect.times.isEmpty()) "You have no alarm on." else "There is no alarm on at that time."
        if (!effect.all && off.any { it.hour != first.hour || it.minute != first.minute }) {
            return "Which one? Say, turn off the ${TimeWords.short(first.hour, first.minute)} alarm."
        }
        off.forEach { store.save(it.copy(enabled = false, snoozedUntil = 0)) }
        AlarmNav.external++
        return null
    }

    private fun couldNotRing(e: Throwable): String {
        Log.w(TAG, "could not set alarm: ${e.message}")
        return "I could not set that one. Ask a grown-up to let alarms ring."
    }

    /** A step reward that is still locked is not put on; the Friend says how it is earned instead. */
    private fun dress(effect: LocalEffect.Dress): String? {
        val wardrobe = FriendStore.get(app)
        val look = wardrobe.look
        val none = effect.item == "NONE"
        val reward = when (effect.slot) {
            DressSlot.HAT -> Hat.entries.find { it.name == effect.item }?.reward
            DressSlot.GLASSES -> Glasses.entries.find { it.name == effect.item }?.reward
            DressSlot.ACCESSORY -> Accessory.entries.find { it.name == effect.item }?.reward
        }
        val badges = com.bunnyos.steps.StepHistoryStore.get(app).badges.value
        if (reward != null && !reward.unlocked(com.bunnyos.steps.BadgeTally.of(badges))) return LOCKED_LINE
        val next = when (effect.slot) {
            DressSlot.HAT -> look.copy(hat = if (none) Hat.NONE else Hat.valueOf(effect.item))
            DressSlot.GLASSES -> look.copy(glasses = if (none) Glasses.NONE else Glasses.valueOf(effect.item))
            DressSlot.ACCESSORY -> look.copy(accessory = if (none) Accessory.NONE else Accessory.valueOf(effect.item))
        }
        FriendStore.set(app, wardrobe.wearing(next))
        return null
    }

    private companion object {
        const val TAG = "FriendEffects"
        const val LOCKED_LINE = "That one is a step prize! Keep walking and we will unlock it together!"
        const val MAX_CLOCK_TIMER_SECONDS = 99 * 60
    }
}
