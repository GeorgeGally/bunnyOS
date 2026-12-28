package com.bunnyos.ootd

import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The captain: "OOTD on the watch is hard to navigate and often button presses don't work". On the 192dp Pixel Watch 2
 * every stage button answers to a full finger, no two answer to the same spot, and every one is drawn on the round screen.
 */
class OotdTouchTest {
    private val dial = 192f

    private val changing = listOf(StageSpot.BACK, StageSpot.CLOSET, StageSpot.COLOURS, StageSpot.CAMERA)

    /** In changing, the four side buttons and the strip's pieces never answer to the same spot. */
    @Test fun theSideButtonsAndTheStripNeverShareATouch() {
        val buttons = changing.map { Triple(it.toString(), it.x to it.y, SIDE_HIT * dial / 2) }
        for (k in 1..Strip.SHOWN) {
            val pieces = Strip.spots(k).mapIndexed { i, p -> Triple("piece $i of $k", p, Strip.HIT * dial) }
            val all = buttons + pieces
            for (a in all) for (b in all) if (a !== b) {
                val apart = hypot(a.second.first - b.second.first, a.second.second - b.second.second) * dial
                assertTrue("${a.first} and ${b.first} are $apart dp apart", apart >= a.third + b.third - .01f)
            }
        }
        assertTrue("a strip piece answers within a finger's width", Strip.HIT * dial * 2 >= 40f)
        assertTrue("a side button too", SIDE_HIT * dial >= 36f)
    }

    /**
     * The captain: "trying to click on the shoes clicks on a button". On the main screen the chevron under her
     * answers only below her shoes; in changing nothing stands over her: the side buttons are wider out than her
     * sleeves and her bag, and the pieces are lower than her feet.
     */
    @Test fun noButtonOrPieceAnswersOverHer() {
        val feet = VIEW_TOP + VIEW_FIGURE * 634f / 640f
        assertTrue("the chevron starts below her shoes", .5f + StageSpot.HINT.y - HINT_HIT / 2 > feet)
        val halfWidth = EDIT_FIGURE * 480f / 640f / 2f
        val widest = halfWidth * (377f - 240f) / 240f // the cardigan's sleeves, the widest piece
        for (spot in changing) assertTrue("$spot is clear of her", kotlin.math.abs(spot.x) - STAGE_BUTTON / 2 > widest)
        val editFeet = EDIT_TOP + EDIT_FIGURE * 634f / 640f
        for ((_, y) in Strip.spots(Strip.SHOWN)) assertTrue("pieces under her feet", .5f + y - Strip.ART * Strip.WORN_SCALE / 2 > editFeet)
    }

    @Test fun everyStageButtonAndPieceIsDrawnInsideTheRoundScreen() {
        for (spot in StageSpot.entries) {
            val size = if (spot == StageSpot.HINT) HINT_HIT else STAGE_BUTTON
            val reach = hypot(spot.x, spot.y) + size / 2f
            assertTrue("$spot reaches $reach of the dial", reach < .5f)
        }
        for ((x, y) in Strip.spots(Strip.SHOWN)) {
            val reach = hypot(x, y) + Strip.ART * Strip.WORN_SCALE / 2f
            assertTrue("a piece reaches $reach of the dial", reach < .5f)
        }
    }

    @Test fun neighbouringSwatchesOfTheColourRingDoNotShareATouch() {
        val r = (dial * .38f).dp
        val hit = minOf(MIN_HIT, ringHit(r, 10))
        // centre to centre along the ring, as the swatches are laid out
        val step = Math.toRadians(300.0 / 9)
        val apart = 2 * r.value * kotlin.math.sin(step / 2).toFloat()
        assertTrue("touch $hit, apart $apart", hit.value <= apart + .01f)
        assertTrue(hit.value >= 40f)
    }

    /**
     * Measured on the 384px (192dp) watch emulator and the watch: a tap 18dp or less from the left or right edge never
     * reaches the app (Wear keeps the strip for its edge swipe). Every piece on the strip is drawn clear of it.
     */
    @Test fun thePiecesAndButtonsAreDrawnClearOfWearsEdgeStrip() {
        val strip = 19f
        for ((x, _) in Strip.spots(Strip.SHOWN)) {
            val outer = dial / 2 - kotlin.math.abs(x) * dial - Strip.ART * Strip.WORN_SCALE * dial / 2
            assertTrue("a piece is drawn $outer dp from the side", outer >= strip + 2f)
        }
        for (spot in changing) {
            val outer = dial / 2 - kotlin.math.abs(spot.x) * dial - STAGE_BUTTON * dial / 2
            assertTrue("$spot is drawn $outer dp from the side", outer >= strip)
        }
    }

    /**
     * The captain: "scroll down see settings". A finger going up scrolls down to the changing, going down scrolls
     * back up to her, going right steps back; a short or slanting stroke is not a swipe.
     */
    @Test fun swipesAreJudgedByTheWayTheFingerMostlyWent() {
        val far = 36f
        assertEquals(Swipe.UP, Swipe.of(10f, -80f, far))
        assertEquals(Swipe.DOWN, Swipe.of(-12f, 70f, far))
        assertEquals(Swipe.RIGHT, Swipe.of(90f, 40f, far))
        assertEquals(Swipe.NONE, Swipe.of(-90f, 10f, far))
        assertEquals(Swipe.NONE, Swipe.of(5f, -20f, far))
        assertEquals(Swipe.NONE, Swipe.of(60f, -60f, far))
    }
}
