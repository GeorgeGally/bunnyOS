package com.bunnyos.music

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicSetupTest {
    @Test
    fun notInstalledComesFirstWhateverElseIsTrue() {
        assertEquals(SetupStep.INSTALL, SetupStep.of(installed = false, accessGranted = true, sessionActive = true))
        assertEquals(SetupStep.INSTALL, SetupStep.of(installed = false, accessGranted = false, sessionActive = false))
    }

    @Test
    fun accessIsAskedForOnceInstalled() {
        assertEquals(SetupStep.ACCESS, SetupStep.of(installed = true, accessGranted = false, sessionActive = false))
        assertEquals(SetupStep.ACCESS, SetupStep.of(installed = true, accessGranted = false, sessionActive = true))
    }

    @Test
    fun noSessionMeansOpenTheApp() {
        assertEquals(SetupStep.OPEN, SetupStep.of(installed = true, accessGranted = true, sessionActive = false))
    }

    @Test
    fun everythingOnShowsTheRemote() {
        assertEquals(SetupStep.READY, SetupStep.of(installed = true, accessGranted = true, sessionActive = true))
    }

    @Test
    fun anInstalledAllowedAppIsReadyEvenWithNothingPlaying() {
        assertEquals(SourceStatus.READY, SetupStep.status(installed = true, accessGranted = true))
        assertEquals(SourceStatus.NO_PERMISSION, SetupStep.status(installed = true, accessGranted = false))
        assertEquals(SourceStatus.NOT_INSTALLED, SetupStep.status(installed = false, accessGranted = true))
    }

    @Test
    fun youtubeOffersPlayThenSaysWhatIsMissing() {
        assertEquals(IdleWords("Nothing playing", button = "Play"), IdleWords.youtube(PlayStart.IDLE))
        assertEquals("", IdleWords.youtube(PlayStart.STARTING).button)
        val refused = IdleWords.youtube(PlayStart.REFUSED)
        assertEquals("Needs sign-in and Music Premium", refused.line)
        assertEquals("Open app", refused.button)
    }

    @Test
    fun startsInMySongsThenYouTubeThenDemo() {
        assertEquals(MusicMode.MINE, MusicMode.initial(null, hasSongs = true, youtubeInstalled = true))
        assertEquals(MusicMode.YOUTUBE, MusicMode.initial(null, hasSongs = false, youtubeInstalled = true))
        assertEquals(MusicMode.DEMO, MusicMode.initial(null, hasSongs = false, youtubeInstalled = false))
    }

    @Test
    fun aSavedPickWinsExceptDemoOverRealSongsAndJunkIsIgnored() {
        assertEquals(MusicMode.MINE, MusicMode.initial("demo", hasSongs = true, youtubeInstalled = true))
        assertEquals(MusicMode.DEMO, MusicMode.initial("demo", hasSongs = false, youtubeInstalled = true))
        assertEquals(MusicMode.YOUTUBE, MusicMode.initial("youtube", hasSongs = true, youtubeInstalled = true))
        assertEquals(MusicMode.MINE, MusicMode.initial("nonsense", hasSongs = true, youtubeInstalled = false))
    }

    @Test
    fun switchTextWalksAllThreeAndComesRound() {
        assertEquals(MusicMode.MINE, MusicMode.DEMO.next())
        assertEquals(MusicMode.YOUTUBE, MusicMode.MINE.next())
        assertEquals(MusicMode.DEMO, MusicMode.YOUTUBE.next())
    }
}
