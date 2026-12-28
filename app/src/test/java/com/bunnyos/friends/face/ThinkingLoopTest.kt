package com.bunnyos.friends.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ThinkingLoopTest {
    @Test fun nothingBeforeThinkingStarts() {
        val t = ThinkingLoop().at(0f)
        assertEquals(0f, t.roll, 0f); assertEquals(0f, t.earL, 0f); assertEquals(0f, t.blink, 0f); assertEquals(0f, t.gazeX, 0f)
    }

    @Test fun movesAtOnceAndKeepsMovingGently() {
        val t = ThinkingLoop()
        assertTrue("pop in the first 200 ms", abs(t.at(.1f).roll) > .01f)
        var biggest = 0f
        var s = 1f
        while (s < 20f) { t.at(s); biggest = maxOf(biggest, abs(t.roll), abs(t.pitch), abs(t.gazeX), abs(t.gazeY), abs(t.earL), abs(t.earR), abs(t.yaw), abs(t.bob)); s += .05f }
        assertTrue("loops without leaving a small range", biggest in .01f..0.2f)
    }

    @Test fun earFlicksOnlyAfterTheFirstBeat() {
        val t = ThinkingLoop()
        assertEquals(0f, t.at(.8f).earL, 0f)
        assertTrue(t.at(ThinkingLoop.FLICK_S * .71f + ThinkingLoop.FLICK_S).earL > .1f)
    }

    @Test fun pawStaysNearTheChinAndBreathes() {
        val t = ThinkingLoop()
        assertEquals(0f, t.at(0f).armX, 0f)
        var lo = 9f; var hi = -9f
        var s = .5f
        while (s < 12f) { t.at(s); lo = minOf(lo, t.armX); hi = maxOf(hi, t.armX); s += .05f }
        assertTrue("breathing", hi - lo > .03f)
        assertTrue("never drifts from the chin", lo > ThinkingLoop.ARM_FORWARD - .05f && hi < ThinkingLoop.ARM_FORWARD + .05f)
    }
    @Test fun eyesLookUpAndFromSideToSide() {
        val t = ThinkingLoop()
        var left = 0f; var right = 0f; var lowest = -1f
        var s = 2f
        while (s < 2f + 2 * ThinkingLoop.LOOK_S) { t.at(s); left = minOf(left, t.gazeX); right = maxOf(right, t.gazeX); lowest = maxOf(lowest, t.gazeY); s += .02f }
        assertTrue("looks to one side", right > .015f)
        assertTrue("and to the other", left < -.015f)
        assertTrue("never looks down", lowest <= 0f)
    }

    @Test fun headFollowsTheEyes() {
        val t = ThinkingLoop()
        // at each end of the look the head has turned and tilted the same way as the eyes
        val atRight = 3 * ThinkingLoop.LOOK_S
        assertTrue(t.at(atRight).gazeX > 0f && t.yaw > 0f && t.roll > 0f)
        assertTrue(t.at(atRight + ThinkingLoop.LOOK_S / 2).gazeX < 0f && t.yaw < 0f && t.roll < 0f)
    }

    @Test fun blinksBrieflyOnceALook() {
        val t = ThinkingLoop()
        var blinks = 0; var shut = 0f; var was = false
        val step = .01f
        var s = step
        while (s < 6 * ThinkingLoop.LOOK_S) {
            val closed = t.at(s).blink > .5f
            if (closed && !was) blinks++
            if (closed) shut += step
            if (s < 1f) assertEquals("no blink during the pop", 0f, t.blink, 0f)
            was = closed; s += step
        }
        assertTrue("one blink a look, got $blinks", blinks in 5..6)
        assertTrue("each one quick", shut / blinks < .15f)
    }

    @Test fun earsFlickInTurn() {
        val t = ThinkingLoop()
        var leftFlicked = false; var rightFlicked = false
        var s = .5f
        while (s < 12f) {
            t.at(s)
            if (t.earL > .05f) leftFlicked = true
            if (t.earR > .05f) rightFlicked = true
            assertTrue("never both at once at $s", t.earL < .05f || t.earR < .05f)
            s += .02f
        }
        assertTrue(leftFlicked && rightFlicked)
    }
}
