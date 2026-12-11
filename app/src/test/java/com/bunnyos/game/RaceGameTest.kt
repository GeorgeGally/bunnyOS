package com.bunnyos.game

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RaceGameTest {
    /** The middle of the widest daylight in the row at hill distance [rowD]. */
    private fun laneFor(game: RaceGame, rowD: Float): Float {
        val row = game.traffic.filter { abs(it.distance - rowD) < 0.02f }
        val xs = (row.map { it.x } + listOf(0f, 1f)).sorted()
        var start = 0f
        var widest = 0f
        for (i in 1 until xs.size) {
            val w = xs[i] - xs[i - 1]
            if (w > widest) { widest = w; start = xs[i - 1] }
        }
        return (start + widest / 2f).coerceIn(RaceTrack.LEFT, RaceTrack.RIGHT)
    }

    @Test
    fun everyRowLeavesTimeToReachTheOpenSide() {
        for (seed in 0L..11L) {
            val game = RaceGame().apply { start(seed); ghost = true }
            val rows = ArrayList<Pair<Float, Float>>()
            var lastRow = -1f
            repeat(2400) {
                game.steerTo(0.5f)
                game.update(1f / 60f)
                val ahead = game.traffic.filter { it.distance > game.distance + 0.4f }.minByOrNull { it.distance } ?: return@repeat
                if (ahead.distance != lastRow) {
                    lastRow = ahead.distance
                    rows.add(lastRow to laneFor(game, lastRow))
                }
            }
            assertTrue("seed $seed rows ${rows.size}", rows.size > 8)
            for (i in 1 until rows.size) {
                val (d0, lane0) = rows[i - 1]
                val (d1, lane1) = rows[i]
                val travel = d1 - d0
                val speed = 0.34f + 0.50f * (1f - kotlin.math.exp(-d0 / 14f))
                val seconds = travel / speed
                val swing = kotlin.math.abs(lane1 - lane0)
                assertTrue("seed $seed row $i swings ${"%.2f".format(swing)} in ${"%.2f".format(seconds)} s", seconds > 0.18f + swing * 0.25f)
            }
        }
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
        val grid = game.traffic.toList()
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
