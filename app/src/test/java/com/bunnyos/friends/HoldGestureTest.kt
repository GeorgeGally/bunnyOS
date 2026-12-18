package com.bunnyos.friends

import com.bunnyos.friends.HoldGesture.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class HoldGestureTest {
    private fun g() = HoldGesture(slopPx = 24f).also { it.down(0) }

    @Test fun holdIsRecognisedAtTwoFiftyMilliseconds() {
        val g = g()
        assertEquals(Event.NONE, g.tick(249))
        assertEquals(Event.HOLD, g.tick(250))
        assertEquals(250L, HoldGesture.HOLD_MS)
        assertEquals(Event.RELEASED, g.up(900))
    }

    @Test fun aQuickLiftIsATap() {
        val g = g()
        assertEquals(Event.TAP, g.up(120))
    }

    @Test fun wobbleNeverCancelsAHold() {
        val g = g()
        assertEquals(Event.NONE, g.move(100, 20f))
        assertEquals(Event.HOLD, g.tick(250))
        assertEquals(Event.NONE, g.move(400, 40f))
        assertEquals(Event.RELEASED, g.up(800))
    }

    @Test fun aClearDragBeforeTheHoldIsNeitherTapNorHold() {
        val g = g()
        assertEquals(Event.CANCELLED, g.move(80, 30f))
        assertEquals(Event.NONE, g.tick(300))
        assertEquals(Event.NONE, g.up(400))
    }

    @Test fun aClearDragWhileHoldingCancels() {
        val g = g()
        g.tick(250)
        assertEquals(Event.CANCELLED, g.move(500, 60f))
        assertEquals(Event.NONE, g.up(600))
    }

    @Test fun anotherHandlerTakingTheFingerCancelsOnce() {
        val g = g()
        assertEquals(Event.CANCELLED, g.cancel())
        assertEquals(Event.NONE, g.cancel())
    }

    @Test fun aLateUpWithoutATickStillCountsAsAHold() {
        val g = g()
        assertEquals(Event.RELEASED, g.up(400))
    }

    @Test fun remainingCountsDownOnlyWhilePressed() {
        val g = g()
        assertEquals(250L, g.remaining(0))
        assertEquals(100L, g.remaining(150))
        g.tick(250)
        assertEquals(-1L, g.remaining(260))
    }

    @Test fun aLikelyHoldIsArmedOnceBeforeItIsRecognised() {
        val g = HoldGesture(slopPx = 24f, armMs = 100).also { it.down(0) }
        assertEquals(100L, g.remaining(0))
        assertEquals(Event.NONE, g.tick(99)); assertEquals(Event.ARM, g.tick(100)); assertEquals(Event.NONE, g.tick(101))
        assertEquals(150L, g.remaining(100)); assertEquals(Event.HOLD, g.tick(250))
    }

    @Test fun aBouncingPanelIsOnePress() {
        val g = HoldGesture(slopPx = 24f, armMs = 100).also { it.down(0) }
        assertEquals(Event.NONE, g.up(12))
        g.down(30)
        assertEquals("timed from the first contact", Event.HOLD, g.tick(250))
        assertEquals(Event.RELEASED, g.up(900))
    }

    @Test fun aVeryShortTapIsStillATap() {
        val g = g()
        assertEquals(Event.NONE, g.up(10))
        assertEquals(60L, g.remaining(10)); assertEquals(Event.TAP, g.tick(70)); assertEquals(Event.NONE, g.tick(200))
    }
}
