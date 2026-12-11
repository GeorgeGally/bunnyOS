package com.bunnyos.game

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RaceGameTest {
    @Test
    fun rowsCarryOneRivalEachAndLeaveRoomToPass() {
        val game = RaceGame().apply { start(3L) }
        game.ghost = true
        val seen = LinkedHashSet<Float>()
        repeat(600) {
            game.update(1f / 60f)
            for (car in game.traffic) seen.add(car.distance)
        }
        assertTrue("rows seen ${seen.size}", seen.size >= 4)
        assertTrue("one car a row", game.traffic.groupBy { it.distance }.values.all { it.size == 1 })
        for (car in game.traffic) {
            val room = maxOf(car.x - 0f, 1f - car.x)
            assertTrue("rival at ${car.x} leaves ${room} to pass", room > 0.30f)
        }
    }

    @Test
    fun aRivalInYourLaneEndsTheRace() {
        val game = RaceGame().apply { start(1L) }
        val rival = game.traffic.minByOrNull { it.distance } ?: error("no traffic")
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
            val score = game.score
            repeat(120) { game.update(1f / 60f) }
            assertEquals("distance freezes after the crash", score, game.score)
        }
    }

    @Test
    fun theScoreIsTheDistanceAndASeedReplaysTheSameTraffic() {
        val game = RaceGame().apply { start(7L) }
        val grid = game.traffic.map { it.copy() }
        repeat(120) { game.update(1f / 60f) }
        assertEquals((game.distance * 60f).toInt(), game.score)
        game.start(11L)
        assertNotEquals(grid, game.traffic)
        game.start(7L)
        assertEquals(grid, game.traffic)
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
}
