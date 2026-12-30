package com.bunnyos.ootd

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Taps on her, in the figure's canvas pixels, land on the kind worn there. The places come from the baked art in
 * assets/ootd/items.json: the cap's box starts at the top (y 0-127), the face sits at 144-336 x 127-217, the hoops
 * hang at y 184-234 beside it, the hoodie runs y 249-433, the skirt 382-487, the socks 467-595, the boots end at 634,
 * the bag hangs at x 81-171, y 425-550.
 */
class BodyMapTest {
    @Test fun eachPartOfHerChoosesWhatIsWornThere() {
        assertEquals("head", BodyMap.kindAt(240f, 30f))
        assertEquals("glasses", BodyMap.kindAt(200f, 150f))
        assertEquals("face", BodyMap.kindAt(240f, 205f))
        assertEquals("ears", BodyMap.kindAt(110f, 210f))
        assertEquals("hair", BodyMap.kindAt(100f, 100f))
        assertEquals("tops", BodyMap.kindAt(240f, 320f))
        assertEquals("bottoms", BodyMap.kindAt(240f, 440f))
        assertEquals("socks", BodyMap.kindAt(240f, 520f))
        assertEquals("shoes", BodyMap.kindAt(240f, 610f))
        assertEquals("bag", BodyMap.kindAt(125f, 480f))
        assertEquals("off her", null, BodyMap.kindAt(20f, 320f))
    }

    @Test fun aDressTakesHerHipsAndEveryKindIsInTheManifest() {
        assertEquals("bottoms", BodyMap.kindAt(240f, 440f, dress = false))
        assertEquals("tops", BodyMap.kindAt(240f, 440f, dress = true))
        val ids = setOf("hair", "face", "tops", "bottoms", "socks", "shoes", "glasses", "head", "ears", "bag")
        for (y in 0..640 step 8) for (x in 0..480 step 8) BodyMap.kindAt(x.toFloat(), y.toFloat())?.let { assertEquals(true, it in ids) }
    }

    @Test fun herHeadHopsHerFaceGigglesHerClothesTwirl() {
        assertEquals(Reaction.HOP, BodyMap.reaction("head"))
        assertEquals(Reaction.GIGGLE, BodyMap.reaction("face"))
        assertEquals(Reaction.TWIRL, BodyMap.reaction("tops"))
        assertEquals(Reaction.TWIRL, BodyMap.reaction(null))
    }

    @Test fun theStripShowsThreeAroundWhatSheWears() {
        assertEquals(0 until 3, Strip.window(2, 3))
        assertEquals(0 until 3, Strip.window(0, 8))
        assertEquals(2 until 5, Strip.window(3, 8))
        assertEquals(5 until 8, Strip.window(7, 8))
        val (left, right) = Strip.spots(2)
        assertEquals("left to right", true, left.first < 0f && right.first > 0f)
    }
}
