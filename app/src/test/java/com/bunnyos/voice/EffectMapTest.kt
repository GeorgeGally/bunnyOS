package com.bunnyos.voice

import com.bunnyos.face.ClockScene
import com.bunnyos.game.GamesWorld
import com.bunnyos.location.CompassWorld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EffectMapTest {
    private fun to(effect: LocalEffect) = EffectMap.destination(effect)

    @Test fun plainPagesLandOnTheirOwnApp() {
        for (id in listOf("weather", "music", "games", "steps", "heart", "friend")) {
            assertEquals(Destination(id), to(LocalEffect.OpenPage(id)))
        }
        assertEquals(Destination("friend", colours = true), to(LocalEffect.OpenPage("colour")))
    }

    @Test fun clockFacesLandInsideTheClockApp() {
        assertEquals(Destination("clock", clockFace = ClockScene.ANALOG), to(LocalEffect.OpenPage("clock")))
        assertEquals(Destination("clock", clockFace = ClockScene.ALARMS), to(LocalEffect.OpenPage("alarms")))
        assertEquals(Destination("clock", clockFace = ClockScene.TIMER), to(LocalEffect.OpenPage("timer")))
        assertEquals(Destination("clock", clockFace = ClockScene.STOPWATCH), to(LocalEffect.OpenPage("stopwatch")))
    }

    @Test fun compassAndLocationAreTwoLevelsOfTheCompassApp() {
        assertEquals(Destination("compass", compassLevel = CompassWorld.COMPASS), to(LocalEffect.OpenPage("compass")))
        assertEquals(Destination("compass", compassLevel = CompassWorld.COORDINATES), to(LocalEffect.OpenPage("location")))
    }

    @Test fun aGameOpensTheGamesAppOnThatGame() {
        assertEquals(Destination("games", game = GamesWorld.SKI), to(LocalEffect.OpenGame(GamesWorld.SKI)))
        assertEquals(Destination("games", game = GamesWorld.ZOO), to(LocalEffect.OpenGame(GamesWorld.ZOO)))
    }

    @Test fun timersAndAlarmsShowTheirFace() {
        assertEquals(Destination("clock", clockFace = ClockScene.TIMER), to(LocalEffect.SetTimer(300)))
        assertEquals(Destination("clock", clockFace = ClockScene.ALARMS), to(LocalEffect.SetAlarm(7, 0)))
        assertEquals(Destination("clock", clockFace = ClockScene.ALARMS), to(LocalEffect.CancelAlarm()))
        assertEquals(Destination("clock", clockFace = ClockScene.TIMER), to(LocalEffect.CancelTimer))
    }

    @Test fun playingShowsTheMusicPageAndPausingStays() {
        assertEquals(Destination("music"), to(LocalEffect.PlaySong(null)))
        assertEquals(Destination("music"), to(LocalEffect.Music(MusicCommand.NEXT)))
        assertEquals(Destination("music"), to(LocalEffect.Music(MusicCommand.RESUME)))
        for (c in listOf(MusicCommand.PAUSE, MusicCommand.LOUDER, MusicCommand.QUIETER)) assertNull(to(LocalEffect.Music(c)))
    }

    @Test fun dressingAndStoppingStayWhereTheyAre() {
        assertNull(to(LocalEffect.Dress(DressSlot.HAT, "CROWN")))
        assertNull(to(LocalEffect.StopSpeaking))
    }

    @Test fun everyRouterPageIdIsKnown() {
        val ids = setOf("friend", "clock", "alarms", "timer", "stopwatch", "weather", "compass", "location", "music", "games",
            "steps", "heart", "colour", "calculator", com.bunnyos.LITTLE_NOTES_PAGE_ID)
        for (t in PhraseTable.TARGETS) {
            val e = t.effect
            if (e is LocalEffect.OpenPage) org.junit.Assert.assertTrue("unknown page ${e.pageId}", e.pageId in ids)
        }
    }
}
