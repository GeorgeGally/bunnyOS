package com.bunnyos.friends.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ThinkingLoopTest {
    @Test fun nothingBeforeThinkingStarts() {
        val t = ThinkingLoop().at(0f)
        assertEquals(0f, t.roll, 0f); assertEquals(0f, t.earL, 0f)
    }

    @Test fun movesAtOnceAndKeepsMovingGently() {
        val t = ThinkingLoop()
        assertTrue("pop in the first 200 ms", abs(t.at(.1f).roll) > .01f)
        var biggest = 0f
        var s = 1f
        while (s < 20f) { t.at(s); biggest = maxOf(biggest, abs(t.roll), abs(t.pitch), abs(t.gazeX), abs(t.gazeY), abs(t.earL)); s += .05f }
        assertTrue("loops without leaving a small range", biggest in .01f..0.2f)
    }

    @Test fun earFlicksOnlyAfterTheFirstBeat() {
        val t = ThinkingLoop()
        assertEquals(0f, t.at(.8f).earL, 0f)
        assertTrue(t.at(ThinkingLoop.FLICK_S * .71f + ThinkingLoop.FLICK_S).earL > .1f)
    }
}
