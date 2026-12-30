package com.bunnyos.game

import com.bunnyos.Accent
import com.bunnyos.faces.FaceContrast
import org.junit.Assert.assertTrue
import org.junit.Test

// The captain: the Downhill snow is white, whatever the system colour, and its name still reads on it.
class DownhillSnowTest {
    @Test fun theSnowIsWhiteAndTheNameReadsOnItForEveryColour() {
        for (snow in listOf(SNOW_LIT, SNOW)) assertTrue(FaceContrast.luminance(snow) > .85)
        for (c in Accent.choices) {
            val ink = snowInk(c)
            assertTrue("%06x".format(c and 0xFFFFFF), FaceContrast.contrast(ink, SNOW) >= 3.0)
        }
        // a deep colour keeps its own colour for the name; a pale one, whose colour would vanish, goes dark
        assertTrue(snowInk(0xFF2E7DE6.toInt()) == 0xFF2E7DE6.toInt())
        assertTrue(snowInk(0xFFFFDBAD.toInt()) != 0xFFFFDBAD.toInt())
    }
}
