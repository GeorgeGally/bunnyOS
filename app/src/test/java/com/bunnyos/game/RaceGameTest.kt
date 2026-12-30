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
            var firstHalf = 0
            repeat(3600) { frame ->
                if (frame == 1800) firstHalf = encounters
                val before = previous.distance
                game.update(1f / 60f)
                val car = requireNotNull(game.rival)
                if (car !== previous) {
                    encounters++
                    assertTrue("next car should enter from beyond the top of the screen", car.distance - game.distance > RaceTrack.PLAYER_Y + RaceTrack.CAR_LENGTH / 2f)
                    previous = car
                } else {
                    assertTrue("rival drives forward", car.distance > before)
                }
            }
            // the captain: "it should go faster and faster": the traffic comes thicker the longer she lasts
            assertTrue("seed $seed: $firstHalf rivals in the first 30 s, ${encounters - firstHalf} in the next", encounters - firstHalf > firstHalf)
        }
    }

    @Test
    fun startsBrisklyAndGoesFasterAndFaster() {
        val game = RaceGame().apply { start(7L); ghost = true }
        assertEquals(61, game.speedKmh)
        assertEquals(0.68f, game.speed, 0.001f)
        // the captain: "it should go faster and faster", clearly felt within 20 to 30 seconds
        repeat(25 * 60) { game.update(1f / 60f) }
        assertTrue("speed after 25 s: ${game.speed}", game.speed >= 0.68f * 1.8f)
        val at25 = game.speed
        repeat(25 * 60) { game.update(1f / 60f) }
        assertTrue("still faster after 50 s: ${game.speed}", game.speed > at25 * 1.3f)
    }

    @Test
    fun leavingMidRunEndsTheRunBackAtTheStart() {
        val game = RaceGame().apply { start(3L); ghost = true }
        repeat(300) { game.update(1f / 60f) }
        game.quit()
        assertEquals(CircuitPhase.HOME, game.phase)
        assertEquals(0, game.score)
        assertEquals(0, game.speedKmh)
    }

    @Test
    fun aClearSwipeUpOrDownLeavesButASteerDoesNot() {
        val w = 384f
        assertTrue(RaceExit.isExit(10f, -120f, w))
        assertTrue(RaceExit.isExit(-20f, 110f, w))
        assertTrue("a steer to the side", !RaceExit.isExit(150f, -30f, w))
        assertTrue("a slanted steer", !RaceExit.isExit(90f, -100f, w))
        assertTrue("a short wobble", !RaceExit.isExit(0f, -40f, w))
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
