package com.bunnyos.compass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompassMathTest {
    @Test
    fun headingNormalizesAroundZero() {
        assertEquals(359f, CompassMath.headingDegrees(-1f), 0.001f)
        assertEquals(1f, CompassMath.headingDegrees(361f), 0.001f)
    }

    @Test
    fun smoothingUsesShortestArcAcrossNorth() {
        assertEquals(0f, CompassMath.smoothHeading(359f, 1f, 0.5f), 0.001f)
    }

    @Test
    fun unavailableOrImpreciseHeadingRequestsCalibration() {
        assertTrue(CompassMath.needsCalibration(-1f))
        assertTrue(CompassMath.needsCalibration(0.3f))
        assertFalse(CompassMath.needsCalibration(0.1f))
    }
}
