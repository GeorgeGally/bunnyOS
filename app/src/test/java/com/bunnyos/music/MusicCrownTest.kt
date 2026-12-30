package com.bunnyos.music

import com.bunnyos.volume.VolumeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The captain: "so how do we fix volume easy control". */
class MusicCrownTest {
    @Test fun `while a song plays the crown is the volume, else it goes through the songs`() {
        assertEquals(MusicCrown.VOLUME, MusicCrown.of(playing = true, wheelOpen = false))
        assertEquals(MusicCrown.SONGS, MusicCrown.of(playing = false, wheelOpen = false))
        // the wheel opened by a swipe: the crown turns it, even with a song on
        assertEquals(MusicCrown.SONGS, MusicCrown.of(playing = true, wheelOpen = true))
    }

    @Test fun `a crown detent moves the volume one step, shows the arc, and stops at the ends`() {
        val scene = MusicScene()
        var level = 2f / VolumeLogic.STEPS
        scene.readVolume = { level }
        scene.writeVolume = { level = it }
        val firm = mutableListOf<Boolean>()
        scene.haptic = { firm += it }
        scene.crownVolume(1)
        assertTrue("the volume arc opens", scene.isVolumeOpen)
        assertEquals(3f / VolumeLogic.STEPS, level, 1e-4f)
        repeat(VolumeLogic.STEPS + 2) { scene.crownVolume(1) }
        assertEquals("never past the top", 1f, level, 1e-4f)
        assertTrue("a firmer buzz at the top", firm.last())
        scene.crownVolume(-1)
        assertEquals((VolumeLogic.STEPS - 1f) / VolumeLogic.STEPS, level, 1e-4f)
        assertEquals(false, firm.last())
    }
}
