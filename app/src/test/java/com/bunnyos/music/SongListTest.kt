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

    /** The watch is 454 px across at 2 px per dp. */
    private val size = 454f
    private fun down(scene: MusicScene, x: Float, y: Float) = scene.down(size / 2f + x, size / 2f + y, size)

    @Test fun `the song's name is a 48 dp target that leaves the record and the buttons alone`() {
        val scene = MusicScene()
        scene.update(0.016f, playing(2))

        // clear of the round play button the whole height is the name's
        val tall = (-227..227).count { down(scene, -60f, it.toFloat()) == MusicScene.NAME }
        assertTrue("$tall px tall", tall >= 96)
        for (x in listOf(-145f, 0f, 145f)) assertEquals(MusicScene.NAME, down(scene, x, 23f))
        assertEquals("the artist goes with it", MusicScene.NAME, down(scene, 0f, 58f))

        assertEquals(MusicScene.DISC, down(scene, 0f, -84f))
        assertEquals("the record's bottom edge", MusicScene.DISC, down(scene, 0f, -18f))
        assertEquals("the play button's top edge", MusicScene.PLAY, down(scene, 0f, 83f))
        assertEquals(MusicScene.PREV, down(scene, -97f, 121f))
        assertEquals(MusicScene.NEXT, down(scene, 97f, 121f))

        // one song has no list: the name does nothing
        scene.update(0.016f, playing(0, songs.take(1)))
        assertEquals(MusicScene.NONE, down(scene, 0f, 23f))
    }

    @Test fun `a tap on the name opens the list on the playing song, and back closes it`() {
        val scene = MusicScene()
        val source = object : MusicSource by DemoSource() { override val state = playing(3) }
        scene.update(0.016f, source.state)
        scene.tap(size / 2f, size / 2f + 23f, size, source, android.content.ContextWrapper(null))
        assertTrue(scene.isQueueOpen)
        assertEquals(3, scene.cursor)
        assertEquals("the list has the whole page", MusicScene.ROW, down(scene, 0f, 23f))

        scene.closeQueue()
        assertFalse(scene.isQueueOpen)
        assertEquals(MusicScene.NAME, down(scene, 0f, 23f))
    }
}
