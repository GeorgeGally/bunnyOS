package com.bunnyos.face

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StopwatchStillTest {
    private var now = 0L
    private val scene = ClockScene()

    @Before fun setUp() { Chrono.clock = { now }; clear(); scene.snap(12, 0, 0); scene.snapMode(ClockScene.STOPWATCH) }
    @After fun tearDown() { clear(); Chrono.clock = { android.os.SystemClock.elapsedRealtime() } }

    private fun clear() { if (Chrono.swRunning) Chrono.stopwatchToggle(); Chrono.stopwatchLapOrReset() }
    private fun frame() { now += 16; scene.update(0.016f, 12, 0, 0, 0f) }

    @Test fun theDigitsBounceWhileRunningAndFreezeWhenStopped() {
        Chrono.stopwatchToggle()
        frame()
        while (Chrono.stopwatchMs() < 2_010) frame()
        assertNotEquals(0f, scene.stretch)
        assertFalse(scene.still)

        // stopped in the middle of a bounce
        Chrono.stopwatchToggle()
        val stoppedAt = Chrono.stopwatchMs()
        repeat(200) {
            frame()
            assertEquals(0f, scene.stretch, 0f)
            assertEquals(stoppedAt, Chrono.stopwatchMs())
            assertTrue(scene.still)
        }

        Chrono.stopwatchToggle()
        assertFalse(scene.still)
    }

    // the captain: scrolling from the timer to the stopwatch showed its numbers before the splash
    @Test fun aStopwatchUnderItsSplashKeepsDrawingUntilTheSplashGoes() {
        repeat(200) { frame() }
        assertTrue(scene.still)
        scene.veiled[ClockScene.STOPWATCH] = true
        assertFalse("the frame its splash leaves must still be drawn", scene.still)
        scene.veiled[ClockScene.STOPWATCH] = false
        assertTrue(scene.still)
    }
}
