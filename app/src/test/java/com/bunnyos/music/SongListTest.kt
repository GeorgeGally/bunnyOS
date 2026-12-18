package com.bunnyos.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongListTest {
    private val songs = List(6) { Track("$it.mp3", "Song $it", "Band", 10_000L) }
    private fun playing(i: Int, queue: List<Track> = songs) =
        MusicState(track = queue[i], playing = true, queue = queue, queueIndex = i, canPrevious = true, canNext = true)

    @Test fun `the list opens on the song that is playing, stays with it, and turning it is silent`() {
        val scene = MusicScene()
        var buzzes = 0
        scene.haptic = { buzzes++ }

        // first, middle and last song, opened by a turn either way
        for (i in listOf(0, 3, 5)) for (dir in listOf(1, -1)) {
            val s = playing(i)
            scene.scroll(dir, s)
            assertTrue(scene.isQueueOpen)
            assertEquals(i, scene.cursor)
            repeat(songs.size) { if (scene.isQueueOpen) scene.scroll(dir, s) }
            assertFalse("past the end is the player again", scene.isQueueOpen)
        }
        assertEquals(0, buzzes)

        // the next song starts while the list is open: the list goes with it
        scene.scroll(1, playing(2))
        scene.update(0.016f, playing(2))
        scene.update(0.016f, playing(3))
        assertEquals(3, scene.cursor)
        // songs change places: still on the playing one
        val shuffled = songs.reversed()
        scene.update(0.016f, playing(2, shuffled))
        assertEquals("3.mp3", shuffled[2].id)
        assertEquals(2, scene.cursor)
        // turned to another song: the list stays there when the music moves on
        scene.scroll(1, playing(2, shuffled))
        scene.update(0.016f, playing(0, shuffled))
        assertEquals(3, scene.cursor)
        // an index that points at the wrong song loses to the song itself
        assertEquals(4, playing(4).copy(queueIndex = 5).playingIndex())
    }
}
