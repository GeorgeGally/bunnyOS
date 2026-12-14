package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HurdleGameTest {
    @Test
    fun aTapAtTheRightMomentClearsTheHurdle() {
        val game = HurdleGame().apply { start(3L) }
        var cleared = 0
        repeat(900) {
            val next = game.hurdles.minByOrNull { kotlin.math.abs(it.d - game.distance) }
            if (next != null && !game.jumping && next.d - game.distance in 0f..(game.speed * 0.24f)) game.tap()
            val before = game.cleared
            game.update(1f / 60f)
            if (game.cleared > before) cleared++
        }
        assertEquals(HurdlePhase.PLAYING, game.phase)
        assertTrue("cleared $cleared hurdles", cleared > 5)
    }

    @Test
    fun crossingTheFirstBarAwardsExactlyOnePointAtDifferentFrameRates() {
        for (frame in listOf(1f / 120f, 1f / 60f, 1f / 30f, 0.05f)) {
            val game = HurdleGame().apply { start(3L) }
            val first = game.hurdles.first().d
            while (first - game.distance > game.speed * HurdleTrack.TAKEOFF_SECONDS) game.update(frame)
            game.tap()
            repeat((0.65f / frame).toInt()) { game.update(frame) }
            assertEquals(HurdlePhase.PLAYING, game.phase)
            assertEquals("score at frame interval $frame", 1, game.cleared)
        }
    }

    @Test
    fun neverJumpingEndsTheRace() {
        val game = HurdleGame().apply { start(5L) }
        repeat(600) { game.update(1f / 60f) }
        assertEquals(HurdlePhase.CRASHED, game.phase)
        assertEquals(0, game.cleared)
    }

    @Test
    fun jumpingTooEarlyStillLandsOnTheHurdle() {
        val game = HurdleGame().apply { start(7L) }
        val first = game.hurdles.minBy { it.d }
        while (first.d - game.distance > game.speed * 0.5f) game.update(1f / 60f)
        game.tap()
        repeat(240) { game.update(1f / 60f) }
        assertEquals(HurdlePhase.CRASHED, game.phase)
    }

    @Test
    fun theRaceSpeedsUpWithDistance() {
        val game = HurdleGame().apply { start(9L) }
        val start = game.speed
        repeat(600) { game.update(1f / 60f) }
        assertTrue("speed ${game.speed} from $start", game.speed > start)
    }
}
