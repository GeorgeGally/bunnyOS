package com.bunnyos.compass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompassMathTest {
    @Test
    fun normalizeWrapsIntoOneTurn() {
        assertEquals(350f, CompassMath.normalize(-10f), 0.001f)
        assertEquals(10f, CompassMath.normalize(370f), 0.001f)
        assertEquals(0f, CompassMath.normalize(720f), 0.001f)
    }

    @Test
    fun shortestDeltaTakesTheShortWayRound() {
        assertEquals(20f, CompassMath.shortestDelta(350f, 10f), 0.001f)
        assertEquals(-20f, CompassMath.shortestDelta(10f, 350f), 0.001f)
        assertEquals(-90f, CompassMath.shortestDelta(-720f, 270f), 0.001f)
    }

    @Test
    fun lowPassBlendsAcrossNorthWithoutSwingingSouth() {
        val filter = CircularLowPass(timeConstantSeconds = 0.1f)
        filter.update(359f, 0f)
        val blended = filter.update(1f, 0.1f)
        assertTrue("expected near north, got $blended", CompassMath.distanceFromNorth(blended) < 1.5f)
    }

    @Test
    fun lowPassConvergesOnASteadyHeading() {
        val filter = CircularLowPass(timeConstantSeconds = 0.1f)
        filter.update(0f, 0f)
        var heading = 0f
        repeat(60) { heading = filter.update(90f, 0.02f) }
        assertEquals(90f, heading, 0.5f)
    }

    @Test
    fun northLatchUsesHysteresis() {
        val latch = NorthLatch(enterDegrees = 4f, exitDegrees = 9f)
        assertFalse(latch.update(6f))
        assertTrue(latch.update(357f))
        assertTrue(latch.update(8f))
        assertFalse(latch.update(10f))
    }
}
