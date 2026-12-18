package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HopGameTest {
    private val frame = 1f / 60f

    /** The hop that starts now carries the feet this far. */
    private fun HopGame.reach() = speed * HopTrack.JUMP_SECONDS

    private fun HopGame.next() = puddles.first { it.far > distance }

    /** Taps as soon as a hop would carry over the next puddle, or as late as the grass allows. */
    private fun play(game: HopGame, seconds: Float, late: Boolean) {
        var t = 0f
        while (t < seconds && game.phase == HopPhase.PLAYING) {
            val puddle = game.next()
            val earliest = puddle.far - game.reach() + 0.012f
            val latest = puddle.near - game.speed * frame - 0.004f
            if (game.distance >= (if (late) latest else earliest) && game.distance < puddle.near) game.tap()
            game.update(frame)
            t += frame
        }
    }

    @Test
    fun aHopInTimeClearsEveryPuddleAndCatchesItsHeart() {
        val game = HopGame().apply { start(3L) }
        play(game, 30f, late = false)
        assertEquals(HopPhase.PLAYING, game.phase)
        assertTrue("caught ${game.hearts} hearts", game.hearts > 12)
    }

    @Test
    fun everyPuddleCanBeMetFromTheEarliestAndTheLatestLanding() {
        for (seed in 1L..12L) for (late in listOf(false, true)) {
            val game = HopGame().apply { start(seed) }
            play(game, 150f, late)
            assertEquals("seed $seed late $late after ${game.hearts} hearts", HopPhase.PLAYING, game.phase)
        }
    }

    @Test
    fun theFirstPuddleGivesExactlyOneHeartAtAnyFrameRate() {
        for (step in listOf(1f / 120f, 1f / 60f, 1f / 30f, 0.05f)) {
            val game = HopGame().apply { start(3L) }
            val first = game.puddles.first()
            while (game.distance < first.d - game.reach() / 2f) game.update(step)
            game.tap()
            repeat((0.8f / step).toInt()) { game.update(step) }
            assertEquals("phase at step $step", HopPhase.PLAYING, game.phase)
            assertEquals("hearts at step $step", 1, game.hearts)
            assertTrue(first.heartAt > 0f)
        }
    }

    @Test
    fun runningOnSplashesAtThePuddlesEdgeAtAnyFrameRate() {
        for (step in listOf(1f / 120f, 1f / 60f, 1f / 30f, 0.05f)) {
            val game = HopGame().apply { start(5L) }
            val first = game.puddles.first()
            repeat((10f / step).toInt()) { game.update(step) }
            assertEquals(HopPhase.SPLASHED, game.phase)
            assertEquals(0, game.hearts)
            assertSame(first, game.splashed)
            assertEquals("edge at step $step", first.near, game.distance, 1e-4f)
        }
    }

    @Test
    fun hoppingTooEarlyComesDownInThePuddle() {
        val game = HopGame().apply { start(7L) }
        val first = game.puddles.first()
        while (game.distance < first.d - game.reach()) game.update(frame)
        game.tap()
        repeat(240) { game.update(frame) }
        assertEquals(HopPhase.SPLASHED, game.phase)
        assertSame(first, game.splashed)
        assertTrue(game.distance > first.near && game.distance < first.far)
        assertFalse(game.jumping)
    }

    @Test
    fun aLateHopThatLandsInThePuddleStillKeepsTheHeartItFlewThrough() {
        val game = HopGame().apply { start(7L) }
        val first = game.puddles.first()
        // take off so the feet come down just short of the far edge
        while (game.distance < first.far - game.reach() - 0.02f) game.update(frame)
        game.tap()
        repeat(240) { game.update(frame) }
        assertEquals(HopPhase.SPLASHED, game.phase)
        assertEquals(1, game.hearts)
    }

    @Test
    fun aHopOverOpenGrassIsSafe() {
        val game = HopGame().apply { start(9L) }
        game.tap()
        assertTrue(game.jumping)
        repeat(30) { game.update(frame) }
        assertEquals(HopPhase.PLAYING, game.phase)
        assertEquals(0, game.hearts)
    }

    @Test
    fun aSecondTapInTheAirDoesNotStartTheHopAgain() {
        val game = HopGame().apply { start(9L) }
        game.tap()
        repeat(10) { game.update(frame) }
        val air = game.jumpT
        game.tap()
        assertEquals(air, game.jumpT, 0f)
        assertTrue(game.height > 0.5f)
        repeat(40) { game.update(frame) }
        assertFalse(game.jumping)
        assertEquals(0f, game.height, 0f)
    }

    @Test
    fun everyTenthHeartCheers() {
        val game = HopGame().apply { start(11L) }
        var t = 0f
        while (game.hearts < HopTrack.CHEER_EVERY - 1 && t < 60f) { play(game, frame, late = false); t += frame }
        assertEquals(HopGame.NEVER, game.cheerAt, 0f)
        while (game.hearts < HopTrack.CHEER_EVERY && t < 60f) { play(game, frame, late = false); t += frame }
        assertEquals(HopTrack.CHEER_EVERY, game.hearts)
        assertTrue(game.time - game.cheerAt in 0f..0.1f)
    }

    @Test
    fun theRunSpeedsUpGentlyAndNeverPastItsTopSpeed() {
        val game = HopGame().apply { start(9L) }
        assertEquals(HopTrack.START_SPEED, game.speed, 0f)
        play(game, 120f, late = false)
        assertTrue("speed ${game.speed}", game.speed > HopTrack.START_SPEED + 0.15f && game.speed <= HopTrack.TOP_SPEED)
    }

    @Test
    fun aNewRunStartsClean() {
        val game = HopGame().apply { start(5L) }
        repeat(600) { game.update(frame) }
        assertEquals(HopPhase.SPLASHED, game.phase)
        game.tap()
        assertFalse(game.jumping)
        game.start(5L)
        assertEquals(HopPhase.PLAYING, game.phase)
        assertEquals(0f, game.distance, 0f)
        assertEquals(null, game.splashed)
    }
}
