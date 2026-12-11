package com.bunnyos.music

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicStateTest {
    private val song = Track("a", "Song", "Band", durationMs = 10_000L)

    @Test
    fun playingPositionRunsOnFromItsTimestamp() {
        val s = MusicState(track = song, playing = true, positionMs = 2_000L, positionAt = 1_000L)
        assertEquals(3_500L, s.positionNow(now = 2_500L))
        assertEquals(0.35f, s.progress(now = 2_500L), 1e-4f)
    }

    @Test
    fun pausedPositionStaysPut() {
        val s = MusicState(track = song, playing = false, positionMs = 2_000L, positionAt = 1_000L)
        assertEquals(2_000L, s.positionNow(now = 9_000L))
    }

    @Test
    fun positionIsClampedToTheSong() {
        val s = MusicState(track = song, playing = true, positionMs = 9_000L, positionAt = 0L, speed = 2f)
        assertEquals(10_000L, s.positionNow(now = 5_000L))
    }

    @Test
    fun noDurationMeansNoProgress() {
        val s = MusicState(track = song.copy(durationMs = 0L), playing = true, positionMs = 5_000L, positionAt = 0L)
        assertEquals(0f, s.progress(now = 100L), 0f)
    }
}
