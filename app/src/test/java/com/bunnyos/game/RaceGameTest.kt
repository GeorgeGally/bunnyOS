package com.bunnyos.game

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RaceGameTest {
    @Test
    fun aMinuteOfDrivingHasSpacedOutMovingRivals() {
        for (seed in 0L..11L) {
            val game = RaceGame().apply { start(seed); ghost = true }
            var previous = requireNotNull(game.rival)
            var encounters = 1
            repeat(3600) {
                val before = previous.distance
                game.update(1f / 60f)
                val car = requireNotNull(game.rival)
                if (car !== previous) {
                    encounters++
                    assertTrue("next car should enter from beyond the horizon", car.distance - game.distance > 1.6f)
                    previous = car
                } else {
                    assertTrue("rival drives forward", car.distance > before)
                }
            }
            assertTrue("seed $seed had $encounters rivals in one minute", encounters in 9..16)
        }
    }

    @Test
    fun startsBrisklyAndContinuesToBuildSpeed() {
        val game = RaceGame().apply { start(7L); ghost = true }
        assertEquals(61, game.speedKmh)
        assertEquals(0.68f, game.speed, 0.001f)
        repeat(600) { game.update(1f / 60f) }
        assertEquals(17, game.score)
        assertTrue(game.speedKmh in 66..70)
        assertTrue("speed after ten seconds: ${game.speed}", game.speed in 0.74f..0.78f)
        repeat(3000) { game.update(1f / 60f) }
        assertTrue("speed after one minute: ${game.speed}", game.speed in 0.99f..1.07f)
    }

    @Test
    fun aRivalInYourLaneEndsTheRace() {
        val game = RaceGame().apply { start(1L) }
        val rival = requireNotNull(game.rival)
        game.steerTo(rival.x)
        repeat(900) { game.update(1f / 60f) }
        assertEquals("rival at ${rival.x}, player at ${game.x}", CircuitPhase.CRASHED, game.phase)
    }

    @Test
    fun holdingAnyOneLineEventuallyEndsTheRace() {
        for (seed in 0L..3L) {
            val game = RaceGame().apply { start(seed); steerTo(0.5f) }
            repeat(900) { game.update(1f / 60f) }
            assertEquals("seed $seed", CircuitPhase.CRASHED, game.phase)
            assertEquals(0, game.speedKmh)
            val score = game.score
            repeat(120) { game.update(1f / 60f) }
            assertEquals("distance freezes after the crash", score, game.score)
            game.home()
            assertEquals(0, game.score)
            assertEquals(0, game.speedKmh)
        }
    }

    @Test
    fun theScoreIsTheDistanceAndASeedReplaysTheSameTraffic() {
        val game = RaceGame().apply { start(7L) }
        val openingRival = requireNotNull(game.rival).copy()
        repeat(120) { game.update(1f / 60f) }
        assertEquals(3, game.score)
        game.start(11L)
        assertNotEquals(openingRival, game.rival)
        game.start(7L)
        assertEquals(openingRival, game.rival)
        assertEquals(CircuitPhase.PLAYING, game.phase)
        assertEquals(0, game.score)
    }

    @Test
    fun theCrownAndTheFingerSteerWithinTheRoad() {
        val game = RaceGame().apply { start(5L) }
        val nose = game.x
        game.nudge(1)
        repeat(20) { game.update(0.016f) }
        assertTrue(game.x > nose)
        assertTrue(game.lean > 0f)
        game.steerTo(-1f)
        repeat(60) { game.update(0.016f) }
        assertTrue(game.x <= RaceTrack.LEFT + 0.01f)
        repeat(40) { game.nudge(1) }
        assertEquals(RaceTrack.RIGHT, game.targetX, 0f)
        assertTrue(abs(game.targetX - RaceTrack.RIGHT) < 0.001f)
    }

    @Test fun leaningTheWatchSteersAndASmallWobbleDoesNot() {
        val game = RaceGame()
        game.start(7L)
        game.tilt(0.2f, 0.05f)
        assertTrue(game.targetX == 0.5f)
        game.tilt(3f, 0.05f)
        assertTrue(game.targetX > 0.5f)
        repeat(40) { game.tilt(-3f, 0.05f) }
        assertTrue(game.targetX < 0.3f)
    }
}
