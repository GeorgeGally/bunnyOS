package com.bunnyos.friends

import com.bunnyos.Accent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class ColourRingTest {
    private val count = Accent.choices.size
    private val step = 2f * PI.toFloat() / (count + 1)

    /** The swatches whose round touch areas hold the point, last drawn (topmost) first, as Compose tests them. */
    private fun hits(x: Float, y: Float): List<Int> = (count - 1 downTo 0).filter { slot ->
        val a = RingLayout.angle(slot, count)
        hypot(x - RingLayout.RADIUS * sin(a), y + RingLayout.RADIUS * cos(a)) <= RingLayout.touch(Picker.COLOR, count) / 2f
    }

    /** Points from the first colour to the last, [off] dial widths outside the ring (inside when negative). */
    private fun alongTheRing(off: Float, each: (Float, List<Int>) -> Unit) {
        val first = RingLayout.angle(0, count)
        val last = RingLayout.angle(count - 1, count)
        for (k in 0..2000) {
            val a = first + (last - first) * k / 2000f
            val r = RingLayout.RADIUS + off
            each(a, hits(r * sin(a), -r * cos(a)))
        }
    }

    // The captain's report: a tap on a colour sometimes buzzed but the system colour did not change. The swatches
    // answered only their drawn circles, a third of the ring was dead between them, and a tap that just missed one
    // fell through to the Friend underneath, which buzzed and closed the picker.
    @Test fun everyTapOnTheRingLandsOnTheNearestColour() {
        alongTheRing(0f) { a, under ->
            assertTrue("a tap at ${"%.3f".format(a)} rad hits no colour", under.isNotEmpty())
            // the slot nearest by angle; right at the midpoint between two either is fine
            val nearest = (0 until count).minBy { abs(RingLayout.angle(it, count) - a) }
            val fromMid = abs(abs(RingLayout.angle(nearest, count) - a) - step / 2f)
            if (fromMid > .02f) assertEquals("a tap at ${"%.3f".format(a)} rad", nearest, under.first())
        }
    }

    @Test fun aTapJustInsideOrOutsideTheRingStillFindsAColour() {
        for (off in listOf(-.02f, .02f)) alongTheRing(off) { a, under ->
            assertTrue("a tap at ${"%.3f".format(a)} rad, $off off the ring, hits no colour", under.isNotEmpty())
        }
    }

    @Test fun eachSwatchIsDrawnInsideTheCircleThatAnswersIt() {
        assertTrue(RingLayout.drawn(Picker.COLOR, count) <= RingLayout.touch(Picker.COLOR, count))
    }
}
